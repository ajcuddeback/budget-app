import 'package:decimal/decimal.dart';
import 'package:meta/meta.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';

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
    this.payeeId,
    this.categoryId,
    this.categoryName,
    this.categoryParentName,
    this.note,
    this.transferGroupId,
    this.envelope,
    this.bill,
    this.income,
    this.goalName,
    this.savedForName,
    this.balanceCorrection = false,
    this.synced = false,
    this.newFromBank = false,
    this.createdAt,
    this.splits = const [],
    this.tags = const [],
    this.investment,
    this.debtPayment,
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
      payeeId: json.stringOrNull('payeeId'),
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
      // #212: a set-aside into a bill's fund names the bill; absent from an older server.
      savedForName: json.objectOrNull('savedFor')?.string('name'),
      version: json.integer('version'),
      // Absent from a server older than #133: an ordinary row.
      balanceCorrection: json.booleanOr('balanceCorrection', fallback: false),
      // Sent only when true: a row the bank sync wrote, or one "Same one" adopted.
      synced: json.booleanOr('synced', fallback: false),
      // Sent only when true (#184, rule 33d): a row a sync wrote since this member last looked.
      // The server's call, never worked out here: a row "Same one" adopted is synced, but typed.
      newFromBank: json.booleanOr('newFromBank', fallback: false),
      createdAt: json.stringOrNull('createdAt'),
      // Absent from a server older than #96: not split, and no tags.
      splits: [for (final line in json.objectsOrEmpty('splits')) SplitLine.fromJson(line)],
      tags: [for (final tag in json.objectsOrEmpty('tags')) TagChip.fromJson(tag)],
      // Absent from a server older than #161: not money moved to an investment.
      investment: switch (json.objectOrNull('investment')) {
        final JsonMap chip => InvestmentChip.fromJson(chip),
        null => null,
      },
      // Absent from a server older than #170: no debt payment names it.
      debtPayment: switch (json.objectOrNull('debtPayment')) {
        final JsonMap chip => DebtChip.fromJson(chip),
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

  /// The payee table's id: what the payee history is asked by. Null for no payee.
  final String? payeeId;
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

  /// The bill a set-aside into its savings is for (#212): "Saved for Car insurance". Never a goal.
  final String? savedForName;
  final int version;

  /// A balance correction (#133): the difference between the books and the bank, with no payee
  /// and no category, and never "Needs a category". Only its note can change, and it can be
  /// deleted; the server refuses the rest (`409 balance-correction-fixed`).
  final bool balanceCorrection;

  /// The row carries the bank's identity (bank-connections.md rule 19).
  final bool synced;

  /// New to this member from the bank (#184, rule 33d): marked *New* in the ledger.
  final bool newFromBank;

  /// When the row was recorded, exactly as the server sent it (an ISO instant), for moving the New
  /// mark forward; null from a server that sent none.
  final String? createdAt;

  /// The lines of a split, in the order they were entered; empty when the row is not split
  /// (transactions.md rules 12–19). A split row's own [categoryId] is null: the lines say where the
  /// money went.
  final List<SplitLine> splits;

  /// The row's labels, by name (rules 20–23).
  final List<TagChip> tags;

  /// Money moved to or from an investment (#161): neither spending nor income, no category needed.
  final InvestmentChip? investment;

  /// The debt payment this row is the money of (#170), for the row's chip.
  final DebtChip? debtPayment;

  /// Whether "Match to a bill or debt" may make this row a debt's payment (#170): money out that
  /// nothing in the plan owns and that is not split. The server checks it all again.
  bool get canBeDebtPayment =>
      !balanceCorrection &&
      !transfer &&
      outgoing &&
      investment == null &&
      envelope == null &&
      bill == null &&
      income == null &&
      goalName == null &&
      debtPayment == null &&
      !isSplit;

  /// Whether "Moved to an investment" / "Came from an investment" is offered: an ordinary row
  /// nothing in the plan has taken. The server refuses the rest.
  bool get canMoveToInvestment =>
      !balanceCorrection &&
      !transfer &&
      investment == null &&
      envelope == null &&
      bill == null &&
      income == null &&
      goalName == null &&
      // A split row (#96) is several categories' spending: the server refuses filing it whole.
      !isSplit;

  bool get outgoing => amount.isNegative;

  /// Filed under several categories by its lines.
  bool get isSplit => splits.isNotEmpty;

  /// Whether "Split" is offered on the form for this row: money in or out that nothing owns whole.
  /// A transfer leg, a balance correction and a row in an envelope cannot be split (rule 15); cash
  /// back is not on the row, so the server's `409 transaction-split` says that one.
  bool get canSplit =>
      !transfer &&
      !balanceCorrection &&
      envelope == null &&
      // Money moved to or from an investment (#161) has no category to share out.
      investment == null;

  /// Whether "Put in envelope" is offered: spending that fulfils nothing yet, in the envelopes'
  /// currency ([envelopeCurrency], the household's). The server refuses the rest; this only keeps
  /// the action off rows where it could not work.
  bool canPutInEnvelope(String envelopeCurrency) =>
      !balanceCorrection &&
      !isSplit &&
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

  /// "Needs a category": an unsplit row with none, or a split with a line that has none. A split
  /// row is fixed by editing its lines, never by Categorise (rule 18, UI).
  bool get needsCategory =>
      !transfer &&
      !balanceCorrection &&
      // Money moved to or from an investment (#161) needs no category.
      investment == null &&
      (isSplit ? splits.any((line) => line.categoryId == null) : categoryId == null);

  /// The transfer this row is half of, or null when there is none **to act on**. A group id on a
  /// row not marked as a transfer is a server this client does not take the word of, and a missing
  /// one is never guessed — a guess would edit somebody else's pair (transfers.md, UI).
  String? get actionableTransferId => transfer ? transferGroupId : null;
}

