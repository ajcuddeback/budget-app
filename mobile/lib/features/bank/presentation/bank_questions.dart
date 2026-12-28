import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/needs_you/data/answering.dart';
import 'package:budget_owl/features/needs_you/domain/needs_you.dart' show NeedsYouKind, Shown;
import 'package:budget_owl/features/needs_you/presentation/answer_note.dart' show AnswerNoteText;
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The "Same one?" list (rules 22 to 25): each held bank row beside the entry it resembles. Draws
/// nothing when there is none, or on a server without bank connections. An answer writes at once,
/// except *Skip for good*, which asks once more in place. A viewer reads the questions and has no
/// buttons.
class BankQuestionsSection extends ConsumerStatefulWidget {
  const BankQuestionsSection({this.gutter = true, this.headed = true, this.shown, super.key});

  /// False inside the check-in's step, which already has its own gutters.
  final bool gutter;

  /// False on *Needs you* and Home, whose own heading is over every kind of question.
  final bool headed;

  /// How many of each kind to draw (Home's first three); every one when null.
  final Shown? shown;

  @override
  ConsumerState<BankQuestionsSection> createState() => _BankQuestionsSectionState();
}

class _BankQuestionsSectionState extends ConsumerState<BankQuestionsSection> {
  String? _busy;
  String? _error;
  String? _done;

  /// The question whose *Skip for good* was tapped once: never asked again, and for a row already
  /// in the ledger it is deleted, so it is asked once more before it is sent.
  String? _skipping;

