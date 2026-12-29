import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';

/// Bank connections as the server sends them (bank-connections.md, Shapes, as built). Amounts are
/// wire strings read into [Money]; nothing here is ever a `double`, and nothing holds a token.

/// `GET /api/bank-connections/status`.
final class BankStatus {
  const BankStatus({
    required this.configured,
    required this.acknowledged,
    required this.acknowledgementVersion,
    required this.needsYou,
    this.enabled = true,
  });

  factory BankStatus.fromJson(JsonMap json) => BankStatus(
    configured: json.boolean('configured'),
    acknowledged: json.boolean('acknowledged'),
    acknowledgementVersion: json.integer('acknowledgementVersion'),
    needsYou: json.integer('needsYou'),
    // Absent from a server older than 0.8.0, where a key alone turned the feature on.
    enabled: json.booleanOr('enabled', fallback: true),
  );

  /// The server has a usable connections key. Never the key.
  final bool configured;
  final bool acknowledged;
  final int acknowledgementVersion;
  final int needsYou;

  /// The administrator has turned bank connections on (ADR-0077).
  final bool enabled;

  /// A key and the switch on: anything that asks the bank is offered only then.
  bool get usable => configured && enabled;

  /// Whether More lists Banks (0.8.0, the web's rule too): switched on in Admin, or already in use
  /// here (an answer waiting, or the notice accepted). An older server, with no switch, reads as on.
  bool get listed => enabled || acknowledged || needsYou > 0;
}

/// A connection's one state. A value this app does not know (a newer server) is [unknown].
enum BankState {
  ok('OK'),
  partial('PARTIAL'),
  suspended('SUSPENDED'),
  keyUnavailable('KEY_UNAVAILABLE'),
  needsReconnect('NEEDS_RECONNECT'),
  providerDown('PROVIDER_DOWN'),
  rateLimited('RATE_LIMITED'),
  unknown('unknown');

  BankState(this.wire);

  final String wire;

  static BankState parse(String wire) =>
      values.firstWhere((s) => s.wire == wire, orElse: () => unknown);
}

final class BankConnection {
  const BankConnection({
    required this.id,
    required this.status,
    required this.mine,
    required this.messages,
    required this.links,
    required this.openQuestions,
    this.suspendReason,
    this.lastSyncAt,
    this.lastSuccessAt,
    this.syncNowAllowedAt,
    this.syncNowBlockedReason,
    this.investments = const [],
    this.lastFailure,
    this.loans = const [],
    this.nextCheckAt,
    this.nextScheduledAt,
    this.scheduleSent = false,
  });

  factory BankConnection.fromJson(JsonMap json) => BankConnection(
    // A server a release behind sends none (#165).
    loans: json['loans'] == null
        ? const []
        : [for (final link in json.objects('loans')) LoanLink.fromJson(link)],
    id: json.string('id'),
    status: BankState.parse(json.string('status')),
    suspendReason: json.stringOrNull('suspendReason'),
    mine: json.boolean('mine'),
    lastSyncAt: _instant(json, 'lastSyncAt'),
    lastSuccessAt: _instant(json, 'lastSuccessAt'),
    messages: json.strings('messages'),
    links: [for (final link in json.objects('links')) BankLink.fromJson(link)],
    openQuestions: json.integer('openQuestions'),
    syncNowAllowedAt: _instant(json, 'syncNowAllowedAt'),
    syncNowBlockedReason: json.stringOrNull('syncNowBlockedReason'),
    // A server a release behind sends none (#174).
    nextCheckAt: _instant(json, 'nextCheckAt'),
    // API gap 1's `nextSyncAt` when the server sends it, else the #174 field it names again.
    nextScheduledAt: json.containsKey('nextSyncAt')
        ? _instant(json, 'nextSyncAt')
        : _instant(json, 'nextCheckAt'),
    scheduleSent: json.containsKey('nextSyncAt') || json.containsKey('nextCheckAt'),
    // A server a release behind sends none (#99).
    investments: json['investments'] == null
        ? const []
        : [for (final link in json.objects('investments')) InvestmentLink.fromJson(link)],
    // A server a release behind sends none (rule 33a).
    lastFailure: switch (json.objectOrNull('lastFailure')) {
      final JsonMap failure => LastFailure.fromJson(failure),
      null => null,
    },
  );

