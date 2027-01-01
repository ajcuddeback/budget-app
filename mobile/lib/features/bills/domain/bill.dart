import 'package:decimal/decimal.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/server/release_gate.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart' show BreakdownPlannedExtra;
import 'package:nightjar/features/transactions/domain/plan_link.dart' show ExistingPayment;
import 'package:nightjar/shared/figures.dart';

/// How often something recurs: a small closed set, not a recurrence rule (ADR-0032). Bills and
/// income schedule the same way.
enum ScheduleKind {
  monthly,
  yearly,
  weekly,
  fortnightly,
  irregular,

  /// One date, counted once, in its own month (#104). Needs a server that has it: see
  /// `serverHasOneTime`.
  oneTime,

  /// Every 2–11 months from a first due date (#210). Needs a server that has it: see
  /// `serverHasEveryFewMonths`.
  everyNMonths,
  unknown;

  static ScheduleKind parse(String wire) => switch (wire) {
    'MONTHLY' => monthly,
    'YEARLY' => yearly,
    'WEEKLY' => weekly,
    'FORTNIGHTLY' => fortnightly,
    'IRREGULAR' => irregular,
    'ONE_TIME' => oneTime,
    'EVERY_N_MONTHS' => everyNMonths,
    _ => unknown,
  };

  String get wire => switch (this) {
    oneTime => 'ONE_TIME',
    everyNMonths => 'EVERY_N_MONTHS',
    _ => name.toUpperCase(),
  };

  /// The kinds a person may choose, in the web's order.
  static const List<ScheduleKind> choosable = [monthly, yearly, weekly, fortnightly, irregular];

  /// [choosable], with **Every few months** after Every year and **One time** last, each when the
  /// server is known to have it, and a kind this phone cannot read last of all when it is the
  /// item's own (it shows as "On a schedule" and is sent back unchanged: no schedule in the edit). A server a release behind refuses the kind, so it is not offered
  /// there ([serverHasOneTime], [serverHasEveryFewMonths]). [current] stays in the list so an item
  /// already on that kind can still be opened and edited.
  static List<ScheduleKind> offered({
    required bool oneTime,
    bool everyFewMonths = false,
    ScheduleKind? current,
  }) => [
    monthly,
    yearly,
    if (everyFewMonths || current == ScheduleKind.everyNMonths) ScheduleKind.everyNMonths,
    weekly,
    fortnightly,
    irregular,
    if (oneTime || current == ScheduleKind.oneTime) ScheduleKind.oneTime,
    // A kind a newer server invented, kept as it is so an edit can be saved without changing it.
    if (current == ScheduleKind.unknown) ScheduleKind.unknown,
  ];

  /// The web's name for the kind (`bills.kind.*`). A kind a newer server invents gets a neutral word.
  String get messageKey => 'bills.kind.${this == unknown ? 'unknown' : wire}';

  /// The parameters this kind uses — **and no others**: the server refuses a parameter a kind has no
  /// use for, so the form shows these and the request carries only these.
  Set<ScheduleParameter> get parameters => switch (this) {
    monthly => const {ScheduleParameter.dayOfMonth},
    yearly => const {ScheduleParameter.month, ScheduleParameter.dayOfMonth},
    weekly => const {ScheduleParameter.dayOfWeek},
    fortnightly => const {ScheduleParameter.dayOfWeek, ScheduleParameter.anchorDate},
    oneTime => const {ScheduleParameter.anchorDate},
    everyNMonths => const {ScheduleParameter.everyMonths, ScheduleParameter.anchorDate},
    irregular || unknown => const {},
  };

  /// Whether the schedule's own date is where it starts, so the sheets ask no "Starts on": a
  /// fortnightly bill's first payment, and the first due date of one every few months.
  bool get firstDateIsStart => this == fortnightly || this == everyNMonths;
}

/// The month counts Every few months offers: one is Every month and twelve Every year.
const int everyMonthsMin = 2;
const int everyMonthsMax = 11;

/// What the month count starts at when Every few months is chosen: a quarter.
const int everyMonthsDefault = 3;

/// The next due date every [everyMonths] months from [anchor], on or after [today]: the anchor's
/// day in every N-th month, clamped to the month's end as the server does, so a 31 January bill
/// every three months falls on 30 April and then 31 July. The anchor itself before it comes.
CalendarDate nextEveryFewMonths(CalendarDate anchor, int everyMonths, CalendarDate today) {
  final start = anchor.year * 12 + anchor.month - 1;
  final now = today.year * 12 + today.month - 1;
  CalendarDate at(int step) {
    final index = start + step * everyMonths;
    final year = index ~/ 12;
    final month = index % 12 + 1;
    final last = DateTime.utc(year, month + 1, 0).day;
    return CalendarDate(year, month, anchor.day > last ? last : anchor.day);
  }

  final diff = now - start;
  final step = diff <= 0 ? 0 : (diff + everyMonths - 1) ~/ everyMonths;
  final date = at(step);
  return date.compareTo(today) >= 0 ? date : at(step + 1);
}

/// The last release whose server refuses `ONE_TIME` (#104). Any release after it has it.
const String lastReleaseWithoutOneTime = '0.6.0';

/// Whether the server this phone talks to has one-time income and bills, read from the newest
/// release in its release notes (`GET /api/release-notes`, readable by every member). There is no
/// capability flag on `/api/meta`, and the version is only an administrator's to read, so this is
/// the signal every member can see. Unknown (not yet read, or never reachable) is **not** offered:
/// a server that would refuse is worse than a choice that appears a moment later.
///
/// A server running an unreleased build of `main` reads as its last release until the next one is
/// cut, so One time appears there on release.
bool serverHasOneTime(Iterable<String> releaseVersions) =>
    serverHasReleaseAfter(releaseVersions, lastReleaseWithoutOneTime);