/// One line of a split: a signed amount, with the transaction's sign, and its category (or none).
final class SplitLine {
  const SplitLine({
    required this.id,
    required this.amount,
    required this.wireAmount,
    this.categoryId,
    this.categoryName,
    this.categoryParentName,
  });

  factory SplitLine.fromJson(JsonMap json) {
    final wire = json.string('amount');
    return SplitLine(
      id: json.string('id'),
      amount: parseWireAmount(wire),
      wireAmount: wire,
      categoryId: json.stringOrNull('categoryId'),
      categoryName: json.stringOrNull('categoryName'),
      categoryParentName: json.stringOrNull('categoryParentName'),
    );
  }

  final String id;

  /// Signed, as the transaction's, and in its currency.
  final Decimal amount;

  /// Exactly as sent, for re-opening the line in the form.
  final String wireAmount;
  final String? categoryId;
  final String? categoryName;
  final String? categoryParentName;
}

/// A label on a transaction.
final class TagChip {
  const TagChip({required this.id, required this.name});

  factory TagChip.fromJson(JsonMap json) =>
      TagChip(id: json.string('id'), name: json.string('name'));

  final String id;
  final String name;
}

/// The debt payment a row is the money of (#170): "Match to a bill or debt" linked it, or the
/// payment recorded it ([recordedTransaction]; deleting the payment then deletes the row).
@immutable
final class DebtChip {
  const DebtChip({
    required this.debtId,
    required this.name,
    required this.paymentId,
    required this.recordedTransaction,
  });

  factory DebtChip.fromJson(JsonMap json) => DebtChip(
    debtId: json.string('debtId'),
    name: json.string('name'),
    paymentId: json.string('paymentId'),
    recordedTransaction: json.booleanOr('recordedTransaction', fallback: false),
  );

  final String debtId;
  final String name;
  final String paymentId;
  final bool recordedTransaction;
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
    this.tagTotal,
    this.dayTotals,
  });

  factory Ledger.fromJson(JsonMap json) {
    final total = json.stringOrNull('pageTotal');
    final currency = json.stringOrNull('pageTotalCurrency');
    final tagTotal = json.stringOrNull('tagTotal');
    final tagCurrency = json.stringOrNull('tagTotalCurrency');
    return Ledger(
      content: [for (final row in json.objects('content')) Transaction.fromJson(row)],
      pageTotal: total == null || currency == null ? null : Money.fromWire(total, currency),
      tagTotal: tagTotal == null || tagCurrency == null
          ? null
          : Money.fromWire(tagTotal, tagCurrency),
      page: json.integer('page'),
      totalElements: json.integer('totalElements'),
      totalPages: json.integer('totalPages'),
      // Absent on a server older than 0.9.0: null, and the day headers carry no total.
      dayTotals: json['dayTotals'] == null
          ? null
          : {
              for (final day in json.objects('dayTotals'))
                CalendarDate.parse(day.string('date')): DayTotal.fromJson(day),
            },
    );
  }

  final List<Transaction> content;
  final Money? pageTotal;

  /// Each day on the page, by date: the server's total of **every** row the filters match that
  /// day, on this page or another (transactions.md, 0.9.0). Null on a server that sends none,
  /// which is also how the client knows the `source` filter is not understood there.
  final Map<CalendarDate, DayTotal>? dayTotals;

  /// With a `tagId` filter: every matching row summed across **all** pages, by the server. Null
  /// when they mix currencies (or there was no tag filter) — never a converted figure.
  final Money? tagTotal;
  final int page;
  final int totalElements;
  final int totalPages;
}