  final String id;
  final BankState status;

  /// Why the last call to SimpleFIN failed (rule 33a); null after a success.
  final LastFailure? lastFailure;

  /// Bank loans tracked as debts (#165, rule 32b): no rows, the debt's balance each sync.
  final List<LoanLink> loans;

  /// Bank accounts tracked as investments: no rows synced, a value each sync (rule 32a).
  final List<InvestmentLink> investments;

  /// `OWNER_LOST_ROLE` or `RESTORED`, when suspended.
  final String? suspendReason;

  /// Whether the person reading connected it. Someone else's is replaced on reconnect.
  final bool mine;
  final DateTime? lastSyncAt;
  final DateTime? lastSuccessAt;

  /// The provider's own words, shown as plain text.
  final List<String> messages;
  final List<BankLink> links;
  final int openQuestions;

  /// What Sync now would be refused with, so the button is held first: `rate-limited` (with
  /// [syncNowAllowedAt]), `sync-in-progress`, `connection-suspended`,
  /// `connections-not-configured`, or null.
  final String? syncNowBlockedReason;
  final DateTime? syncNowAllowedAt;

  /// When the schedule next tries it (#174); null when it will not, or from an older server.
  final DateTime? nextCheckAt;

  /// The next scheduled check, from `nextSyncAt` (API gap 1) when sent, else [nextCheckAt]. Null
  /// when none is scheduled, or when [scheduleSent] is false.
  final DateTime? nextScheduledAt;

  /// Whether the server sent a schedule at all. Without one, the screen says it in words.
  final bool scheduleSent;
}

/// `bank_loan_links` (#165): a loan at the bank kept as a debt. [bankBalance] is what is owed.
final class LoanLink {
  const LoanLink({
    required this.id,
    required this.debtId,
    required this.debtName,
    required this.bankName,
    required this.bankAccountName,
    this.flag,
    this.bankBalance,
    this.balanceAsOf,
  });

  factory LoanLink.fromJson(JsonMap json) {
    return LoanLink(
      id: json.string('id'),
      debtId: json.string('debtId'),
      debtName: json.string('debtName'),
      bankName: json.string('bankName'),
      bankAccountName: json.string('bankAccountName'),
      flag: json.stringOrNull('flag'),
      bankBalance: moneyOrNull(json, 'bankBalance', 'currency'),
      balanceAsOf: _instant(json, 'balanceAsOf'),
    );
  }

  final String id;
  final String debtId;
  final String debtName;
  final String bankName;
  final String bankAccountName;

  /// `MISSING`, `CURRENCY_MISMATCH`, `NOT_RECORDED`, or one a newer server knows.
  final String? flag;
  final Money? bankBalance;
  final DateTime? balanceAsOf;
}

/// Why the last call to SimpleFIN failed: a reason and SimpleFIN's HTTP status, nothing it wrote.
final class LastFailure {
  const LastFailure({required this.reason, this.httpStatus});

  factory LastFailure.fromJson(JsonMap json) => LastFailure(
    reason: json.string('reason'),
    httpStatus: json['httpStatus'] is int ? json['httpStatus']! as int : null,
  );

  /// `REFUSED`, `PAYMENT_REQUIRED`, `REDIRECTED`, `PROVIDER_ERROR`, `UNREADABLE`, `UNREACHABLE`,
  /// `RATE_LIMITED`, or one a newer server knows.
  final String reason;
  final int? httpStatus;
}

/// `bank_investment_links` (#99): a brokerage tracked as an investment. Its value is the bank's
/// balance, recorded each sync as a valuation; no money moves.
final class InvestmentLink {
  const InvestmentLink({
    required this.id,
    required this.assetId,
    required this.assetName,
    required this.bankAccountName,
    required this.currency,
    required this.holdingsSkipped,
    this.bankName,
    this.flag,
    this.bankValue,
    this.valueAsOf,
  });