/// The last release whose server refuses `EVERY_N_MONTHS` (#210). Any release after it has it.
const String lastReleaseWithoutEveryFewMonths = '0.11.0';

/// Whether the server has Every few months, read the way [serverHasOneTime] reads One time.
bool serverHasEveryFewMonths(Iterable<String> releaseVersions) =>
    serverHasReleaseAfter(releaseVersions, lastReleaseWithoutEveryFewMonths);

enum ScheduleParameter { dayOfMonth, month, dayOfWeek, anchorDate, everyMonths }

/// ISO order, Monday first.
enum DayOfWeek {
  monday,
  tuesday,
  wednesday,
  thursday,
  friday,
  saturday,
  sunday;

  static DayOfWeek? parse(String? wire) {
    for (final day in values) {
      if (day.wire == wire) return day;
    }
    return null;
  }

  String get wire => name.toUpperCase();

  /// 1 for Monday … 7 for Sunday.
  int get iso => index + 1;
}

/// A schedule as the server reports one: the kind, and only the parameters that kind uses.
final class Schedule {
  const Schedule({
    required this.kind,
    this.dayOfMonth,
    this.month,
    this.dayOfWeek,
    this.anchorDate,
    this.everyMonths,
  });

  factory Schedule.fromJson(JsonMap json) {
    final anchor = json.stringOrNull('anchorDate');
    return Schedule(
      kind: ScheduleKind.parse(json.string('kind')),
      dayOfMonth: json.integerOrNull('dayOfMonth'),
      month: json.integerOrNull('month'),
      dayOfWeek: DayOfWeek.parse(json.stringOrNull('dayOfWeek')),
      anchorDate: anchor == null ? null : CalendarDate.parse(anchor),
      everyMonths: json.integerOrNull('everyMonths'),
    );
  }

  final ScheduleKind kind;
  final int? dayOfMonth;
  final int? month;
  final DayOfWeek? dayOfWeek;
  final CalendarDate? anchorDate;

  /// 2–11 for Every few months (#210); null for every other kind, and from an older server.
  final int? everyMonths;
}

/// What a household has recorded about one occurrence. **There is no `OVERDUE`**: overdue is `DUE`
/// with a date in the past, derived per request (ADR-0025).
enum OccurrenceStatus {
  due,
  paid,
  skipped,
  other;

  static OccurrenceStatus parse(String wire) => switch (wire) {
    'DUE' => due,
    'PAID' => paid,
    'SKIPPED' => skipped,
    _ => other,
  };

  String get wire => switch (this) {
    due => 'DUE',
    paid => 'PAID',
    skipped => 'SKIPPED',
    other => 'OTHER',
  };

  String get messageKey => 'bills.status.${this == other ? 'unknown' : wire}';
}

/// The card payment that paid an occurrence: its transfer and its date.
final class PaidByCardPayment {
  const PaidByCardPayment({required this.transferGroupId, required this.date});

  factory PaidByCardPayment.fromJson(JsonMap json) => PaidByCardPayment(
    transferGroupId: json.string('transferGroupId'),
    date: CalendarDate.parse(json.string('date')),
  );

  final String transferGroupId;
  final CalendarDate date;
}

/// The bank's transfer from savings a move back would link rather than record (#212, N8): its
/// arriving leg, as the server found it. A hint: the write checks again.
final class BankTransferToLink {
  const BankTransferToLink({required this.transactionId, required this.date, required this.amount});

  factory BankTransferToLink.fromJson(JsonMap json) => BankTransferToLink(
    transactionId: json.string('transactionId'),
    date: CalendarDate.parse(json.string('date')),
    amount: json.amount('amount'),
  );

  final String transactionId;
  final CalendarDate date;

  /// What it moved, as the fund would cover it: the server's string.
  final String amount;
}

/// One occurrence of a bill, on one date. Addressed by its **due date**: for most of its life it
/// has no row at all (ADR-0032). Every amount is the server's string.
final class BillOccurrence {
  const BillOccurrence({
    required this.billId,
    required this.dueDate,
    required this.expectedAmount,
    required this.status,
    required this.statusSource,
    required this.recorded,
    required this.overdue,
    required this.surprising,
    this.actualAmount,
    this.paidDate,
    this.transactionId,
    this.paidFromAccountId,
    this.paidFromAccountName,
    this.recordedTransaction = false,
    this.beforeStart = false,
    this.afterEnd = false,
    this.paidByCardPayment,
    this.paidWithoutTransaction = false,
    this.fundCovered,
    this.fundMoveTransactionId,
    this.fundMoveRecorded,
    this.bankTransferToLink,
  });

