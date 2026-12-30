import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/bank/data/bank_pairs_repository.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart';
import 'package:nightjar/features/bank/domain/bank_pairs.dart';
import 'package:nightjar/features/bills/data/statement_names.dart';
import 'package:nightjar/features/needs_you/data/answering.dart';
import 'package:nightjar/features/needs_you/domain/needs_you.dart' show NeedsYouKind, Shown;
import 'package:nightjar/shared/widgets/bo_icons.g.dart';
import 'package:nightjar/shared/widgets/inbox.dart';
import 'package:nightjar/shared/widgets/mascot_note.dart';
import 'package:nightjar/shared/widgets/payee_avatar.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// "$500.00 into Citi · Nov 5" or "$500.00 from Checking · Nov 5".
String bankPairRowLine(BuildContext context, BankPairRow row) {
  final l = context.l10n;
  final amount = context.money(row.size);
  final date = context.date(row.date);
  return row.leaving
      ? l.bank_pairs_rowOut(amount, row.accountName, date)
      : l.bank_pairs_rowIn(amount, row.accountName, date);
}

/// "Paired the $500.00 card payment from Checking (Nov 3 → Nov 5)".
String bankPairNoticeLine(BuildContext context, BankPairNotice notice) {
  final l = context.l10n;
  final amount = context.money(notice.amount);
  final fromDate = context.date(notice.from.date);
  final toDate = context.date(notice.to.date);
  return notice.cardPayment
      ? l.bank_pairs_paired_card(amount, notice.from.accountName, fromDate, toDate)
      : l.bank_pairs_paired_transfer(
          amount,
          notice.from.accountName,
          notice.to.accountName,
          fromDate,
          toDate,
        );
}

/// The matcher's part of "Needs you" (ADR-0082): "Which account paid this?" and "Paid from an
/// account Budget Owl doesn't track?", each one inbox item with two answers; or, with [review],
/// only what it matched on its own, each with Undo. Draws nothing when there is none, or on a
/// server a release behind. A viewer reads them and has no buttons.
class BankPairInboxSection extends ConsumerStatefulWidget {
  const BankPairInboxSection({
    this.gutter = true,
    this.review = false,
    this.headed = true,
    this.shown,
    super.key,
  });

  /// False inside the check-in's step, which already has its own gutters and heading.
  final bool gutter;

  /// False on *Needs you* and Home, whose own headings are over every kind of question and over
  /// what was done for you.
  final bool headed;

  /// How many of each kind to draw (Home's first three); every one when null.
  final Shown? shown;

  /// Only what was matched, with Undo (the bank screen, above "Needs you"); otherwise only the
  /// questions.
  final bool review;

  @override
  ConsumerState<BankPairInboxSection> createState() => _BankPairInboxSectionState();
}

class _BankPairInboxSectionState extends ConsumerState<BankPairInboxSection> {
  bool _busy = false;
  String? _open;
  String? _error;
  String? _done;