  factory InvestmentLink.fromJson(JsonMap json) => InvestmentLink(
    id: json.string('id'),
    assetId: json.string('assetId'),
    assetName: json.string('assetName'),
    bankName: json.stringOrNull('bankName'),
    bankAccountName: json.string('bankAccountName'),
    currency: json.string('currency'),
    flag: json.stringOrNull('flag'),
    bankValue: moneyOrNull(json, 'bankValue', 'currency'),
    valueAsOf: _instant(json, 'valueAsOf'),
    holdingsSkipped: json.integer('holdingsSkipped'),
  );

  final String id;
  final String assetId;
  final String assetName;
  final String? bankName;
  final String bankAccountName;
  final String currency;

  /// `MISSING`, `CURRENCY_MISMATCH`, `NEGATIVE_BALANCE` or `NOT_RECORDED`.
  final String? flag;
  final Money? bankValue;
  final DateTime? valueAsOf;
  final int holdingsSkipped;
}

/// `bank_account_links`, as the list shows one.
final class BankLink {
  const BankLink({
    required this.id,
    required this.accountId,
    required this.accountName,
    required this.bankAccountName,
    required this.createdAccount,
    required this.unreadableRows,
    required this.openQuestions,
    required this.syncFrom,
    this.bankName,
    this.flag,
    this.bankBalance,
    this.balanceAsOf,
    this.leftOutRows = 0,
    this.pendingRows = 0,
    this.quietSince,
  });

  factory BankLink.fromJson(JsonMap json) => BankLink(
    id: json.string('id'),
    accountId: json.string('accountId'),
    accountName: json.string('accountName'),
    bankName: json.stringOrNull('bankName'),
    bankAccountName: json.string('bankAccountName'),
    syncFrom: CalendarDate.parse(json.string('syncFrom')),
    createdAccount: json.boolean('createdAccount'),
    flag: json.stringOrNull('flag'),
    bankBalance: moneyOrNull(json, 'bankBalance', 'currency'),
    balanceAsOf: _instant(json, 'balanceAsOf'),
    unreadableRows: json.integer('unreadableRows'),
    openQuestions: json.integer('openQuestions'),
    // #184; a server a release behind sends none.
    leftOutRows: json.integerOr('leftOutRows', fallback: 0),
    pendingRows: json.integerOr('pendingRows', fallback: 0),
    quietSince: _instant(json, 'quietSince'),
  );

  final String id;
  final String accountId;
  final String accountName;
  final String? bankName;
  final String bankAccountName;
  final CalendarDate syncFrom;

  /// The account was made by linking: its history starts after the opening balance, so its
  /// sync-from date cannot move.
  final bool createdAccount;
  final String? flag;
  final Money? bankBalance;
  final DateTime? balanceAsOf;
  final int unreadableRows;
  final int openQuestions;

  /// Rows before [syncFrom] the last sync left out (rule 33e).
  final int leftOutRows;

  /// Charges pending at the bank (rule 18d).
  final int pendingRows;

  /// When the bank last sent something new, only while it has gone quiet (rule 33f).
  final DateTime? quietSince;
}

/// One account at the bank, as Link accounts offers it.
final class BankAccountChoice {
  const BankAccountChoice({
    required this.accountKey,
    required this.name,
    required this.syncedElsewhere,
    this.createdAccount = false,
    this.bankName,
    this.lastFour,
    this.currency,
    this.balance,
    this.balanceAsOf,
    this.linkId,
    this.linkedAccountId,
    this.syncFrom,
    this.suggestedAccountId,
    this.investmentLinkId,
    this.linkedAssetId,
    this.loanLinkId,
    this.linkedDebtId,
  });

  factory BankAccountChoice.fromJson(JsonMap json) => BankAccountChoice(
    accountKey: json.string('accountKey'),
    bankName: json.stringOrNull('bankName'),
    name: json.string('name'),
    lastFour: json.stringOrNull('lastFour'),
    currency: json.stringOrNull('currency'),
    balance: moneyOrNull(json, 'balance', 'currency'),
    balanceAsOf: _instant(json, 'balanceAsOf'),
    linkId: json.stringOrNull('linkId'),
    linkedAccountId: json.stringOrNull('linkedAccountId'),
    syncFrom: _date(json, 'syncFrom'),
    suggestedAccountId: json.stringOrNull('suggestedAccountId'),
    syncedElsewhere: json.integer('syncedElsewhere'),
    createdAccount: json.booleanOr('createdAccount', fallback: false),
    investmentLinkId: json.stringOrNull('investmentLinkId'),
    linkedAssetId: json.stringOrNull('linkedAssetId'),
    // A server a release behind sends neither (#165).
    loanLinkId: json.stringOrNull('loanLinkId'),
    linkedDebtId: json.stringOrNull('linkedDebtId'),
  );