  factory BillOccurrence.fromJson(JsonMap json) {
    final paid = json.stringOrNull('paidDate');
    final byCard = json.objectOrNull('paidByCardPayment');
    return BillOccurrence(
      billId: json.string('billId'),
      dueDate: CalendarDate.parse(json.string('dueDate')),
      expectedAmount: json.amount('expectedAmount'),
      status: OccurrenceStatus.parse(json.string('status')),
      actualAmount: json.amountOrNull('actualAmount'),
      paidDate: paid == null ? null : CalendarDate.parse(paid),
      statusSource: json.string('statusSource'),
      recorded: json.boolean('recorded'),
      overdue: json.boolean('overdue'),
      surprising: json.boolean('surprising'),
      transactionId: json.stringOrNull('transactionId'),
      // Absent from a server older than money-flow step 1: read as none.
      paidFromAccountId: json.stringOrNull('paidFromAccountId'),
      paidFromAccountName: json.stringOrNull('paidFromAccountName'),
      recordedTransaction: json.booleanOr('recordedTransaction', fallback: false),
      beforeStart: json.booleanOr('beforeStart', fallback: false),
      // Absent from a server a release behind (#85): read as false.
      afterEnd: json.booleanOr('afterEnd', fallback: false),
      paidByCardPayment: byCard == null ? null : PaidByCardPayment.fromJson(byCard),
      // Absent from a server a release behind (#115): read as false.
      paidWithoutTransaction: json.booleanOr('paidWithoutTransaction', fallback: false),
      // #212: a saving-up bill's payment only; absent from an older server and every other one.
      fundCovered: json.amountOrNull('fundCovered'),
      fundMoveTransactionId: json.stringOrNull('fundMoveTransactionId'),
      // #212, N8: absent with no move, and from a server a release behind.
      fundMoveRecorded: json['fundMoveRecorded'] == null ? null : json.boolean('fundMoveRecorded'),
      bankTransferToLink: switch (json.objectOrNull('bankTransferToLink')) {
        final JsonMap found => BankTransferToLink.fromJson(found),
        null => null,
      },
    );
  }

  /// What a saving-up bill's fund paid of this payment, stored at payment (#212). Null otherwise.
  final String? fundCovered;

  /// The move back from savings this payment recorded or linked (#212). Null: none.
  final String? fundMoveTransactionId;

  /// With a move: `true` when it was recorded here (deleting the payment removes it), `false` when
  /// the bank's transfer was linked (deleting only unlinks it). Null with no move, and from a
  /// server a release behind, which reads as recorded.
  final bool? fundMoveRecorded;

  /// On a saving-up bill's date (N8): the bank's transfer Mark paid or Move later would link
  /// instead of recording a move. For a date still due it assumes the bill's own Paid from, the
  /// budgeted amount and today. Null when there is none, and from an older server.
  final BankTransferToLink? bankTransferToLink;

  /// Skipped before the bill started: one plain chip says all of it (0.8.2).
  bool get skippedBeforeStart => status == OccurrenceStatus.skipped && beforeStart;

  /// Marked paid and nothing records it: "Paid, no transaction", with a way to link one. Never true
  /// for a payment a card payment's automatic match settled.
  final bool paidWithoutTransaction;

  /// Set while a card payment's automatic match is what marks this paid (#66, ADR-0058). Absent
  /// from a server a release behind; marking it by hand clears it.
  final PaidByCardPayment? paidByCardPayment;

  /// Recorded before the bill's start date, and kept: a start date never removes a record.
  final bool beforeStart;

  /// Recorded after the bill's end date, and kept: an end date never removes a record (#85).
  final bool afterEnd;

  final String billId;
  final CalendarDate dueDate;
  final String expectedAmount;
  final OccurrenceStatus status;

  /// What was really paid; null until somebody records a payment.
  final String? actualAmount;
  final CalendarDate? paidDate;

  /// `MANUAL` or `AUTO_MATCHED`: a figure somebody asserted is never shown as one the app inferred.
  final String statusSource;

  /// Whether anything is stored. False is the common case, and is not an error.
  final bool recorded;
  final bool overdue;
  final bool surprising;

  /// The transaction that paid it, recorded here ("Paid from") or matched by a check-in.
  final String? transactionId;

  /// The account that transaction is in: "Paid from Everyday Checking".
  final String? paidFromAccountId;
  final String? paidFromAccountName;

  /// True when marking it paid wrote that transaction: un-paying it deletes it.
  final bool recordedTransaction;

  /// Linked to a transaction this payment did not record, so its account is not a choice here.
  bool get linkedElsewhere => transactionId != null && !recordedTransaction;

  String get sourceKey => switch (statusSource) {
    'MANUAL' => 'bills.source.MANUAL',
    'AUTO_MATCHED' => 'bills.source.AUTO_MATCHED',
    _ => 'bills.source.unknown',
  };

  /// Both figures only when a payment differed from the budget: the difference is the useful
  /// number, and repeating an equal one on every row says nothing (bills-and-income.md, UI).
  bool get showsBothFigures =>
      status == OccurrenceStatus.paid &&
      actualAmount != null &&
      !sameAmount(actualAmount!, expectedAmount);

  /// The one figure a row shows otherwise: what was paid when that is known.
  String get figure =>
      status == OccurrenceStatus.paid && actualAmount != null ? actualAmount! : expectedAmount;
}

/// A payee and account a weekly check-in remembered as paying this bill.
final class BillMapping {
  const BillMapping({
    required this.ruleId,
    required this.payeeName,
    required this.accountId,
    required this.accountName,
    this.accountLastFour,
  });

  factory BillMapping.fromJson(JsonMap json) => BillMapping(
    ruleId: json.string('ruleId'),
    payeeName: json.string('payeeName'),
    accountId: json.string('accountId'),
    accountName: json.string('accountName'),
    accountLastFour: json.stringOrNull('accountLastFour'),
  );

  final String ruleId;

  /// From a bank file: drawn in its own direction-neutral text.
  final String payeeName;
  final String accountId;
  final String accountName;
  final String? accountLastFour;
}

/// One bill, as `BillResponse` sends it.
final class Bill {
  const Bill({
    required this.id,
    required this.name,
    required this.expectedAmount,
    required this.currency,
    required this.schedule,
    required this.amountVaries,
    required this.active,
    required this.occurrences,
    required this.mappings,
    required this.version,
    this.categoryId,
    this.categoryName,
    this.categoryParentName,
    this.tolerance,
    this.startDate,
    this.endDate,
    this.ended = false,
    this.paidFromAccountId,
    this.paidFromAccountName,
    this.paidFromAccountArchived = false,
    this.paidFromCard = false,
    this.debtId,
    this.debtName,
    this.debtPrompt,
    this.existingPayment,
    this.payUrl,
    this.payAtUrl,
    this.payAtHost,
    this.nextTermsChange,
    this.saveUp,
  });