  Future<void> _send(Future<void> Function(BankPairsWriter writer) write, String said) async {
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = true;
      _error = null;
      _done = null;
    });
    try {
      await write(ref.read(bankPairsWriterProvider));
      if (mounted) setState(() => _done = said);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = false);
    }
  }

  void _answer(String id, String answer, {String? withId}) => _send(
    (writer) => writer.answer(id, answer, withTransactionId: withId),
    context.message('bank.pairs.answered.$answer'),
  );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final overview = ref.watch(bankPairsProvider).data;
    if (overview == null) return const SizedBox.shrink();
    final paired = widget.review ? overview.paired : const <BankPairNotice>[];
    List<T> cut<T>(List<T> all, NeedsYouKind kind) =>
        widget.review ? <T>[] : all.take(widget.shown?[kind] ?? all.length).toList();
    final questions = cut(overview.questions, NeedsYouKind.pairQuestion);
    final asks = cut(overview.asks, NeedsYouKind.pairAsk);
    if (questions.isEmpty && asks.isEmpty && paired.isEmpty && _error == null && _done == null) {
      return const SizedBox.shrink();
    }
    // "Needs you" is headed by the "Same one?" list above when it has any; otherwise here.
    final headed =
        widget.headed &&
        widget.gutter &&
        (questions.isNotEmpty || asks.isNotEmpty) &&
        (ref.watch(bankQuestionsProvider).data?.content.isEmpty ?? true);
    final text = Theme.of(context).textTheme;
    final ready = writer && online && !_busy && !ref.watch(needsYouAnsweringProvider);
    VoidCallback? when(VoidCallback act) => ready ? act : null;
    Widget gutter(Widget child) => widget.gutter ? Gutter(child: child) : child;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (headed)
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
                  style: text.bodyMedium?.copyWith(color: context.colors.ink2),
                ),
              ],
            ),
          ),
        if (_done != null) gutter(NoticeBanner(text: _done!, success: true)),
        if (_error != null) gutter(NoticeBanner(text: _error!, icon: Icons.error_outline)),
        if (paired.isNotEmpty) ...[
          if (widget.headed)
            gutter(
              Semantics(
                header: true,
                child: Text(l.bank_pairs_matchedTitle, style: text.titleLarge),
              ),
            ),
          for (final notice in paired)
            gutter(
              InboxItem(
                key: ValueKey('matched-${notice.id}'),
                title: bankPairNoticeLine(context, notice),
                actions: [
                  if (writer)
                    InboxAction(
                      l.bank_pairs_undo,
                      when(() => _send((w) => w.undo(notice.id), l.bank_pairs_undone)),
                    ),
                ],
              ),
            ),
        ],
        for (final question in questions)
          if (question.isTransfer)
            gutter(
              InboxItem(
                key: ValueKey('transfer-${question.row.transactionId}'),
                leading: PayeeAvatar(
                  name: question.row.accountName,
                  icon: BoIcons.repeat,
                  size: AvatarSize.sm,
                ),
                title: l.bank_pairs_question_transfer(question.candidates.single.accountName),
                detail: bankPairRowLine(context, question.row),
                note: l.needsYou_note_pair,
                actions: [
                  if (writer) ...[
                    InboxAction(
                      l.bank_pairs_transferYes,
                      when(
                        () => _answer(
                          question.row.transactionId,
                          'PAIR',
                          withId: question.candidates.single.transactionId,
                        ),
                      ),
                      primary: true,
                    ),
                    InboxAction(
                      l.bank_pairs_transferNo,
                      when(() => _answer(question.row.transactionId, 'NONE')),
                    ),
                  ],
                ],
              ),
            )
          else
            gutter(
              InboxItem(
                key: ValueKey('question-${question.row.transactionId}'),
                leading: PayeeAvatar(
                  name: question.row.accountName,
                  icon: BoIcons.repeat,
                  size: AvatarSize.sm,
                ),
                title: question.row.leaving ? l.bank_pairs_question_out : l.bank_pairs_question_in,
                detail: bankPairRowLine(context, question.row),
                note: l.needsYou_note_pair,
                actions: [
                  if (writer) ...[
                    InboxAction(
                      l.bank_pairs_choose,
                      when(
                        () => setState(
                          () => _open = _open == question.row.transactionId
                              ? null
                              : question.row.transactionId,
                        ),
                      ),
                      primary: true,
                    ),
                    InboxAction(
                      l.bank_pairs_none,
                      when(() => _answer(question.row.transactionId, 'NONE')),
                    ),
                  ],
                ],
                child: writer && _open == question.row.transactionId
                    ? Wrap(
                        spacing: SpaceTokens.s2,
                        runSpacing: SpaceTokens.s2,
                        children: [
                          for (final candidate in question.candidates)
                            OutlinedButton(
                              onPressed: when(
                                () => _answer(
                                  question.row.transactionId,
                                  'PAIR',
                                  withId: candidate.transactionId,
                                ),
                              ),
                              child: Text(
                                l.bank_pairs_candidate(
                                  candidate.accountName,
                                  context.date(candidate.date),
                                ),
                              ),
                            ),
                        ],
                      )
                    : null,
              ),
            ),
        for (final ask in asks)
          gutter(
            InboxItem(
              key: ValueKey('ask-${ask.row.transactionId}'),
              leading: PayeeAvatar(
                name: ask.row.accountName,
                icon: BoIcons.card,
                size: AvatarSize.sm,
              ),
              title: l.bank_pairs_ask_title,
              detail: bankPairRowLine(context, ask.row),
              note: l.needsYou_note_outside,
              actions: [
                if (writer) ...[
                  InboxAction(
                    l.bank_pairs_ask_yes,
                    when(() => _answer(ask.row.transactionId, 'OUTSIDE')),
                    primary: true,
                  ),
                  InboxAction(
                    l.bank_pairs_ask_no,
                    when(() => _answer(ask.row.transactionId, 'NONE')),
                  ),
                ],
              ],
            ),
          ),
      ],
    );
  }
}