  /// Tracked as an investment (#99); null from a server a release behind.
  final String? investmentLinkId;
  final String? linkedAssetId;

  /// Tracked as a loan (#165): the link and the debt it keeps.
  final String? loanLinkId;
  final String? linkedDebtId;

  final String accountKey;
  final String? bankName;
  final String name;
  final String? lastFour;

  /// Null: only "Don't sync".
  final String? currency;
  final Money? balance;
  final DateTime? balanceAsOf;
  final String? linkId;
  final String? linkedAccountId;
  final CalendarDate? syncFrom;
  final String? suggestedAccountId;
  final int syncedElsewhere;

  /// The linked account was made by linking: its sync-from date cannot move.
  final bool createdAccount;
}

/// A Nightjar Budget account that may be linked.
final class LinkableAccount {
  const LinkableAccount({
    required this.accountId,
    required this.name,
    required this.currency,
    required this.defaultSyncFrom,
    this.openedFromBank = false,
    this.openedFromBankOn,
  });

  factory LinkableAccount.fromJson(JsonMap json) => LinkableAccount(
    accountId: json.string('accountId'),
    name: json.string('name'),
    currency: json.string('currency'),
    defaultSyncFrom: CalendarDate.parse(json.string('defaultSyncFrom')),
    openedFromBank: json.booleanOr('openedFromBank', fallback: false),
    openedFromBankOn: _date(json, 'openedFromBankOn'),
  );

  final String accountId;
  final String name;
  final String currency;
  final CalendarDate defaultSyncFrom;

  /// Opened with the bank's balance: its earlier rows are in that balance, so nothing moves in.
  final bool openedFromBank;

  /// The day of that balance: Sync from can't be before it. Null from a server without it.
  final CalendarDate? openedFromBankOn;
}

/// `POST /{id}/provider-accounts`.
final class ProviderList {
  const ProviderList({
    required this.accounts,
    required this.linkableAccounts,
    required this.messages,
    this.linkableInvestments = const [],
    this.listedAt,
    this.linkableDebts = const [],
  });

  factory ProviderList.fromJson(JsonMap json) => ProviderList(
    linkableDebts: json['linkableDebts'] == null
        ? const []
        : [
            for (final d in json.objects('linkableDebts'))
              (
                debtId: d.string('debtId'),
                name: d.string('name'),
                type: d.string('type'),
                currency: d.string('currency'),
              ),
          ],
    // A server a release behind sends none (rule 15c).
    listedAt: _instant(json, 'listedAt'),
    accounts: [for (final a in json.objects('accounts')) BankAccountChoice.fromJson(a)],
    linkableAccounts: [
      for (final a in json.objects('linkableAccounts')) LinkableAccount.fromJson(a),
    ],
    messages: json.strings('messages'),
    linkableInvestments: json['linkableInvestments'] == null
        ? const []
        : [
            for (final a in json.objects('linkableInvestments'))
              (
                assetId: a.string('assetId'),
                name: a.string('name'),
                currency: a.string('currency'),
              ),
          ],
  );

  /// Investments a bank account may be tracked as (#99): not sold, not tracked by another.
  final List<({String assetId, String name, String currency})> linkableInvestments;

  final List<BankAccountChoice> accounts;
  final List<LinkableAccount> linkableAccounts;
  final List<String> messages;

  /// When SimpleFIN gave this list.
  final DateTime? listedAt;

  /// Debts a bank loan may keep (#165): open installment debts, not kept by another.
  final List<({String debtId, String name, String type, String currency})> linkableDebts;
}

/// The answer to `PUT /{id}/links`.
final class SavedLinks {
  const SavedLinks({required this.moved, required this.notMoved});

  factory SavedLinks.fromJson(JsonMap json) => SavedLinks(
    moved: json.integer('moved'),
    notMoved: [for (final row in json.objects('notMovedRows')) NotMovedRow.fromJson(row)],
  );