  factory Bill.fromJson(JsonMap json) {
    final currency = json.string('currency');
    // Absent from a server older than start dates: read as none.
    final start = json.stringOrNull('startDate');
    return Bill(
      startDate: start == null ? null : CalendarDate.parse(start),
      // Absent from a server a release behind (#85): read as none, and not ended.
      endDate: switch (json.stringOrNull('endDate')) {
        final String date => CalendarDate.parse(date),
        null => null,
      },
      ended: json.booleanOr('ended', fallback: false),
      // Absent from a server older than a bill's own Paid from: read as none.
      paidFromAccountId: json.stringOrNull('paidFromAccountId'),
      paidFromAccountName: json.stringOrNull('paidFromAccountName'),
      paidFromAccountArchived: json.booleanOr('paidFromAccountArchived', fallback: false),
      paidFromCard: json.booleanOr('paidFromCard', fallback: false),
      debtId: json.stringOrNull('debtId'),
      debtName: json.stringOrNull('debtName'),
      // Absent from a server a release behind (#176, L6): null, read as "the bill names a debt".
      debtPrompt: switch (json['debtPrompt']) {
        final bool prompt => prompt,
        _ => null,
      },
      existingPayment: ExistingPayment.fromJson(json, currency),
      payUrl: json.stringOrNull('payUrl'),
      payAtUrl: json.stringOrNull('payAtUrl'),
      payAtHost: json.stringOrNull('payAtHost'),
      // Absent from a server a release behind (ADR-0056): read as none.
      nextTermsChange: switch (json.stringOrNull('nextTermsChange')) {
        final String date => CalendarDate.parse(date),
        null => null,
      },
      id: json.string('id'),
      name: json.string('name'),
      categoryId: json.stringOrNull('categoryId'),
      categoryName: json.stringOrNull('categoryName'),
      categoryParentName: json.stringOrNull('categoryParentName'),
      expectedAmount: json.amount('expectedAmount'),
      currency: currency,
      schedule: Schedule.fromJson(json.object('schedule')),
      amountVaries: json.boolean('amountVaries'),
      tolerance: json.amountOrNull('tolerance'),
      active: json.boolean('active'),
      occurrences: [for (final o in json.objects('occurrences')) BillOccurrence.fromJson(o)],
      // Absent on a server from before slice 14: read as none.
      mappings: json['mappings'] == null
          ? const []
          : [for (final m in json.objects('mappings')) BillMapping.fromJson(m)],
      version: json.integer('version'),
      // #212: absent or null from an older server and on every bill that is not saving up.
      saveUp: switch (json.objectOrNull('saveUp')) {
        final JsonMap found => SaveUp.fromJson(found),
        null => null,
      },
    );
  }

  /// Saving up for it (#212, ADR-0093): this month's figures, all the server's. Null when not.
  final SaveUp? saveUp;

  final String id;
  final String name;
  final String? categoryId;
  final String? categoryName;
  final String? categoryParentName;
  final String expectedAmount;

  /// The household's base currency: every bill shares it (ADR-0022).
  final String currency;
  final Schedule schedule;
  final bool amountVaries;

  /// Null unless the amount varies; the two move together.
  final String? tolerance;

  /// A retired bill stops projecting and keeps everything already recorded.
  final bool active;

  /// Nothing falls before it. A fortnightly bill's is never before its first payment.
  final CalendarDate? startDate;

  /// Nothing falls after it (#85). Not retiring: the bill stays active.
  final CalendarDate? endDate;

  /// The end date has gone by today (the server's answer, in the household's day).
  final bool ended;

  /// Ended, with nothing in the month shown: listed under Ended bills rather than the month's.
  bool get endedAndGone => ended && occurrences.isEmpty;

  /// "Paid from": the account Mark paid preselects, a card included. An archived one is still
  /// named, and Mark paid asks for another.
  final String? paidFromAccountId;
  final String? paidFromAccountName;
  final bool paidFromAccountArchived;
  final bool paidFromCard;

  /// The debt this bill pays off, named. Absent from an older server.
  final String? debtId;
  final String? debtName;

  /// Whether marking it paid offers "Also record this against {debtName}" (#176, L6): the server's
  /// rule, false for a debt held at a card (Pay a card pays it). Null from an older server.
  final bool? debtPrompt;

  /// Logged on that debt in the listed month already: ask about the debt unticked (#113).
  final ExistingPayment? existingPayment;

  /// "Where to pay", as stored; and the address to show (the bill's own, else its debt's) with its
  /// host, the visible text. Absent from an older server.
  final String? payUrl;
  final String? payAtUrl;
  final String? payAtHost;

  /// The date of the next change of amount already scheduled, or null (ADR-0056). The amount above
  /// is today's.
  final CalendarDate? nextTermsChange;

  /// The account Mark paid uses: the bill's own, else [lastUsed]. Null when the bill's own is
  /// archived, so the payment sheet asks for another rather than guessing.
  String? markPaidAccount(String lastUsed) {
    final own = paidFromAccountId;
    if (own == null) return lastUsed;
    return paidFromAccountArchived ? null : own;
  }

  /// This month's, in date order. Empty is ordinary.
  final List<BillOccurrence> occurrences;
  final List<BillMapping> mappings;
  final int version;

  Money money(String wire) => Money.fromWire(wire, currency);
}

