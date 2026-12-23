import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/correct_balance_sheet.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// What the bank says about a linked account, beside ours (rule 32). Draws nothing for an account
/// with no `bank` field: not linked, or a server older than bank connections. **Nothing is ever
/// corrected by itself**: [onCorrect] opens Correct balance with the bank's figure in it.
class BankBalanceNote extends ConsumerWidget {
  const BankBalanceNote({required this.account, this.onCorrect, super.key});

  final Account account;

  /// Null when the person may not correct it (a viewer, an archived account, offline).
  final VoidCallback? onCorrect;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final bank = account.bank;
    if (bank == null) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final synced = bank.lastSyncedAt;
    final balance = bank.balance;
    final difference = bank.difference;
    final differs = difference != null && difference.amount.sign != 0;
    return Semantics(
      container: true,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (balance != null && bank.asOfDate != null)
            CardNote(l.bank_balanceOn(context.money(balance), context.date(bank.asOfDate!))),
          if (synced != null)
            CardNote(
              l.bank_account_synced(
                agoText(l, ref.watch(clockProvider)(), synced, context.localeName),
              ),
            ),
          if (differs) ...[
            if (bank.ledgerBalance case final ours?)
              CardNote(l.bank_account_ours(context.money(ours))),
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Sentence(
                l.bank_account_difference(context.money(difference)),
                style: text.titleSmall?.copyWith(color: context.colors.accentText),
              ),
            ),
          ],
          if (bank.openQuestions > 0) ...[
            CardNote(l.bank_account_answerFirst),
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: () => context.go('/more/bank'),
                child: Text(l.bank_match_heading),
              ),
            ),
          ] else if (differs && onCorrect != null)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(onPressed: onCorrect, child: Text(l.accounts_correctBalance)),
            ),
        ],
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
