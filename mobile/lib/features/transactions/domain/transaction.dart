import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:meta/meta.dart';

/// How settled a transaction is. `RECONCILED` is displayed but never chosen: it is
/// reconciliation's to say, and the server refuses it from a person (transactions.md rule 9).
enum TransactionStatus {
  pending,
  cleared,
  reconciled,
  other;

  static TransactionStatus parse(String wire) => switch (wire) {
    'PENDING' => pending,
    'CLEARED' => cleared,
    'RECONCILED' => reconciled,
    _ => other,
  };

  String get wire => switch (this) {
    pending => 'PENDING',
    cleared => 'CLEARED',
    reconciled => 'RECONCILED',
    other => 'OTHER',
  };

  /// The web's message key for the status.
  String get messageKey =>
      this == other ? 'transactions.status.unknown' : 'transactions.status.$wire';

  static const List<TransactionStatus> settable = [cleared, pending];
}

/// One transaction, as `TransactionResponse` sends it.
///
/// **The amount is signed** (negative is money leaving) and **in the account's currency**; there
/// is no income/expense flag because the sign already says it (transactions.md rules 1–2).
/// A `null` category is "Needs a category" — a real state, not missing data.
final class Transaction {
  const Transaction({
    required this.id,
    required this.accountId,
    required this.accountName,
    required this.date,
    required this.amount,
    required this.wireAmount,
    required this.status,
    required this.transfer,
    required this.version,
    this.payeeName,
    this.categoryId,
    this.categoryName,
    this.categoryParentName,
    this.note,
    this.transferGroupId,
    this.envelope,
    this.bill,
    this.income,
    this.goalName,
    this.balanceCorrection = false,
    this.synced = false,
    this.investment,
  });

  factory Transaction.fromJson(JsonMap json) {
    final wire = json.string('amount');
    return Transaction(
      id: json.string('id'),
      accountId: json.string('accountId'),
      accountName: json.string('accountName'),
      date: CalendarDate.parse(json.string('date')),
      amount: Money.fromWire(wire, json.string('currency')),
      wireAmount: wire,
      payeeName: json.stringOrNull('payeeName'),
      categoryId: json.stringOrNull('categoryId'),
      categoryName: json.stringOrNull('categoryName'),
      categoryParentName: json.stringOrNull('categoryParentName'),
      note: json.stringOrNull('note'),
      status: TransactionStatus.parse(json.string('status')),
      transfer: json.boolean('transfer'),
      transferGroupId: json.stringOrNull('transferGroupId'),
      // Absent from a server older than money-flow step 1: read as fulfilling nothing.
      envelope: switch (json.objectOrNull('envelope')) {
        final JsonMap chip => EnvelopeChip.fromJson(chip),
        null => null,
      },
      bill: switch (json.objectOrNull('bill')) {
        final JsonMap chip => BillChip.fromJson(chip),
        null => null,
      },
      // Absent from a server older than #112: read as counting as no paycheck.
      income: switch (json.objectOrNull('income')) {
        final JsonMap chip => IncomeChip.fromJson(chip),
        null => null,
      },
      // Absent from a server older than money-flow step 3.
      goalName: json.objectOrNull('goal')?.string('name'),
      version: json.integer('version'),
      // Absent from a server older than #133: an ordinary row.
      balanceCorrection: json.booleanOr('balanceCorrection', fallback: false),
      // Sent only when true: a row the bank sync wrote, or one "Same one" adopted.
      synced: json.booleanOr('synced', fallback: false),
      // Absent from a server older than #161: not money moved to an investment.
      investment: switch (json.objectOrNull('investment')) {
        final JsonMap chip => InvestmentChip.fromJson(chip),
        null => null,
      },
    );
  }

  final String id;
  final String accountId;
  final String accountName;
  final CalendarDate date;
  final Money amount;

  /// The amount exactly as sent, for comparing an edit against without a `double`.
  final String wireAmount;
  final String? payeeName;
  final String? categoryId;
  final String? categoryName;
  final String? categoryParentName;
  final String? note;
  final TransactionStatus status;

  /// One half of a transfer: neither income nor spending (ADR-0033).
  final bool transfer;
  final String? transferGroupId;

  /// The envelope entry this fills, for the row's chip.
  final EnvelopeChip? envelope;

  /// The bill occurrence this pays, for the row's chip.
  final BillChip? bill;

  /// The paycheck this deposit counts as received, for the row's chip.
  final IncomeChip? income;

  /// The goal a contribution linked to this row counts toward, for the row's chip.
  final String? goalName;
  final int version;

  /// A balance correction (#133): the difference between the books and the bank, with no payee
  /// and no category, and never "Needs a category". Only its note can change, and it can be
  /// deleted; the server refuses the rest (`409 balance-correction-fixed`).
  final bool balanceCorrection;

  /// The row carries the bank's identity (bank-connections.md rule 19).
  final bool synced;

  /// Money moved to or from an investment (#161): neither spending nor income, no category needed.
  final InvestmentChip? investment;