/// One month's bills and what they come to.
final class BillsPage {
  const BillsPage({
    required this.content,
    required this.total,
    required this.outstanding,
    required this.overdue,
    required this.currency,
    this.byAccount = const [],
    this.saveUpOffered = false,
  });

  factory BillsPage.fromJson(JsonMap json) => BillsPage(
    content: [for (final b in json.objects('content')) Bill.fromJson(b)],
    total: json.amount('total'),
    outstanding: json.amount('outstanding'),
    overdue: json.amount('overdue'),
    currency: json.string('currency'),
    // Absent from an older server: read as none.
    byAccount: json['byAccount'] == null
        ? const []
        : [for (final g in json.objects('byAccount')) AccountBills.fromJson(g)],
    // #212: absent from an older server, which never offers Save up for it.
    saveUpOffered: json.booleanOr('saveUpOffered', fallback: false),
  );

  /// Whether this server offers "Save up for it" (#212): the bill sheet shows the switch only then.
  final bool saveUpOffered;

  final List<Bill> content;
  final String total;
  final String outstanding;
  final String overdue;
  final String currency;

  /// The bills each account pays, and what they come to this month.
  final List<AccountBills> byAccount;

  List<Bill> get active => content.where((b) => b.active).toList();

  List<Bill> get retired => content.where((b) => !b.active).toList();

  /// Active and not [Bill.endedAndGone]: the month's list. An ended bill that still falls in the
  /// month shown stays in it (#85).
  List<Bill> get listed => content.where((b) => b.active && !b.endedAndGone).toList();

  /// Ended, with nothing this month: listed apart, where the end date can be moved or removed.
  List<Bill> get ended => content.where((b) => b.active && b.endedAndGone).toList();
}

/// "On CITI: Netflix, Spotify, Phone · $187.00 this month". The figure is the server's, by the
/// rule the bills total uses.
final class AccountBills {
  const AccountBills({
    required this.accountId,
    required this.accountName,
    required this.archived,
    required this.billIds,
    required this.total,
  });

  factory AccountBills.fromJson(JsonMap json) => AccountBills(
    accountId: json.string('accountId'),
    accountName: json.string('accountName'),
    archived: json.boolean('archived'),
    billIds: json.strings('billIds'),
    total: json.amount('total'),
  );

  final String accountId;
  final String accountName;
  final bool archived;
  final List<String> billIds;
  final String total;
}

/// One paycheck of a source in the month: a projected row, like a bill occurrence (ADR-0044).
/// Marked received, it carries what really arrived, which replaces the plan for that paycheck.
final class Paycheck {
  const Paycheck({
    required this.incomeSourceId,
    required this.payDate,
    required this.plannedAmount,
    required this.received,
    this.receivedAmount,
    this.transactionId,
    this.recordedTransaction = false,
    this.receivedWithoutDeposit = false,
  });

  factory Paycheck.fromJson(JsonMap json) => Paycheck(
    incomeSourceId: json.string('incomeSourceId'),
    payDate: CalendarDate.parse(json.string('payDate')),
    plannedAmount: json.amount('plannedAmount'),
    receivedAmount: json.amountOrNull('receivedAmount'),
    received: json.boolean('received'),
    // Both absent from a server older than #87: read as none, so nothing new is offered or shown.
    transactionId: json.stringOrNull('transactionId'),
    recordedTransaction: json.booleanOr('recordedTransaction', fallback: false),
    // Absent from a server older than #116: read as false, so no tag is shown.
    receivedWithoutDeposit: json.booleanOr('receivedWithoutDeposit', fallback: false),
  );

  final String incomeSourceId;

  /// The paycheck's identity, and the date its `PUT` and `DELETE` address.
  final CalendarDate payDate;

  /// The plan figure under the terms in effect on [payDate]: the low end for hourly pay.
  final String plannedAmount;
  final String? receivedAmount;
  final bool received;

  /// The deposit this paycheck is linked to, if any (#87).
  final String? transactionId;

  /// True when marking it received wrote that deposit: undoing it deletes it.
  final bool recordedTransaction;

  /// Received with no deposit behind it (#116): a deposit can still be linked, which fills it in.
  final bool receivedWithoutDeposit;

  /// Received and linked to a transaction it did not record: not this paycheck's to move, so the
  /// server would refuse a change (`income-deposit-linked`) and the sheet offers no choice.
  bool get linkedElsewhere => received && transactionId != null && !recordedTransaction;

  /// Both figures are worth showing only when what arrived differs from the plan.
  bool get showsBothFigures =>
      receivedAmount != null && !sameAmount(receivedAmount!, plannedAmount);
}

/// One income source, with what it is worth in the month asked about: one [Paycheck] per date
/// the schedule implies — a fortnightly wage lands two or three times (ADR-0044).
final class IncomeSource {
  const IncomeSource({
    required this.id,
    required this.name,
    required this.amount,
    required this.currency,
    required this.schedule,
    required this.sourceOfTruth,
    required this.active,
    required this.dates,
    required this.expectedForPeriod,
    required this.version,
    this.payKind = 'FIXED',
    this.hourlyRate,
    this.minHours,
    this.maxHours,
    this.maxAmount,
    this.startDate,
    this.endDate,
    this.paychecks = const [],
    this.accountId,
    this.accountName,
  });