  Future<void> _answer(BankQuestion question, String answer) async {
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = question.id;
      _error = null;
      _done = null;
      _skipping = null;
    });
    try {
      await ref.read(bankWriterProvider).answer(question, answer);
      if (mounted) {
        setState(
          () => _done = context.message('bank.answered.${question.after ? 'after.' : ''}$answer'),
        );
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = null);
    }
  }

  /// "Remove the bank's copy" deletes a row already in the ledger: asked once more, with what goes.
  Future<void> _remove(BankQuestion question) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.bank_answer_after_SKIP,
      message: l.bank_match_removeBody,
      action: l.bank_answer_after_SKIP,
      destructive: true,
    );
    if (confirmed && mounted) await _answer(question, 'SKIP');
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final questions = ref.watch(bankQuestionsProvider).data;
    final listed = questions?.content
        .take(widget.shown?[NeedsYouKind.sameOne] ?? questions.content.length)
        .toList();
    if (questions == null ||
        listed == null ||
        (listed.isEmpty && _error == null && _done == null)) {
      return const SizedBox.shrink();
    }
    final text = Theme.of(context).textTheme;
    final ready = online && _busy == null && !ref.watch(needsYouAnsweringProvider);
    final more = widget.shown == null ? questions.totalElements - listed.length : 0;
    Widget gutter(Widget child) => widget.gutter ? Gutter(child: child) : child;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (widget.headed)
          gutter(
            Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Semantics(
                  header: true,
                  child: Text(l.bank_questions_title, style: text.titleLarge),
                ),
                Text(
                  l.bank_questions_lede,
                  style: text.bodyMedium?.copyWith(color: context.colors.muted),
                ),
              ],
            ),
          ),
        // Said once, and only to someone who can answer.
        // About held rows only: for a row already in the ledger, Skip removes it.
        if (writer && listed.any((q) => !q.after)) gutter(CardNote(l.bank_question_skipHint)),
        if (_done != null) gutter(NoticeBanner(text: _done!, success: true)),
        if (_error != null) gutter(NoticeBanner(text: _error!, icon: Icons.error_outline)),
        for (final q in listed)
          gutter(
            Card(
              key: ValueKey(q.id),
              margin: EdgeInsetsDirectional.zero,
              child: Padding(
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    if (q.after) ...[
                      Sentence(l.bank_question_afterLede),
                      const SizedBox(height: SpaceTokens.s2),
                    ],
                    ..._side(
                      context,
                      l.bank_question_fromBank(q.accountName),
                      q.payeeName,
                      context.date(q.date),
                      AmountText(q.amount),
                    ),
                    if (q.note case final note?) CardNote(note),
                    const Divider(height: SpaceTokens.s4),
                    if (q.match case final match?)
                      ..._side(
                        context,
                        q.after ? l.bank_question_recorded : l.bank_question_yours,
                        match.payeeName,
                        context.date(match.date),
                        AmountText(match.amount),
                      )
                    else
                      Sentence(l.bank_question_gone),
                    // Rule 22a: the bank's amount is not the one typed, so the change is shown.
                    if (q.match case final match? when match.amountChanges) ...[
                      const SizedBox(height: SpaceTokens.s2),
                      _AmountChange(
                        l.bank_question_amountChange(
                          context.money(unsigned(match.amount)),
                          context.money(unsigned(q.amount)),
                        ),
                      ),
                    ],
                    if (q.match?.amountHeldBy case final held?)
                      CardNote(context.message('bank.question.amountHeld.$held'))
                    else if (q.match case final match? when !match.sameOffered)
                      CardNote(
                        q.after ? l.bank_question_afterFromFile : l.bank_question_notAdoptable,
                      ),
                    // After the fact the button itself says it keeps the bank's details.
                    if (q.match case final match? when match.sameOffered && !q.after) ...[
                      if (match.adoptsDate) CardNote(l.bank_match_takesDate),
                      if (match.adoptsPayee) CardNote(l.bank_match_takesPayee),
                    ],
                    if (writer) ...[
                      const SizedBox(height: SpaceTokens.s3),
                      Wrap(
                        spacing: SpaceTokens.s2,
                        runSpacing: SpaceTokens.s2,
                        children: [
                          if (q.match?.sameOffered ?? false)
                            Semantics(
                              hint: l.needsYou_note_sameOne,
                              child: FilledButton(
                                onPressed: ready ? () => _answer(q, 'SAME') : null,
                                child: Text(
                                  q.after ? l.bank_answer_after_SAME : l.bank_answer_SAME,
                                ),
                              ),
                            ),
                          OutlinedButton(
                            onPressed: ready ? () => _answer(q, 'NEW') : null,
                            child: Text(q.after ? l.bank_answer_after_NEW : l.bank_answer_NEW),
                          ),
                          // A row already in the ledger can only be removed while both rows still
                          // match; otherwise only Keep both is accepted. Removing deletes it, so it
                          // keeps its warning.
                          if (q.after && q.match != null)
                            TextButton(
                              onPressed: ready ? () => _remove(q) : null,
                              child: Text(l.bank_answer_after_SKIP),
                            )
                          else if (!q.after && _skipping == q.id)
                            Semantics(
                              container: true,
                              label: l.bank_question_skipAsk,
                              child: Wrap(
                                spacing: SpaceTokens.s2,
                                children: [
                                  OutlinedButton(
                                    onPressed: ready ? () => _answer(q, 'SKIP') : null,
                                    child: Text(l.bank_question_skipConfirm),
                                  ),
                                  TextButton(
                                    onPressed: () => setState(() => _skipping = null),
                                    child: Text(l.common_cancel),
                                  ),
                                ],
                              ),
                            )
                          else if (!q.after)
                            TextButton(
                              onPressed: ready ? () => setState(() => _skipping = q.id) : null,
                              child: Text(l.bank_answer_SKIP),
                            ),
                        ],
                      ),
                      if (q.match?.sameOffered ?? false) AnswerNoteText(l.needsYou_note_sameOne),
                    ],
                  ],
                ),
              ),
            ),
          ),
        if (more > 0) gutter(Text(l.bank_questions_more('$more'))),
      ],
    );
  }

  /// "Your $40.00 → bank's $48.00": both go the same way, so the sign says nothing.
  static Money unsigned(Money money) => Money(money.amount.abs(), money.currency);

  List<Widget> _side(
    BuildContext context,
    String heading,
    String? payee,
    String date,
    Widget amount,
  ) {
    final text = Theme.of(context).textTheme;
    // One compact line under the heading: payee · date, then the amount at the end.
    return [
      Text(heading, style: text.labelMedium?.copyWith(color: context.colors.muted)),
      Row(
        spacing: SpaceTokens.s2,
        children: [
          Expanded(
            child: Wrap(
              spacing: SpaceTokens.s1,
              crossAxisAlignment: WrapCrossAlignment.end,
              children: [
                // A payee from a bank file is its own text, in its own direction.
                Text(payee ?? '—', style: text.titleSmall),
                Text('· $date', style: text.bodySmall?.copyWith(color: context.colors.muted)),
              ],
            ),
          ),
          amount,
        ],
      ),
    ];
  }
}

/// "Your $40.00 → bank's $48.00". The arrow is drawn as an icon: the app's own font has no arrow,
/// and a device's fallback font is not one a screenshot can count on.
class _AmountChange extends StatelessWidget {
  const _AmountChange(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    final style = Theme.of(context).textTheme.titleSmall;
    final parts = text.split('→');
    final layout = Directionality.of(context);
    return SizedBox(
      width: double.infinity,
      child: Text.rich(
        TextSpan(
          children: [
            for (var i = 0; i < parts.length; i++) ...[
              if (i > 0)
                WidgetSpan(
                  alignment: PlaceholderAlignment.middle,
                  child: Semantics(
                    label: '→',
                    child: Icon(
                      context.amountDirection == TextDirection.rtl
                          ? Icons.arrow_back
                          : Icons.arrow_forward,
                      size: (style?.fontSize ?? 14) * 1.1,
                    ),
                  ),
                ),
              TextSpan(text: parts[i]),
            ],
          ],
        ),
        style: style,
        textDirection: context.amountDirection,
        textAlign: layout == TextDirection.rtl ? TextAlign.right : TextAlign.left,
      ),
    );
  }
}