/// What was matched on its own leaves Home's line and *Needs you*'s *Done for you*: the bank's pairs
/// are dismissed and the bills marked paid (#163) reviewed. The pairs and the marks stand. It is an
/// answer like any other: refused while another is in flight ([NeedsYouAnswering]).
Future<void> hideMatched(WidgetRef ref) async {
  final answering = ref.read(needsYouAnsweringProvider.notifier);
  if (!answering.begin()) return;
  try {
    final paired = [
      for (final p in ref.read(bankPairsProvider).data?.paired ?? <BankPairNotice>[]) p.id,
    ];
    final marked = [
      for (final m in ref.read(billMatchesProvider).data?.marked ?? <BillMark>[]) m.id,
    ];
    await Future.wait([
      if (paired.isNotEmpty) ref.read(bankPairsWriterProvider).dismiss(paired),
      if (marked.isNotEmpty) ref.read(statementNamesWriterProvider).reviewed(marked),
    ]);
  } finally {
    answering.end();
  }
}

/// "Rent and Cleaner are marked paid.": at most two names, then how many more.
String? markedNames(BuildContext context, List<BillMark> marks) {
  final l = context.l10n;
  final names = [for (final m in marks) m.billName];
  return switch (names) {
    [] => null,
    [final one] => l.home_matched_namesOne(one),
    [final first, final second] => l.home_matched_namesTwo(first, second),
    [final first, final second, ...final rest] => l.home_matched_namesMore(
      first,
      second,
      intl.NumberFormat.decimalPattern(context.localeName).format(rest.length),
    ),
  };
}

/// Home's matched line (dashboard.md, *Redesign (A)*): what the bank matched on its own, counted
/// once, the bills it marked paid by name, **Review** (opens *Needs you*) and, for a member, Hide.
/// Shown only when there is something, so a household without a bank connection sees none.
class HomeMatchedLine extends ConsumerStatefulWidget {
  const HomeMatchedLine({required this.onOpen, super.key});

  final VoidCallback onOpen;

  @override
  ConsumerState<HomeMatchedLine> createState() => _HomeMatchedLineState();
}

class _HomeMatchedLineState extends ConsumerState<HomeMatchedLine> {
  bool _hiding = false;

  Future<void> _hide() async {
    setState(() => _hiding = true);
    try {
      await hideMatched(ref);
    } on AppError {
      // Hiding a line is a convenience: a failure leaves it showing, which is true.
    } finally {
      if (mounted) setState(() => _hiding = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final paired = ref.watch(bankPairsProvider).data?.paired ?? const <BankPairNotice>[];
    final marks = ref.watch(billMatchesProvider).data?.marked ?? const <BillMark>[];
    final matched = paired.length + marks.length;
    if (matched == 0) return const SizedBox.shrink();
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    return Gutter(
      child: MascotNote(
        key: const ValueKey('home-bank-matched'),
        mood: MascotMood.wink,
        tone: MascotNoteTone.brand,
        title: matched == 1 ? l.bank_home_matchedOne : l.bank_home_matched(numbers.format(matched)),
        text: markedNames(context, marks),
        actions: [
          TextButton(onPressed: widget.onOpen, child: Text(l.bank_home_review)),
          if (writer)
            TextButton(
              onPressed: online && !_hiding && !ref.watch(needsYouAnsweringProvider) ? _hide : null,
              child: Text(l.bank_home_hide),
            ),
        ],
      ),
    );
  }
}