  /// The pay fields are read leniently: a server from before them sends none, and the source is
  /// then a fixed amount with no paycheck rows.
  factory IncomeSource.fromJson(JsonMap json) {
    final start = json.stringOrNull('startDate');
    final end = json.stringOrNull('endDate');
    return IncomeSource(
      id: json.string('id'),
      name: json.string('name'),
      amount: json.amount('amount'),
      currency: json.string('currency'),
      payKind: json.stringOrNull('payKind') ?? 'FIXED',
      hourlyRate: json.amountOrNull('hourlyRate'),
      minHours: json.amountOrNull('minHours'),
      maxHours: json.amountOrNull('maxHours'),
      maxAmount: json.amountOrNull('maxAmount'),
      schedule: Schedule.fromJson(json.object('schedule')),
      accountId: json.stringOrNull('accountId'),
      accountName: json.stringOrNull('accountName'),
      sourceOfTruth: json.string('sourceOfTruth'),
      active: json.boolean('active'),
      startDate: start == null ? null : CalendarDate.parse(start),
      endDate: end == null ? null : CalendarDate.parse(end),
      dates: [for (final d in json.strings('dates')) CalendarDate.parse(d)],
      paychecks: json['paychecks'] == null
          ? const []
          : [for (final p in json.objects('paychecks')) Paycheck.fromJson(p)],
      expectedForPeriod: json.amount('expectedForPeriod'),
      version: json.integer('version'),
    );
  }

  final String id;
  final String name;

  /// One paycheck's plan figure — the low end for hourly pay. Not the month's total, which is
  /// [expectedForPeriod].
  final String amount;
  final String currency;

  /// `FIXED` or `HOURLY`.
  final String payKind;

  /// Take-home per hour; with [minHours] and [maxHours], null unless hourly.
  final String? hourlyRate;
  final String? minHours;
  final String? maxHours;

  /// The high-end paycheck of hourly pay.
  final String? maxAmount;

  /// No paycheck before it.
  final CalendarDate? startDate;

  /// A retired source's last day: its paychecks on or before it still count.
  final CalendarDate? endDate;
  final List<Paycheck> paychecks;
  final Schedule schedule;

  bool get hourly => payKind == 'HOURLY';
  final String? accountId;
  final String? accountName;
  final String sourceOfTruth;
  final bool active;
  final List<CalendarDate> dates;
  final String expectedForPeriod;
  final int version;

  String get truthKey => switch (sourceOfTruth) {
    'MANUAL_ESTIMATE' => 'bills.truth.MANUAL_ESTIMATE',
    'AUTO' => 'bills.truth.AUTO',
    _ => 'bills.truth.unknown',
  };
}

/// One month's income and what it comes to: an expectation, not money that arrived.
final class IncomeList {
  const IncomeList({required this.content, required this.total, required this.currency});

  factory IncomeList.fromJson(JsonMap json) => IncomeList(
    content: [for (final s in json.objects('content')) IncomeSource.fromJson(s)],
    total: json.amount('total'),
    currency: json.string('currency'),
  );

  final List<IncomeSource> content;
  final String total;
  final String currency;

  List<IncomeSource> get active => content.where((s) => s.active).toList();

  List<IncomeSource> get retired => content.where((s) => !s.active).toList();
}

/// The terms and the subtraction — the figure the page exists for, from
/// `GET /api/periods/{period}/summary`. `left` goes negative and is never clamped; `owed` is never
/// part of the subtraction.
final class PeriodSummary {
  const PeriodSummary({
    required this.period,
    required this.income,
    required this.bills,
    required this.billsOutstanding,
    required this.billsOverdue,
    required this.envelopesAllocated,
    required this.owed,
    required this.debtCount,
    required this.debtMinimums,
    required this.debtMinimumsNotInBills,
    required this.goalsSetAside,
    required this.goalsCounted,
    required this.debtPlanExtraExceedsLeft,
    required this.left,
    required this.currency,
    this.debtPlanExtra,
    this.committed,
    this.breakdown,
    this.overPlan,
    this.notInPlan,
    this.movedToInvestments,
    this.billsExcludingDebts,
    this.debtPayments,
  });

  factory PeriodSummary.fromJson(JsonMap json) => PeriodSummary(
    period: json.string('period'),
    income: json.amount('income'),
    bills: json.amount('bills'),
    billsOutstanding: json.amount('billsOutstanding'),
    billsOverdue: json.amount('billsOverdue'),
    envelopesAllocated: json.amount('envelopesAllocated'),
    owed: json.amount('owed'),
    debtCount: json.integer('debtCount'),
    debtMinimums: json.amount('debtMinimums'),
    debtMinimumsNotInBills: json.amount('debtMinimumsNotInBills'),
    goalsSetAside: json.amount('goalsSetAside'),
    goalsCounted: json.integer('goalsCounted'),
    debtPlanExtra: json.amountOrNull('debtPlanExtra'),
    debtPlanExtraExceedsLeft: json.boolean('debtPlanExtraExceedsLeft'),
    left: json.amount('left'),
    currency: json.string('currency'),
    // Absent from a server older than 0.5.0: the screen then shows the five terms.
    committed: json.amountOrNull('committed'),
    breakdown: switch (json.objectOrNull('breakdown')) {
      final JsonMap parts => CommittedBreakdown.fromJson(parts),
      null => null,
    },
    // ADR-0064 (#108): absent from a server older than the change, which then shows what it did.
    overPlan: json.amountOrNull('overPlan'),
    notInPlan: json.amountOrNull('notInPlan'),
    // #161: absent from an older server.
    movedToInvestments: json.amountOrNull('movedToInvestments'),
    // ADR-0049's parts of `committed`, sent beside it: absent from a server older than 0.5.0.
    billsExcludingDebts: json.amountOrNull('billsExcludingDebts'),
    debtPayments: json.amountOrNull('debtPayments'),
  );

  /// `bills` less the bills that pay a debt's minimum: one part of `committed`; null from an older
  /// server.
  final String? billsExcludingDebts;

