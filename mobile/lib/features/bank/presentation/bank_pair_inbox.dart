import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank_pairs.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "$500.00 into Amex · Nov 5" or "$500.00 from Checking · Nov 5".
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
  const BankPairInboxSection({this.gutter = true, this.review = false, super.key});

  /// False inside the check-in's step, which already has its own gutters and heading.
  final bool gutter;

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
    final questions = widget.review ? const <BankPairQuestion>[] : overview.questions;
    final asks = widget.review ? const <BankPairWaiting>[] : overview.asks;
    if (questions.isEmpty && asks.isEmpty && paired.isEmpty && _error == null && _done == null) {
      return const SizedBox.shrink();
    }
    // "Needs you" is headed by the "Same one?" list above when it has any; otherwise here.
    final headed =
        widget.gutter &&
        (questions.isNotEmpty || asks.isNotEmpty) &&
        (ref.watch(bankQuestionsProvider).data?.content.isEmpty ?? true);
    final text = Theme.of(context).textTheme;
    final ready = writer && online && !_busy;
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
                  style: text.bodyMedium?.copyWith(color: context.colors.muted),
                ),
              ],
            ),
          ),
        if (_done != null) gutter(NoticeBanner(text: _done!, success: true)),
        if (_error != null) gutter(NoticeBanner(text: _error!, icon: Icons.error_outline)),
        if (paired.isNotEmpty) ...[
          gutter(
            Semantics(header: true, child: Text(l.bank_pairs_matchedTitle, style: text.titleLarge)),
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
          gutter(
            InboxItem(
              key: ValueKey('question-${question.row.transactionId}'),
              title: question.row.leaving ? l.bank_pairs_question_out : l.bank_pairs_question_in,
              detail: bankPairRowLine(context, question.row),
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
              title: l.bank_pairs_ask_title,
              detail: bankPairRowLine(context, ask.row),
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

/// Home's one quiet line (0.8.0 simplicity rule): what the bank matched on its own, counted once,
/// with Review and, for a member, Hide. Shown only when there is something, so a household without
/// a bank connection sees Home as it was. What needs an answer is counted in the check-in card's
/// "waiting on you", which the server counts (ADR-0082), never here as well.
class HomeBankLines extends ConsumerStatefulWidget {
  const HomeBankLines({required this.onOpen, super.key});

  /// Opens "Needs you" (the bank screen).
  final VoidCallback onOpen;

  @override
  ConsumerState<HomeBankLines> createState() => _HomeBankLinesState();
}

class _HomeBankLinesState extends ConsumerState<HomeBankLines> {
  bool _hiding = false;

  Future<void> _hide(List<String> paired, List<String> marked) async {
    setState(() => _hiding = true);
    try {
      if (paired.isNotEmpty) await ref.read(bankPairsWriterProvider).dismiss(paired);
      // The bills marked paid (#163) leave Home too: their "reviewed".
      if (marked.isNotEmpty) await ref.read(statementNamesWriterProvider).reviewed(marked);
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
    final overview = ref.watch(bankPairsProvider).data ?? const BankPairOverview();
    final marks = ref.watch(billMatchesProvider).data?.marked ?? const <BillMark>[];
    // One line for both: the bank's transfers and card payments, and bills marked paid (#163).
    final matched = overview.paired.length + marks.length;
    if (matched == 0) return const SizedBox.shrink();
    return Gutter(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s2,
        children: [
          if (matched > 0)
            InboxLine(
              key: const ValueKey('home-bank-matched'),
              text: matched == 1 ? l.bank_home_matchedOne : l.bank_home_matched('$matched'),
              openLabel: l.bank_home_review,
              onOpen: widget.onOpen,
              hideLabel: writer ? l.bank_home_hide : null,
              onHide: writer && online && !_hiding
                  ? () => _hide(
                      [for (final p in overview.paired) p.id],
                      [for (final m in marks) m.id],
                    )
                  : null,
            ),
        ],
      ),
    );
  }
}