  final int moved;

  /// Synced rows a relink left where they were, to fix by hand.
  final List<NotMovedRow> notMoved;
}

final class NotMovedRow {
  const NotMovedRow({required this.date, required this.amount, required this.reason, this.payee});

  factory NotMovedRow.fromJson(JsonMap json) => NotMovedRow(
    date: CalendarDate.parse(json.string('date')),
    payee: json.stringOrNull('payee'),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    reason: json.string('reason'),
  );

  final CalendarDate date;
  final String? payee;
  final Money amount;

  /// `CURRENCY`, `TRANSFER`, `RECONCILED` or `ATTACHED`.
  final String reason;
}

/// What to do with one bank account: one entry of `PUT /links`.
sealed class LinkChoice {
  const LinkChoice(this.accountKey);

  final String accountKey;

  Map<String, Object?> toJson();
}

final class LinkExisting extends LinkChoice {
  const LinkExisting(
    super.accountKey, {
    required this.accountId,
    this.syncFrom,
    this.moveSyncedRows = false,
  });

  final String accountId;
  final CalendarDate? syncFrom;
  final bool moveSyncedRows;

  @override
  Map<String, Object?> toJson() => {
    'accountKey': accountKey,
    'action': 'LINK',
    'accountId': accountId,
    if (syncFrom != null) 'syncFrom': syncFrom!.iso,
    if (moveSyncedRows) 'moveSyncedRows': true,
  };
}

final class CreateAccount extends LinkChoice {
  const CreateAccount(
    super.accountKey, {
    required this.name,
    required this.type,
    required this.openingBalance,
    this.lastFour,
  });

  final String name;
  final String type;
  final String? lastFour;

  /// The typed text, sent as it is (ADR-0006).
  final String openingBalance;

  @override
  Map<String, Object?> toJson() => {
    'accountKey': accountKey,
    'action': 'CREATE',
    'name': name,
    'type': type,
    'openingBalance': openingBalance,
    if (lastFour != null) 'lastFour': lastFour,
  };
}

/// Track a brokerage as an investment (#99, rule 32a): an existing one, or a new one named.
final class TrackInvestment extends LinkChoice {
  const TrackInvestment(super.accountKey, {this.assetId, this.name});

  final String? assetId;
  final String? name;

  @override
  Map<String, Object?> toJson() => {
    'accountKey': accountKey,
    'action': 'INVEST',
    if (assetId != null) 'assetId': assetId else 'name': name,
  };
}

/// Track a bank loan as a debt (#165): an existing one, or a new one with its rate and payment.
final class TrackLoan extends LinkChoice {
  const TrackLoan(
    super.accountKey, {
    this.debtId,
    this.name,
    this.debtType,
    this.apr,
    this.minimumPayment,
  });

  final String? debtId;
  final String? name;
  final String? debtType;
  final String? apr;
  final String? minimumPayment;

  @override
  Map<String, Object?> toJson() => {
    'accountKey': accountKey,
    'action': 'LOAN',
    if (debtId != null)
      'debtId': debtId
    else ...{
      'name': name,
      'debtType': debtType,
      'apr': apr,
      'minimumPayment': minimumPayment,
    },
  };
}

final class DontSync extends LinkChoice {
  const DontSync(super.accountKey);

  @override
  Map<String, Object?> toJson() => {'accountKey': accountKey, 'action': 'SKIP'};
}

/// The recorded row a held one resembles.
final class MatchCandidate {
  const MatchCandidate({
    required this.date,
    required this.amount,
    required this.adoptsDate,
    required this.adoptsPayee,
    required this.sameOffered,
    this.payeeName,
    this.adoptsAmount = false,
    this.amountHeldBy,
    this.transactionId,
  });

  /// The recorded row the bank's might be the same as.
  final String? transactionId;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;
  final bool adoptsDate;
  final bool adoptsPayee;
  final bool sameOffered;

  /// Same one takes the bank's amount, which is not this row's (rule 22a). False from an older
  /// server, which never asks about a changed amount.
  final bool adoptsAmount;

