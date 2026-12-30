import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/debt/domain/debt.dart';

/// **Follow the linked card** (ADR-0092, docs/features/debt-plan.md): which card accounts a
/// hand-kept card debt may follow, and which one looks like the same card.
///
/// The same rules as the web's `data/follow-card.ts`, case for case. The server decides; these only
/// decide what to offer, so a stale list is refused there (`409 card-in-debt-plan`,
/// `card-has-debt`) rather than counted twice. A look-alike is a suggestion the person confirms,
/// never a link: nothing is linked by name.

/// A credit-card debt kept by hand, in the plan and still owing: the only kind that may follow.
bool canFollowACard(Debt debt) =>
    debt.kind == 'CREDIT_CARD' && !debt.balanceFromAccount && !debt.archived && !debt.paidOff;

/// The card accounts [debt] may follow: the household's open cards in its currency that no
/// card-backed debt reads (archived or not, as the server's unique link is) and no other debt in
/// the plan is held at. [debts] is every debt, the archived ones included.
List<Account> followCandidates(Debt debt, List<Account> accounts, List<Debt> debts) {
  if (!canFollowACard(debt)) return const [];
  return [
    for (final account in accounts)
      if (account.type == 'CREDIT_CARD' &&
          !account.archived &&
          account.currency == debt.currency &&
          !debts.any(
            (other) =>
                other.accountId == account.id &&
                (other.balanceFromAccount || (other.id != debt.id && !other.archived)),
          ))
        account,
  ];
}

/// The one candidate that looks like the same card: the card the debt is held at, else the only
/// one with the same name (ignoring case, punctuation and the words *credit* and *card*) or whose
/// last four digits are in the debt's name. Null when none, or when more than one does.
Account? suggestedCard(Debt debt, List<Account> candidates) {
  for (final account in candidates) {
    if (account.id == debt.accountId) return account;
  }
  final alike = [
    for (final account in candidates)
      if (_looksLike(debt, account)) account,
  ];
  return alike.length == 1 ? alike.single : null;
}

/// The hand-kept debt that looks like [card], for the card's row on Accounts. Null when none, or
/// when more than one does. [debts] is every debt the screen has.
Debt? handKeptLike(Account card, List<Account> accounts, List<Debt> debts) {
  final alike = [
    for (final debt in debts)
      if (suggestedCard(debt, followCandidates(debt, accounts, debts))?.id == card.id) debt,
  ];
  return alike.length == 1 ? alike.single : null;
}

bool _looksLike(Debt debt, Account account) {
  final name = _words(debt.name);
  if (name.isNotEmpty && name == _words(account.name)) return true;
  final four = account.lastFour;
  return four != null && RegExp('(^|\\D)$four(\\D|\$)').hasMatch(debt.name);
}

const _leftOut = {'credit', 'card'};

String _words(String name) => name
    .toLowerCase()
    .split(RegExp(r'[^\p{L}\p{N}]+', unicode: true))
    .where((word) => word.isNotEmpty && !_leftOut.contains(word))
    .join(' ');