  /// Every debt's payment this month, by its bill or at its minimum: one part of `committed`; null
  /// from an older server.
  final String? debtPayments;

  /// Envelopes spent past their allocation, and all spending from archived ones; null from an
  /// older server.
  final String? overPlan;

  /// Spending no bill, envelope, debt payment, goal or paycheck owns; null from an older server.
  final String? notInPlan;

  /// Money moved into investments this month, less what came back out (#161): not spending, but
  /// it comes off what's left. Null from an older server.
  final String? movedToInvestments;

  /// Whether a negative What's left is the household's spending past its plan rather than a plan
  /// that does not fit its income (ADR-0064): the two terms add to something, and income covers
  /// everything else committed. False when either field is absent (an older server), so the note
  /// keeps saying what it always did.
  bool get leftIsSpentPastPlan {
    final over = overPlan;
    final outside = notInPlan;
    final total = committed;
    if (over == null || outside == null || total == null) return false;
    final past = parseWireAmount(over) + parseWireAmount(outside);
    if (past <= Decimal.zero) return false;
    return parseWireAmount(income) - (parseWireAmount(total) - past) >= Decimal.zero;
  }

  /// `income − left` as one figure (ADR-0049), or null from an older server.
  final String? committed;

  /// The four parts of [committed], item by item, or null from an older server.
  final CommittedBreakdown? breakdown;

  final String period;
  final String income;
  final String bills;
  final String billsOutstanding;
  final String billsOverdue;
  final String envelopesAllocated;
  final String owed;

  /// In every currency, while [owed] and the minimums are the base currency only.
  final int debtCount;
  final String debtMinimums;
  final String debtMinimumsNotInBills;
  final String goalsSetAside;
  final int goalsCounted;
  final String? debtPlanExtra;

  /// Compared on the server, so this client compares no amounts to say it.
  final bool debtPlanExtraExceedsLeft;
  final String left;
  final String currency;

  Money money(String wire) => Money.fromWire(wire, currency);
}

/// Bills, envelopes, debt payments and goals: the parts of what is committed this month.
final class CommittedBreakdown {
  const CommittedBreakdown({
    required this.bills,
    required this.envelopes,
    required this.debtPayments,
    required this.goals,
    this.overPlan,
    this.notInPlan,
  });

  factory CommittedBreakdown.fromJson(JsonMap json) => CommittedBreakdown(
    overPlan: switch (json.objectOrNull('overPlan')) {
      final JsonMap line => OverPlanLine.fromJson(line),
      null => null,
    },
    notInPlan: switch (json.objectOrNull('notInPlan')) {
      final JsonMap line => NotInPlanLine.fromJson(line),
      null => null,
    },
    bills: CommittedLine.fromJson(json.object('bills')),
    envelopes: CommittedLine.fromJson(json.object('envelopes')),
    debtPayments: CommittedLine.fromJson(json.object('debtPayments')),
    goals: CommittedLine.fromJson(json.object('goals')),
  );

  final CommittedLine bills;
  final CommittedLine envelopes;
  final CommittedLine debtPayments;
  final CommittedLine goals;

  /// Null from a server older than ADR-0064.
  final OverPlanLine? overPlan;
  final NotInPlanLine? notInPlan;
}

/// Envelopes spent past their plan (ADR-0064): the amount and each envelope behind it.
final class OverPlanLine {
  const OverPlanLine({required this.amount, required this.items});

  factory OverPlanLine.fromJson(JsonMap json) => OverPlanLine(
    amount: json.amount('amount'),
    items: json['items'] == null
        ? const []
        : [for (final item in json.objects('items')) OverPlanItem.fromJson(item)],
  );

  final String amount;
  final List<OverPlanItem> items;
}

final class OverPlanItem {
  const OverPlanItem({
    required this.id,
    required this.name,
    required this.allocated,
    required this.spent,
    required this.amount,
    required this.archived,
  });

  factory OverPlanItem.fromJson(JsonMap json) => OverPlanItem(
    id: json.string('id'),
    name: json.string('name'),
    allocated: json.amount('allocated'),
    spent: json.amount('spent'),
    amount: json.amount('amount'),
    archived: json.booleanOr('archived', fallback: false),
  );

  final String id;
  final String name;
  final String allocated;
  final String spent;
  final String amount;
  final bool archived;
}

/// Spending nothing in the plan owns (ADR-0064): the largest outflows, what nets against them and
/// the categories left out because the plan already covers them.
final class NotInPlanLine {
  const NotInPlanLine({
    required this.amount,
    required this.items,
    required this.itemCount,
    required this.truncated,
    required this.refunds,
    required this.goalWithdrawals,
    required this.notCounted,
  });

  factory NotInPlanLine.fromJson(JsonMap json) => NotInPlanLine(
    amount: json.amount('amount'),
    items: json['items'] == null
        ? const []
        : [for (final item in json.objects('items')) UnplannedItem.fromJson(item)],
    itemCount: json.integerOr('itemCount', fallback: 0),
    truncated: json.booleanOr('truncated', fallback: false),
    refunds: json.amountOrNull('refunds') ?? '0',
    goalWithdrawals: json.amountOrNull('goalWithdrawals') ?? '0',
    notCounted: json['notCounted'] == null
        ? const []
        : [for (final item in json.objects('notCounted')) NotCountedItem.fromJson(item)],
  );

  final String amount;
  final List<UnplannedItem> items;
  final int itemCount;
  final bool truncated;
  final String refunds;
  final String goalWithdrawals;
  final List<NotCountedItem> notCounted;
}

final class UnplannedItem {
  const UnplannedItem({
    required this.transactionId,
    required this.date,
    required this.amount,
    this.payeeName,
    this.accountName,
  });

