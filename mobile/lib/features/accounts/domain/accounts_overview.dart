import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/shared/figures.dart';

/// The icon file in `design/icons/` an account type is drawn with (design/README.md).
String accountIcon(String type) => switch (type) {
  'CHECKING' => 'bank',
  'SAVINGS' => 'piggy',
  'CREDIT_CARD' => 'card',
  'CASH' => 'wallet',
  'INVESTMENT' => 'chart',
  _ => 'wallet',
};

String debtIcon(String type) => switch (type) {
  'CREDIT_CARD' || 'LINE_OF_CREDIT' => 'card',
  'CAR_LOAN' => 'car',
  'STUDENT_LOAN' => 'bulb',
  'MORTGAGE' => 'house',
  'PERSONAL_LOAN' => 'coins',
  'MEDICAL' => 'heart',
  _ => 'receipt',
};

/// Which small actions a kept-by-hand row offers (accounts.md, *Redesign (A)*).
typedef HandActions = ({bool pay, bool importStatement, bool updateBalance});

HandActions handActions(String type) => (
  pay: type == 'CREDIT_CARD',
  importStatement: type == 'CHECKING' || type == 'CREDIT_CARD',
  updateBalance: type == 'SAVINGS' || type == 'CASH',
);

/// One row of *What you owe*: the debt and where its balance comes from.
typedef OwedRow = ({Debt debt, bool fromBank, bool estimate});

typedef AccountGroups = ({List<Account> linked, List<Account> byHand, List<OwedRow> owed});

/// The three groups of the Accounts tab, as the web's `groupAccounts`. Every open account lands in
/// exactly one of *Linked* or *Kept by hand*. A debt whose balance is an open account's ledger (a
/// card added to the plan from its page) is already a row above, so it is not listed twice.
AccountGroups groupAccounts(
  List<Account> accounts,
  List<Debt> debts,
  List<BankConnection> connections,
) {
  final open = [
    for (final a in accounts)
      if (!a.archived) a,
  ];
  final openIds = {for (final a in open) a.id};
  final bankDebtIds = {
    for (final c in connections)
      for (final loan in c.loans) loan.debtId,
  };
  return (
    linked: [
      for (final a in open)
        if (a.bank != null) a,
    ],
    byHand: [
      for (final a in open)
        if (a.bank == null) a,
    ],
    owed: [
      for (final d in debts)
        if (!d.archived &&
            !(d.balanceFromAccount && d.accountId != null && openIds.contains(d.accountId)) &&
            (signOf(d.balance) ?? 1) > 0)
          (debt: d, fromBank: bankDebtIds.contains(d.id), estimate: d.balanceSource == 'ESTIMATED'),
    ],
  );
}

/// The `bankName` of the link that feeds an account.
String? bankNameOf(String accountId, List<BankConnection> connections) {
  for (final c in connections) {
    for (final link in c.links) {
      if (link.accountId == accountId) return link.bankName;
    }
  }
  return null;
}

/// The newest `bank.lastSyncedAt` of the linked accounts, or null before any check.
DateTime? newestSync(List<Account> linked) {
  DateTime? newest;
  for (final a in linked) {
    final at = a.bank?.lastSyncedAt;
    if (at != null && (newest == null || at.isAfter(newest))) newest = at;
  }
  return newest;
}

/// The soonest scheduled check across connections, or null when none will run.
DateTime? soonestCheck(List<BankConnection> connections) {
  DateTime? soonest;
  for (final c in connections) {
    final at = c.nextCheckAt;
    if (at != null && (soonest == null || at.isBefore(soonest))) soonest = at;
  }
  return soonest;
}

/// The connections *Check now* asks: those with a linked account.
List<BankConnection> connectionsToCheck(List<BankConnection> connections) => [
  for (final c in connections)
    if (c.links.isNotEmpty) c,
];

/// What the currency card says beside the server's figure. Nothing here is a sum.
typedef CurrencyCard = ({int count, List<String> apart});

CurrencyCard currencyCard(List<Account> accounts, String base) {
  final open = [
    for (final a in accounts)
      if (!a.archived) a,
  ];
  return (
    count: open.where((a) => a.currency == base).length,
    apart: [
      for (final a in open)
        if (a.currency != base) a.name,
    ],
  );
}

/// The Accounts list's tabs (0.9.1), in this order, as the web's `ACCOUNT_TABS`. Every account
/// type and every debt type lands in exactly one (accounts.md, *Tabs by type*).
enum AccountTab { cash, cards, loans, investments }

/// `CHECKING`, `SAVINGS`, `CASH` and a type this client does not know are cash; `CREDIT_CARD` a
/// card; `INVESTMENT` an investment.
AccountTab tabOfAccountType(String type) => switch (type) {
  'CREDIT_CARD' => AccountTab.cards,
  'INVESTMENT' => AccountTab.investments,
  _ => AccountTab.cash,
};

/// A revolving debt (`CREDIT_CARD`, `LINE_OF_CREDIT`) sits with the cards; every installment debt
/// is a loan.
AccountTab tabOfDebtType(String type) =>
    type == 'CREDIT_CARD' || type == 'LINE_OF_CREDIT' ? AccountTab.cards : AccountTab.loans;

/// One tab: its open accounts, in the server's order (by name), and the debts listed in it.
typedef AccountTabView = ({AccountTab id, List<Account> accounts, List<OwedRow> owed});

/// The tabs that hold something, in [AccountTab] order. *Loans* is kept while the debts could not
/// be read, so the failure is said where the loans would be.
List<AccountTabView> tabsOf(
  List<Account> accounts,
  AccountGroups groups, {
  bool debtsFailed = false,
}) =>
    [
          for (final id in AccountTab.values)
            (
              id: id,
              // The list's own order, linked and by hand together.
              accounts: [
                for (final a in accounts)
                  if (!a.archived && tabOfAccountType(a.type) == id) a,
              ],
              owed: [
                for (final row in groups.owed)
                  if (tabOfDebtType(row.debt.type) == id) row,
              ],
            ),
        ]
        .where(
          (t) =>
              t.accounts.isNotEmpty ||
              t.owed.isNotEmpty ||
              (t.id == AccountTab.loans && debtsFailed),
        )
        .toList();

/// The tab to show: the remembered one while it still holds something, else the first.
AccountTab? chosenTab(List<AccountTabView> tabs, AccountTab? remembered) {
  for (final t in tabs) {
    if (t.id == remembered) return t.id;
  }
  return tabs.isEmpty ? null : tabs.first.id;
}