  /// Whether "Moved to an investment" / "Came from an investment" is offered: an ordinary row
  /// nothing in the plan has taken. The server refuses the rest.
  bool get canMoveToInvestment =>
      !balanceCorrection &&
      !transfer &&
      investment == null &&
      envelope == null &&
      bill == null &&
      income == null &&
      goalName == null;

  bool get outgoing => amount.isNegative;

  /// Whether "Put in envelope" is offered: spending that fulfils nothing yet, in the envelopes'
  /// currency ([envelopeCurrency], the household's). The server refuses the rest; this only keeps
  /// the action off rows where it could not work.
  bool canPutInEnvelope(String envelopeCurrency) =>
      !balanceCorrection &&
      !transfer &&
      investment == null &&
      outgoing &&
      envelope == null &&
      bill == null &&
      amount.currency == envelopeCurrency;

  /// Whether "Link to a bill / paycheck" is offered: an ordinary row nothing else has taken, in the
  /// household's currency ([baseCurrency]). A row a bill or paycheck already counts is offered too,
  /// as its link, so it can be undone. The server refuses the rest; this only keeps the control off
  /// rows where it could not work.
  bool canLinkToPlan(String baseCurrency) =>
      !balanceCorrection &&
      !transfer &&
      investment == null &&
      envelope == null &&
      goalName == null &&
      (baseCurrency.isEmpty || amount.currency == baseCurrency);

  /// Counted by a bill or a paycheck already: the question is "unlink?", not "which?".
  bool get linkedToPlan => bill != null || income != null;

  bool get needsCategory =>
      categoryId == null && !transfer && !balanceCorrection && investment == null;

  /// The transfer this row is half of, or null when there is none **to act on**. A group id on a
  /// row not marked as a transfer is a server this client does not take the word of, and a missing
  /// one is never guessed — a guess would edit somebody else's pair (transfers.md, UI).
  String? get actionableTransferId => transfer ? transferGroupId : null;
}

/// The envelope entry a transaction fills.
/// Money moved to or from an investment that a row is (#161).
@immutable
final class InvestmentChip {
  const InvestmentChip({
    required this.assetId,
    required this.name,
    required this.moveId,
    required this.contribution,
    required this.recordedTransaction,
  });

  factory InvestmentChip.fromJson(JsonMap json) => InvestmentChip(
    assetId: json.string('assetId'),
    name: json.string('name'),
    moveId: json.string('moveId'),
    contribution: json.string('kind') == 'CONTRIBUTION',
    recordedTransaction: json.booleanOr('recordedTransaction', fallback: false),
  );

  final String assetId;
  final String name;
  final String moveId;

  /// Money went into the investment; else it came out.
  final bool contribution;

  /// Add money or Take money out wrote this row: undo it from the investment.
  final bool recordedTransaction;
}

final class EnvelopeChip {
  const EnvelopeChip({
    required this.envelopeId,
    required this.entryId,
    required this.name,
    required this.period,
  });

  factory EnvelopeChip.fromJson(JsonMap json) => EnvelopeChip(
    envelopeId: json.string('envelopeId'),
    entryId: json.string('entryId'),
    name: json.string('name'),
    period: json.string('period'),
  );

  final String envelopeId;
  final String entryId;
  final String name;

  /// `YYYY-MM`.
  final String period;
}

/// The bill occurrence a transaction pays.
final class BillChip {
  const BillChip({required this.billId, required this.name, required this.dueDate});

  factory BillChip.fromJson(JsonMap json) => BillChip(
    billId: json.string('billId'),
    name: json.string('name'),
    dueDate: CalendarDate.parse(json.string('dueDate')),
  );

  final String billId;
  final String name;
  final CalendarDate dueDate;
}

/// The paycheck a deposit is counted as received for.
final class IncomeChip {
  const IncomeChip({required this.incomeSourceId, required this.name, required this.payDate});

  factory IncomeChip.fromJson(JsonMap json) => IncomeChip(
    incomeSourceId: json.string('incomeSourceId'),
    name: json.string('name'),
    payDate: CalendarDate.parse(json.string('payDate')),
  );

  final String incomeSourceId;
  final String name;
  final CalendarDate payDate;
}

/// A page of the ledger. `pageTotal` is the server's, and null when the page mixes currencies —
/// never a converted figure (ADR-0022).
final class Ledger {
  const Ledger({
    required this.content,
    required this.page,
    required this.totalElements,
    required this.totalPages,
    this.pageTotal,
  });

  factory Ledger.fromJson(JsonMap json) {
    final total = json.stringOrNull('pageTotal');
    final currency = json.stringOrNull('pageTotalCurrency');
    return Ledger(
      content: [for (final row in json.objects('content')) Transaction.fromJson(row)],
      pageTotal: total == null || currency == null ? null : Money.fromWire(total, currency),
      page: json.integer('page'),
      totalElements: json.integer('totalElements'),
      totalPages: json.integer('totalPages'),
    );
  }