/// One `dayTotals` entry. [total] is null when the day's rows are in more than one currency —
/// never a converted figure (ADR-0022), and never summed on this side from the rows.
final class DayTotal {
  const DayTotal(this.total);

  factory DayTotal.fromJson(JsonMap json) {
    final total = json.stringOrNull('total');
    final currency = json.stringOrNull('currency');
    return DayTotal(total == null || currency == null ? null : Money.fromWire(total, currency));
  }

  final Money? total;
}

/// `source=` on the ledger: the rows a bank sync wrote or adopted, or every other row.
enum LedgerSource {
  bank('BANK'),
  hand('HAND');

  LedgerSource(this.wire);

  final String wire;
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
    this.tagId,
    this.source,
    this.payeeId,
    this.size = pageSize,
    this.newFromBank = false,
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

  /// Only rows carrying this tag; the page then adds the tag's total (rule 22).
  final String? tagId;

  /// *From your bank* or *Typed by hand*; null is both.
  final LedgerSource? source;

  /// Only this payee's rows: the detail sheet's history read, never a chip of the ledger.
  final String? payeeId;

  /// [pageSize] for the ledger; the payee history asks for fewer.
  final int size;

  /// Only the rows New to this member from the bank (#184, rule 33d).
  final bool newFromBank;
  final int page;

  bool get filtered =>
      accountId != null ||
      categoryId != null ||
      uncategorised ||
      from != null ||
      to != null ||
      tagId != null ||
      source != null ||
      payeeId != null ||
      newFromBank ||
      (search?.trim().isNotEmpty ?? false);

  /// Only the first page of a query with no free-text search is cached: a search's every variant
  /// would be another entry (mobile-app.md, The cache).
  bool get cacheable => page == 0 && (search?.trim().isEmpty ?? true);

  /// Query parameters, set **only when set** — an empty string would be a filter that matches
  /// nothing rather than no filter.
  Map<String, String> toQuery() => {
    // The payee history is the server's first page, asked as the web asks it: `page` omitted.
    if (payeeId == null) 'page': '$page',
    'size': '$size',
    'accountId': ?accountId,
    'categoryId': ?categoryId,
    if (uncategorised) 'uncategorised': 'true',
    if (from != null) 'from': from!.iso,
    if (to != null) 'to': to!.iso,
    if (search != null && search!.trim().isNotEmpty) 'search': search!.trim(),
    'tagId': ?tagId,
    if (source != null) 'source': source!.wire,
    'payeeId': ?payeeId,
    if (newFromBank) 'newFromBank': 'true',
  };

  LedgerQuery copyWith({
    String? Function()? accountId,
    String? Function()? categoryId,
    bool? uncategorised,
    CalendarDate? Function()? from,
    CalendarDate? Function()? to,
    String? Function()? search,
    String? Function()? tagId,
    LedgerSource? Function()? source,
    bool? newFromBank,
    int? page,
  }) => LedgerQuery(
    accountId: accountId == null ? this.accountId : accountId(),
    categoryId: categoryId == null ? this.categoryId : categoryId(),
    uncategorised: uncategorised ?? this.uncategorised,
    from: from == null ? this.from : from(),
    to: to == null ? this.to : to(),
    search: search == null ? this.search : search(),
    tagId: tagId == null ? this.tagId : tagId(),
    source: source == null ? this.source : source(),
    payeeId: payeeId,
    size: size,
    newFromBank: newFromBank ?? this.newFromBank,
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
      other.tagId == tagId &&
      other.source == source &&
      other.payeeId == payeeId &&
      other.size == size &&
      other.newFromBank == newFromBank &&
      other.page == page;

  @override
  int get hashCode => Object.hash(
    accountId,
    categoryId,
    uncategorised,
    from,
    to,
    search,
    tagId,
    source,
    payeeId,
    size,
    newFromBank,
    page,
  );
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
