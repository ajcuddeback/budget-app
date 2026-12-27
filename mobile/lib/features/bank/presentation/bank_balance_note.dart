import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart' show Routes;
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/correct_balance_sheet.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bank/domain/bank_check.dart';
import 'package:budget_owl/features/bank/presentation/bank_check_text.dart';
import 'package:budget_owl/features/transactions/presentation/ledger_focus.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// What the bank says about a linked account, beside ours (rules 32 and 32b). Draws nothing for an
/// account with no `bank` field: not linked, or a server older than bank connections.
///
/// When the two differ, one line in a sunk box says *"Your bank says $2,510.15, which is $30.00
/// more."* (accounts.md, *Redesign (A)*, the web's wording on every page). Tapping it opens on *"2
/// charges you have aren't at the bank yet."* and lists them, each opening its row in Transactions,
/// where its usual actions are, and under them *Use the bank's balance*. Then, a line each, the day
/// of the bank's balance and when Budget Owl last reached the bank, or that it cannot now (#174).
/// **Nothing is ever corrected by itself**: [onCorrect] opens Correct balance with the bank's figure
/// in it.
class BankBalanceNote extends ConsumerStatefulWidget {
  const BankBalanceNote({required this.account, this.onCorrect, this.checkShown = true, super.key});

  final Account account;

  /// False on the Accounts tab, whose row chip already says when the bank was last reached: the
  /// *Checked with your bank* line is left out there. A failing check is said either way.
  final bool checkShown;

  /// Null when the person may not correct it (a viewer, an archived account, offline).
  final VoidCallback? onCorrect;

  @override
  ConsumerState<BankBalanceNote> createState() => _BankBalanceNoteState();
}

