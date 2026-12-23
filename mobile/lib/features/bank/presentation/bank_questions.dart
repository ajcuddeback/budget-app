import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bank/presentation/bank_text.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The "Same one?" list (rules 22 to 25): each held bank row beside the entry it resembles. Draws
/// nothing when there is none, or on a server without bank connections. An answer writes at once.
/// A viewer reads the questions and has no buttons.
class BankQuestionsSection extends ConsumerStatefulWidget {
  const BankQuestionsSection({this.gutter = true, super.key});

  /// False inside the check-in's step, which already has its own gutters.
  final bool gutter;

  @override
  ConsumerState<BankQuestionsSection> createState() => _BankQuestionsSectionState();
}

class _BankQuestionsSectionState extends ConsumerState<BankQuestionsSection> {
  String? _busy;
  String? _error;

  Future<void> _answer(BankQuestion question, String answer) async {
    final l = context.l10n;
    if (answer == 'SKIP') {
      // Never asked again, so asked for once more here.
      final confirmed = await confirmAction(
        context,
        heading: l.bank_match_skipTitle,
        message: l.bank_match_skipBody,
        action: l.bank_match_skip,
        destructive: true,
      );
      if (!confirmed || !mounted) return;
    }
    setState(() {
      _busy = question.id;
      _error = null;
    });
    try {
      await ref.read(bankWriterProvider).answer(question, answer);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = bankErrorText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final questions = ref.watch(bankQuestionsProvider).data;
    if (questions == null || (questions.content.isEmpty && _error == null)) {
      return const SizedBox.shrink();
    }
    final text = Theme.of(context).textTheme;
    final more = questions.totalElements - questions.content.length;
    Widget gutter(Widget child) => widget.gutter ? Gutter(child: child) : child;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        gutter(
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Semantics(header: true, child: Text(l.bank_match_heading, style: text.titleLarge)),
              Text(
                l.bank_match_lede,
                style: text.bodyMedium?.copyWith(color: context.colors.muted),
              ),
            ],
          ),
        ),
        if (_error != null) gutter(NoticeBanner(text: _error!, icon: Icons.error_outline)),
        for (final q in questions.content)
          gutter(
            Card(
              key: ValueKey(q.id),
              margin: EdgeInsetsDirectional.zero,
              child: Padding(
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    ..._side(
                      context,
                      '${l.bank_match_fromBank} · ${q.accountName}',
                      q.payeeName,
                      context.date(q.date),
                      AmountText(q.amount),
                    ),
                    if (q.note case final note?) CardNote(note),
                    const Divider(height: SpaceTokens.s6),
                    if (q.match case final match?)
                      ..._side(
                        context,
                        l.bank_match_recorded,
                        match.payeeName,
                        context.date(match.date),
                        AmountText(match.amount),
                      )
                    else
                      Sentence(l.bank_match_gone),
                    if (q.match case final match? when match.sameOffered) ...[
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
                            FilledButton(
                              onPressed: online && _busy == null ? () => _answer(q, 'SAME') : null,
                              child: Text(l.bank_match_same),
                            ),
                          OutlinedButton(
                            onPressed: online && _busy == null ? () => _answer(q, 'NEW') : null,
                            child: Text(l.bank_match_new),
                          ),
                          TextButton(
                            onPressed: online && _busy == null ? () => _answer(q, 'SKIP') : null,
                            child: Text(l.bank_match_skip),
                          ),
                        ],
                      ),
                    ],
                  ],
                ),
              ),
            ),
          ),
        if (more > 0) gutter(Text(l.bank_match_more('$more'))),
      ],
    );
  }

  List<Widget> _side(
    BuildContext context,
    String heading,
    String? payee,
    String date,
    Widget amount,
  ) {
    final text = Theme.of(context).textTheme;
    return [
      Text(heading, style: text.labelMedium?.copyWith(color: context.colors.muted)),
      Wrap(
        alignment: WrapAlignment.spaceBetween,
        spacing: SpaceTokens.s2,
        children: [
          // A payee from a bank file is its own text, in its own direction.
          Text(payee ?? '—', style: text.titleMedium),
          amount,
        ],
      ),
      CardNote(date),
    ];
  }
}