  /// What keeps this row's amount when the bank's differs (`BILL`, `DEBT`, `GOAL`, `PAYCHECK`,
  /// `CARD`, `TRANSFER`, `RECONCILED`, `OTHER`); Same one is then not offered.
  final String? amountHeldBy;

  /// Whether the bank's amount is not this row's: "Your $40.00 → bank's $48.00".
  bool get amountChanges => adoptsAmount || amountHeldBy != null;
}

/// One "Same one?" question.
final class BankQuestion {
  const BankQuestion({
    required this.id,
    required this.accountName,
    required this.date,
    required this.amount,
    required this.matchToken,
    this.payeeName,
    this.note,
    this.match,
    this.bankRowId,
  });

  factory BankQuestion.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final match = json.objectOrNull('match');
    return BankQuestion(
      id: json.string('id'),
      accountName: json.string('accountName'),
      date: CalendarDate.parse(json.string('date')),
      amount: Money.fromWire(json.string('amount'), currency),
      payeeName: json.stringOrNull('payeeName'),
      note: json.stringOrNull('note'),
      matchToken: json.string('matchToken'),
      bankRowId: json.stringOrNull('bankRowId'),
      match: match == null
          ? null
          : MatchCandidate(
              transactionId: match.stringOrNull('transactionId'),
              date: CalendarDate.parse(match.string('date')),
              amount: Money.fromWire(match.string('amount'), currency),
              payeeName: match.stringOrNull('payeeName'),
              adoptsDate: match.boolean('adoptsDate'),
              adoptsPayee: match.boolean('adoptsPayee'),
              sameOffered: match.boolean('sameOffered'),
              adoptsAmount: match.booleanOr('adoptsAmount', fallback: false),
              amountHeldBy: match.stringOrNull('amountHeldBy'),
            ),
    );
  }

  final String id;
  final String accountName;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;
  final String? note;
  final MatchCandidate? match;
  final String matchToken;

  /// The bank's row already in the ledger (rule 28a): the same money was recorded after the bank
  /// brought it in. Null is a held row, not yet written.
  final String? bankRowId;

  /// Recorded after the bank's row: Same one and Skip both remove that row.
  bool get after => bankRowId != null;
}

Money? moneyOrNull(JsonMap json, String amountKey, String currencyKey) {
  final amount = json.stringOrNull(amountKey);
  final currency = json.stringOrNull(currencyKey);
  return amount == null || currency == null ? null : Money.fromWire(amount, currency);
}

DateTime? _instant(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  return value == null ? null : DateTime.parse(value);
}

CalendarDate? _date(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  return value == null ? null : CalendarDate.parse(value);
}

/// One leg of an action about to be saved (rule 30). [amount] is signed: negative leaves.
final class BankLeg {
  const BankLeg({
    required this.accountId,
    required this.accountName,
    required this.linked,
    required this.amount,
    required this.date,
  });

  final String accountId;
  final String accountName;
  final bool linked;
  final String amount;
  final CalendarDate date;

  Map<String, Object?> toJson() => {'accountId': accountId, 'amount': amount, 'date': date.iso};
}

/// A synced row that could be a leg. Only [token] is ever sent back; [transactionId] hides the
/// same row from another leg's list.
final class BankCandidate {
  const BankCandidate({
    required this.token,
    required this.transactionId,
    required this.date,
    required this.amount,
    this.payeeName,
    this.note,
  });

  factory BankCandidate.fromJson(JsonMap json) => BankCandidate(
    token: json.string('token'),
    transactionId: json.string('transactionId'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    payeeName: json.stringOrNull('payeeName'),
    note: json.stringOrNull('note'),
  );

  final String token;
  final String transactionId;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;
  final String? note;
}

/// A recorded row no bank line matches yet (rule 32b).
final class GapEntry {
  const GapEntry({
    required this.transactionId,
    required this.date,
    required this.amount,
    this.payeeName,
  });

  final String transactionId;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;
}

/// One group of [GapEntry]: how many, what they add up to, and the newest few.
final class GapGroup {
  const GapGroup({required this.count, required this.total, required this.entries});