  final List<Transaction> content;
  final Money? pageTotal;
  final int page;
  final int totalElements;
  final int totalPages;
}

/// The ledger's filters, as the web's `LedgerQuery`. Every field optional; none set is
/// "everything, newest first".
@immutable
final class LedgerQuery {
  const LedgerQuery({
    this.accountId,
    this.categoryId,
    this.uncategorised = false,
    this.from,
    this.to,
    this.search,
    this.page = 0,
  });

  /// The web's page size: large enough to feel like a list.
  static const int pageSize = 50;

  final String? accountId;
  final String? categoryId;

  /// "Needs a category" only. Separate from [categoryId], since an absent category already means
  /// "any category" (transactions.md, API).
  final bool uncategorised;
  final CalendarDate? from;
  final CalendarDate? to;
  final String? search;
  final int page;

  bool get filtered =>
      accountId != null ||
      categoryId != null ||
      uncategorised ||
      from != null ||
      to != null ||
      (search?.trim().isNotEmpty ?? false);

  /// Only the first page of a query with no free-text search is cached: a search's every variant
  /// would be another entry (mobile-app.md, The cache).
  bool get cacheable => page == 0 && (search?.trim().isEmpty ?? true);

  /// Query parameters, set **only when set** — an empty string would be a filter that matches
  /// nothing rather than no filter.
  Map<String, String> toQuery() => {
    'page': '$page',
    'size': '$pageSize',
    'accountId': ?accountId,
    'categoryId': ?categoryId,
    if (uncategorised) 'uncategorised': 'true',
    if (from != null) 'from': from!.iso,
    if (to != null) 'to': to!.iso,
    if (search != null && search!.trim().isNotEmpty) 'search': search!.trim(),
  };

  LedgerQuery copyWith({
    String? Function()? accountId,
    String? Function()? categoryId,
    bool? uncategorised,
    CalendarDate? Function()? from,
    CalendarDate? Function()? to,
    String? Function()? search,
    int? page,
  }) => LedgerQuery(
    accountId: accountId == null ? this.accountId : accountId(),
    categoryId: categoryId == null ? this.categoryId : categoryId(),
    uncategorised: uncategorised ?? this.uncategorised,
    from: from == null ? this.from : from(),
    to: to == null ? this.to : to(),
    search: search == null ? this.search : search(),
    // Any change to the filters goes back to page 0: page 3 of a different query is no page.
    page: page ?? 0,
  );

  @override
  bool operator ==(Object other) =>
      other is LedgerQuery &&
      other.accountId == accountId &&
      other.categoryId == categoryId &&
      other.uncategorised == uncategorised &&
      other.from == from &&
      other.to == to &&
      other.search == search &&
      other.page == page;

  @override
  int get hashCode => Object.hash(accountId, categoryId, uncategorised, from, to, search, page);
}

/// One transfer, as `TransferResponse` sends it: the **pair**, addressed by its group id.
/// `sent` and `received` are unsigned and differ across currencies (ADR-0033).
final class Transfer {
  const Transfer({
    required this.id,
    required this.fromAccountId,
    required this.fromAccountName,
    required this.toAccountId,
    required this.toAccountName,
    required this.fromDate,
    required this.toDate,
    required this.sent,
    required this.sentWire,
    required this.received,
    required this.receivedWire,
    required this.crossCurrency,
    required this.version,
    this.impliedRate,
    this.fromNote,
    this.toNote,
  });

  factory Transfer.fromJson(JsonMap json) {
    final sent = json.string('sent');
    final received = json.string('received');
    return Transfer(
      id: json.string('id'),
      fromAccountId: json.string('fromAccountId'),
      fromAccountName: json.string('fromAccountName'),
      toAccountId: json.string('toAccountId'),
      toAccountName: json.string('toAccountName'),
      fromDate: CalendarDate.parse(json.string('fromDate')),
      toDate: CalendarDate.parse(json.string('toDate')),
      sent: Money.fromWire(sent, json.string('sentCurrency')),
      sentWire: sent,
      received: Money.fromWire(received, json.string('receivedCurrency')),
      receivedWire: received,
      crossCurrency: json.boolean('crossCurrency'),
      impliedRate: json.stringOrNull('impliedRate'),
      fromNote: json.stringOrNull('fromNote'),
      toNote: json.stringOrNull('toNote'),
      version: json.integer('version'),
    );
  }

  final String id;
  final String fromAccountId;
  final String fromAccountName;
  final String toAccountId;
  final String toAccountName;
  final CalendarDate fromDate;
  final CalendarDate toDate;
  final Money sent;
  final String sentWire;
  final Money received;
  final String receivedWire;
  final bool crossCurrency;

  /// `received / sent`, derived for display and read by nothing (ADR-0022). Not the bank's rate.
  final String? impliedRate;
  final String? fromNote;
  final String? toNote;

  /// The pair's version: the sum of the legs'. What a `PATCH` must send back.
  final int version;
}