  factory UnplannedItem.fromJson(JsonMap json) => UnplannedItem(
    transactionId: json.string('transactionId'),
    date: CalendarDate.parse(json.string('date')),
    payeeName: json.stringOrNull('payeeName'),
    accountName: json.stringOrNull('accountName'),
    amount: json.amount('amount'),
  );

  final String transactionId;
  final CalendarDate date;
  final String? payeeName;
  final String? accountName;
  final String amount;
}

/// One part: its amount, the items that sum to it, and the items of its kind that add nothing.
final class CommittedLine {
  const CommittedLine({
    required this.amount,
    required this.items,
    required this.notCounted,
    this.planExtra,
    this.plannedExtras,
  });

  factory CommittedLine.fromJson(JsonMap json) => CommittedLine(
    amount: json.amount('amount'),
    planExtra: json.amountOrNull('planExtra'),
    plannedExtras: json['plannedExtras'] == null
        ? null
        : [for (final row in json.objects('plannedExtras')) BreakdownPlannedExtra.fromJson(row)],
    items: [for (final item in json.objects('items')) CommittedItem.fromJson(item)],
    notCounted: [for (final item in json.objects('notCounted')) NotCountedItem.fromJson(item)],
  );

  final String amount;
  final List<CommittedItem> items;
  final List<NotCountedItem> notCounted;

  /// The debt payments' own row for the payoff plan's monthly extra (ADR-0052), counted in
  /// [amount] and not one of [items]; null on any other part, and when the plan has no extra.
  final String? planExtra;

  /// The viewed month's planned extras, each its own row, counted whether or not it is paid yet
  /// (#68). Debt payments only; **null from a server a release behind**, which is how the screen
  /// knows not to offer *Add a planned extra*.
  final List<BreakdownPlannedExtra>? plannedExtras;
}

/// One thing a part adds up. A debt payment made by a bill names the bill.
final class CommittedItem {
  const CommittedItem({required this.id, required this.name, required this.amount, this.billName});

  factory CommittedItem.fromJson(JsonMap json) => CommittedItem(
    id: json.string('id'),
    name: json.string('name'),
    amount: json.amount('amount'),
    billName: json.stringOrNull('billName'),
  );

  final String id;
  final String name;
  final String amount;
  final String? billName;
}

/// One thing that adds nothing this month, and why: `NOTHING_THIS_MONTH`, `OTHER_CURRENCY`,
/// `ARCHIVED` or `PAID_OFF_BY_PLAN`. A reason this phone does not know is shown as the name alone.
final class NotCountedItem {
  const NotCountedItem({
    required this.id,
    required this.name,
    required this.reason,
    this.repeatsFrom,
  });

  factory NotCountedItem.fromJson(JsonMap json) => NotCountedItem(
    id: json.string('id'),
    name: json.string('name'),
    reason: json.string('reason'),
    // Absent from a server older than repeating envelopes.
    repeatsFrom: json.stringOrNull('repeatsFrom'),
  );

  final String id;
  final String name;
  final String reason;

  /// An envelope that repeats every month from this later month, `YYYY-MM`; else null.
  final String? repeatsFrom;
}

/// A bill saving up (#212, ADR-0093): the savings account and this month's figures, worked out by
/// the server. Money stays the server's string (ADR-0006).
final class SaveUp {
  const SaveUp({
    required this.accountId,
    required this.accountName,
    required this.accountArchived,
    required this.monthly,
    required this.setAside,
    required this.toSetAside,
    required this.saved,
    required this.target,
    required this.dueOn,
    required this.behind,
    required this.paidThisCycle,
    required this.dueThisMonth,
    required this.counts,
    required this.covered,
    required this.open,
  });

  factory SaveUp.fromJson(JsonMap json) => SaveUp(
    accountId: json.string('accountId'),
    accountName: json.string('accountName'),
    accountArchived: json.booleanOr('accountArchived', fallback: false),
    monthly: json.amount('monthly'),
    setAside: json.amount('setAside'),
    toSetAside: json.amount('toSetAside'),
    saved: json.amount('saved'),
    target: json.amount('target'),
    dueOn: CalendarDate.parse(json.string('dueOn')),
    behind: json.amount('behind'),
    paidThisCycle: json.booleanOr('paidThisCycle', fallback: false),
    dueThisMonth: json.booleanOr('dueThisMonth', fallback: false),
    counts: json.amount('counts'),
    covered: json.amount('covered'),
    open: json.booleanOr('open', fallback: true),
  );

  final String accountId;
  final String accountName;
  final bool accountArchived;

  /// The plan's figure: "$100/mo".
  final String monthly;

  /// Set aside this month.
  final String setAside;

  /// Still to set aside this month: Set aside's amount.
  final String toSetAside;

  /// What the fund holds now: "$300 of $600".
  final String saved;

  /// The cycle's amount.
  final String target;

  /// The cycle's due date.
  final CalendarDate dueOn;

  /// Planned earlier in the cycle and not set aside: "$45 behind".
  final String behind;

  /// The cycle's payment is made: "Paid · saving again from July".
  final bool paidThisCycle;
  final bool dueThisMonth;

  /// What this month's bills count for it.
  final String counts;

  /// What the fund pays of the due payment: Mark paid's "Also move $600".
  final String covered;

  /// False for one switched off that still counts this month.
  final bool open;
}

/// The schedules a bill may save up on (D3): every few months, yearly, a dated one-time bill.
bool saveUpAllowed(ScheduleKind kind, {required bool hasDate}) => switch (kind) {
  ScheduleKind.everyNMonths || ScheduleKind.yearly => true,
  ScheduleKind.oneTime => hasDate,
  _ => false,
};