  factory GapGroup.fromJson(JsonMap json, String currency) => GapGroup(
    count: json.integer('count'),
    total: Money.fromWire(json.string('total'), currency),
    entries: [
      for (final entry in json.objects('entries'))
        GapEntry(
          transactionId: entry.string('transactionId'),
          date: CalendarDate.parse(entry.string('date')),
          amount: Money.fromWire(entry.string('amount'), currency),
          payeeName: entry.stringOrNull('payeeName'),
        ),
    ],
  );

  final int count;
  final Money total;
  final List<GapEntry> entries;

  /// How many more there are than are listed.
  int get more => count > entries.length ? count - entries.length : 0;
}

/// A charge pending at the bank, as *Why they differ* lists it (#184). No row to open: it is not
/// in the ledger.
final class PendingGapEntry {
  const PendingGapEntry({required this.date, required this.amount, this.payeeName});

  final CalendarDate date;
  final Money amount;
  final String? payeeName;
}

/// `bank-gap.pendingAtBank` (#184, rule 32b): in the bank's figure, not in ours.
final class PendingGapGroup {
  const PendingGapGroup({required this.count, required this.total, required this.entries});

  factory PendingGapGroup.fromJson(JsonMap json, String currency) => PendingGapGroup(
    count: json.integer('count'),
    total: Money.fromWire(json.string('total'), currency),
    entries: [
      for (final entry in json.objects('entries'))
        PendingGapEntry(
          date: CalendarDate.parse(entry.string('date')),
          amount: Money.fromWire(entry.string('amount'), currency),
          payeeName: entry.stringOrNull('payeeName'),
        ),
    ],
  );

  final int count;
  final Money total;
  final List<PendingGapEntry> entries;

  /// How many more there are than are listed.
  int get more => count > entries.length ? count - entries.length : 0;
}

/// Why a linked account differs from the bank (rule 32b). Every figure is the server's.
final class BankGap {
  const BankGap({
    required this.asOfDate,
    required this.notAtBank,
    required this.later,
    required this.unexplained,
    this.pendingAtBank,
    this.unexplainedAfterPending,
  });

  factory BankGap.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final afterPending = json.stringOrNull('unexplainedAfterPending');
    return BankGap(
      asOfDate: CalendarDate.parse(json.string('asOfDate')),
      notAtBank: GapGroup.fromJson(json.object('notAtBank'), currency),
      later: GapGroup.fromJson(json.object('later'), currency),
      unexplained: Money.fromWire(json.string('unexplained'), currency),
      // #184; a server a release behind sends neither.
      pendingAtBank: switch (json.objectOrNull('pendingAtBank')) {
        final JsonMap group => PendingGapGroup.fromJson(group, currency),
        null => null,
      },
      unexplainedAfterPending: afterPending == null ? null : Money.fromWire(afterPending, currency),
    );
  }

  /// What is left once both groups are counted; [unexplained] when the server sent no figure.
  Money get afterPending => unexplainedAfterPending ?? unexplained;

  final CalendarDate asOfDate;

  /// On or before [asOfDate]: in Nightjar's figure, not yet in the bank's.
  final GapGroup notAtBank;

  /// After [asOfDate]: in neither figure.
  final GapGroup later;

  /// What [notAtBank] does not account for; zero when it explains it all.
  final Money unexplained;

  /// Charges pending at the bank (#184), or null from an older server.
  final PendingGapGroup? pendingAtBank;

  /// What is left once [notAtBank] and [pendingAtBank] are both counted.
  final Money? unexplainedAfterPending;
}

/// One charge pending at the bank (`GET /api/bank-pending`, rule 18d). Never counted anywhere.
final class PendingRow {
  const PendingRow({required this.id, required this.date, required this.amount, this.payeeName});

  factory PendingRow.fromJson(JsonMap json) => PendingRow(
    id: json.string('id'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    payeeName: json.stringOrNull('payeeName'),
  );

  final String id;
  final CalendarDate date;
  final Money amount;
  final String? payeeName;
}

/// `GET /api/bank-pending?accountId=`: newest first, at most 50; [count] covers all of them.
final class PendingAtBank {
  const PendingAtBank({required this.count, required this.entries});

  factory PendingAtBank.fromJson(JsonMap json) => PendingAtBank(
    count: json.integer('count'),
    entries: [for (final entry in json.objects('entries')) PendingRow.fromJson(entry)],
  );

  final int count;
  final List<PendingRow> entries;
}