class _BankBalanceNoteState extends ConsumerState<BankBalanceNote> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final account = widget.account;
    final bank = account.bank;
    if (bank == null) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final synced = bank.lastSyncedAt;
    final balance = bank.balance;
    final ours = bank.ledgerBalance;
    final difference = bank.difference;
    final comparable = ours != null && difference != null;
    final differs =
        balance != null && ours != null && difference != null && difference.amount.sign != 0;
    final now = ref.watch(clockProvider)();
    final check = BankCheck(checkedAt: synced, failing: bank.checkFailing);
    // Where a chip says when the bank was last reached; a failing check still says so here.
    final checked = widget.checkShown ? null : checkedText(context, synced, now);
    final gapLine = !differs
        ? null
        : difference.isNegative
        ? l.bank_gap_saysLess(
            context.money(balance),
            context.money(Money(difference.amount.abs(), difference.currency)),
          )
        : l.bank_gap_saysMore(
            context.money(balance),
            context.money(Money(difference.amount.abs(), difference.currency)),
          );
    final Widget? gap = gapLine == null
        ? null
        : Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Semantics(
                button: true,
                expanded: _open,
                child: InkWell(
                  onTap: () => setState(() => _open = !_open),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: 48),
                    child: Row(
                      spacing: SpaceTokens.s2,
                      children: [
                        Icon(
                          Icons.info_outline,
                          // Grows with the text, as the words beside it do.
                          size: MediaQuery.textScalerOf(context)
                              .scale(SizeTokens.chipIcon + SpaceTokens.s1),
                          color: context.colors.ink2,
                        ),
                        Expanded(
                          child: Sentence(
                            gapLine,
                            style: text.titleSmall?.copyWith(color: context.colors.ink),
                          ),
                        ),
                        Icon(
                          _open ? Icons.expand_less : Icons.expand_more,
                          color: context.colors.ink2,
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              if (_open)
                _GapReasons(
                  accountId: account.id,
                  // Under the reasons, not on the row; not while bank questions may close the gap.
                  onCorrect: bank.openQuestions > 0 ? null : widget.onCorrect,
                ),
            ],
          );
    return Semantics(
      container: true,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (gap != null)
            Container(
              padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s3),
              decoration: BoxDecoration(
                color: context.colors.surfaceSunk,
                borderRadius: BorderRadius.circular(RadiusTokens.md),
              ),
              child: gap,
            )
          else if (balance != null && bank.asOfDate != null && !comparable)
            // Only when Budget Owl's figure is not there to compare (a server a release behind):
            // when the two agree, the lines below say all there is to say.
            CardNote(l.bank_note_balance(context.money(balance), context.date(bank.asOfDate!))),
          // The day of the bank's balance and, apart, when the bank was last reached (#174). The
          // day is left to the older line that already says it when the two cannot be compared.
          for (final line in bankLines(
            context,
            figureDay: balance != null && comparable ? bank.asOfDate : null,
            check: check,
            now: now,
          ))
            if (line != checked) CardNote(line),
          if (bank.openQuestions > 0) ...[
            CardNote(l.bank_note_answerFirst),
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: () => context.go(Routes.needsYou),
                child: Text(l.bank_questions_title),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

/// The likely reasons, read from the server when the line is opened (rule 32b). Read-only.
class _GapReasons extends ConsumerWidget {
  const _GapReasons({required this.accountId, required this.onCorrect});

  final String accountId;

  /// *Use the bank's balance*, under what explains the difference. Null when not offered.
  final VoidCallback? onCorrect;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final snapshot = ref.watch(bankGapProvider(accountId));
    final gap = snapshot.data;
    final correct = onCorrect;
    final useBank = correct == null
        ? null
        : Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(onPressed: correct, child: Text(l.bank_note_correct)),
          );
    final Widget body;
    if (gap == null) {
      body = snapshot.error != null
          ? Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [CardNote(l.bank_gap_loadFailed), ?useBank],
            )
          : const Padding(
              padding: EdgeInsetsDirectional.all(SpaceTokens.s2),
              child: LinearProgressIndicator(),
            );
    } else {
      final notAtBank = gap.notAtBank;
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (notAtBank.count > 0) ...[
            CardNote(
              notAtBank.count == 1
                  ? l.bank_gap_notAtBankOne
                  : l.bank_gap_notAtBankCount('${notAtBank.count}'),
            ),
            for (final entry in notAtBank.entries) _GapRow(entry: entry),
            if (notAtBank.more > 0) CardNote(l.bank_gap_more('${notAtBank.more}')),
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Sentence(
                gap.unexplained.amount.sign == 0
                    ? l.bank_gap_whole
                    : l.bank_gap_rest(context.money(gap.unexplained)),
              ),
            ),
          ] else
            Sentence(l.bank_gap_nothing),
          ?useBank,
          if (gap.later.count > 0) ...[
            CardNote(l.bank_gap_later(context.date(gap.asOfDate))),
            for (final entry in gap.later.entries) _GapRow(entry: entry),
            if (gap.later.more > 0) CardNote(l.bank_gap_more('${gap.later.more}')),
          ],
        ],
      );
    }
    return Container(
      padding: const EdgeInsetsDirectional.only(start: SpaceTokens.s3, bottom: SpaceTokens.s2),
      decoration: BoxDecoration(
        border: BorderDirectional(start: BorderSide(color: context.colors.divider, width: 2)),
      ),
      child: body,
    );
  }
}

/// One entry: opens it in Transactions, on its account and day, where its actions are.
class _GapRow extends ConsumerWidget {
  const _GapRow({required this.entry});

  final GapEntry entry;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final text = Theme.of(context).textTheme;
    return InkWell(
      onTap: () {
        ref.read(ledgerFocusProvider.notifier).transaction = entry.transactionId;
        context.go(Routes.transactions);
      },
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: 48),
        child: Row(
          spacing: SpaceTokens.s2,
          children: [
            // The payee above its date, so a large text size still shows the name.
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(entry.payeeName ?? context.l10n.transactions_noPayee),
                  Text(
                    context.date(entry.date),
                    style: text.bodySmall?.copyWith(color: context.colors.muted),
                  ),
                ],
              ),
            ),
            AmountText(entry.amount),
          ],
        ),
      ),
    );
  }
}

/// Correct balance with the bank's figure and day filled in (rule 32). Returns the notice to show,
/// or null when nothing was recorded. The person checks and saves; nothing is written here.
Future<String?> correctToBank(BuildContext context, Account account) async {
  final bank = account.bank;
  final balance = bank?.balance;
  if (bank == null || balance == null) return null;
  final sign = balance.isNegative ? '-' : '';
  return await showCorrectBalanceSheet(
    context,
    account,
    statedBalance: '$sign${magnitudeOf(balance.amount.toString())}',
    asOf: bank.asOfDate,
  );
}
