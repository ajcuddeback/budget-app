import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/accounts/data/credit_usage.dart';
import 'package:nightjar/features/bank/domain/bank_check.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/shared/figures.dart';

/// The wire shapes of the debt API, as `DebtResponses.java` sends them (debt-plan.md).
///
/// **Every amount and the rate are strings and stay strings** (ADR-0006): the server computes and
/// the phone displays. **Every solver figure travels with its source**, so a figure the app worked
/// out is never mistaken for one the household asserted.

/// How a term got its value. `FROM_PLAN` is the payment the ladder allocated.
enum TermSource {
  entered,
  solved,
  fromPlan,
  unknown;

  static TermSource parse(String wire) => switch (wire) {
    'ENTERED' => entered,
    'SOLVED' => solved,
    'FROM_PLAN' => fromPlan,
    _ => unknown,
  };
}

/// What the household calls a debt. A label: the arithmetic is the same for every one.
enum DebtType {
  creditCard('CREDIT_CARD'),
  lineOfCredit('LINE_OF_CREDIT'),
  carLoan('CAR_LOAN'),
  studentLoan('STUDENT_LOAN'),
  mortgage('MORTGAGE'),
  personalLoan('PERSONAL_LOAN'),
  medical('MEDICAL'),
  other('OTHER');

  DebtType(this.wire);

  final String wire;

  static DebtType? parse(String wire) => values.where((type) => type.wire == wire).firstOrNull;

  /// The kind this type decides: a credit card and a line of credit revolve, every other type is
  /// an installment.
  String get kind => this == creditCard || this == lineOfCredit ? 'CREDIT_CARD' : 'INSTALLMENT';

  String get messageKey => 'debt.type.$wire';
}

/// The web's key for a type, a newer server's unknown one included.
String debtTypeKey(String wire) => switch (DebtType.parse(wire)) {
  final DebtType type => type.messageKey,
  null => 'debt.type.unknown',
};

enum Strategy {
  avalanche,
  snowball,
  custom;

  static Strategy? parse(String wire) => switch (wire) {
    'AVALANCHE' => avalanche,
    'SNOWBALL' => snowball,
    'CUSTOM' => custom,
    _ => null,
  };

  String get wire => name.toUpperCase();

  String get messageKey => 'debt.strategy.$wire';
}

/// The web's key for a strategy, a newer server's unknown one included.
String strategyKey(String wire) => switch (Strategy.parse(wire)) {
  final Strategy s => s.messageKey,
  null => 'debt.strategy.unknown',
};

/// Why there is no projection. **Not an error**.
String projectionReasonKey(String? reason) => switch (reason) {
  'never-clears' => 'debt.reason.neverClears',
  _ => 'debt.reason.unknown',
};

String balanceSourceKey(String source) => switch (source) {
  'CONFIRMED' => 'debt.balanceSource.CONFIRMED',
  'ESTIMATED' => 'debt.balanceSource.ESTIMATED',
  'LINKED_STATEMENT' => 'debt.balanceSource.LINKED_STATEMENT',
  _ => 'debt.balanceSource.unknown',
};

String provenanceKey(String provenance) => switch (provenance) {
  'USER_LOGGED' => 'debt.provenance.USER_LOGGED',
  'AUTO_MATCHED' => 'debt.provenance.AUTO_MATCHED',
  'STATEMENT_CORRECTION' => 'debt.provenance.STATEMENT_CORRECTION',
  _ => 'debt.provenance.unknown',
};

/// One debt, as `DebtResponse` sends it. Four fields are the ones a screen gets wrong by rendering
/// them as ordinary: a **negative** `planExtra`, a **null** rate that is not derivable, a **stale**
/// balance, and a **null** progress.
final class Debt {
  const Debt({
    required this.id,
    required this.name,
    required this.kind,
    required this.type,
    required this.currency,
    required this.balance,
    required this.balanceSource,
    required this.balanceAsOf,
    required this.estimatedMonths,
    required this.balanceStale,
    required this.anchorBalance,
    required this.anchorDate,
    required this.aprSource,
    required this.aprDerivable,
    required this.minimumPayment,
    required this.paymentSource,
    required this.horizonSource,
    required this.archived,
    required this.paymentCount,
    required this.version,
    this.servicer,
    this.apr,
    this.originalBalance,
    this.paidOffSoFar,
    this.progressPercent,
    this.payment,
    this.monthsLeft,
    this.payoffMonth,
    this.totalInterestLeft,
    this.projectionReason,
    this.rung,
    this.planMinimum,
    this.planExtra,
    this.accountId,
    this.billId,
    this.balanceFromAccount = false,
    this.creditLimit,
    this.creditLimitFromCard = false,
    this.creditUsage,
    this.bankCheck,
    this.payUrl,
    this.payAtUrl,
    this.payAtHost,
    this.escrowPerPayment,
    this.insurancePerPayment,
    this.feesPerPayment,
    this.extraPerMonth,
    this.billPayment,
    this.originalTermMonths,
    this.originationCheck,
    this.noRollOver = false,
    this.planPayoffMonth,
    this.rollOver,
    this.nextTermsChange,
    this.paidOffAt,
    this.replacesDebtId,
  });

  factory Debt.fromJson(JsonMap json) => Debt(
    id: json.string('id'),
    name: json.string('name'),
    kind: json.string('kind'),
    // A response cached from a server that predates types carries the kind alone.
    type:
        json.stringOrNull('type') ??
        (json.string('kind') == 'CREDIT_CARD' ? DebtType.creditCard.wire : DebtType.other.wire),
    servicer: json.stringOrNull('servicer'),
    currency: json.string('currency'),
    balance: json.amount('balance'),
    balanceSource: json.string('balanceSource'),
    balanceAsOf: CalendarDate.parse(json.string('balanceAsOf')),
    estimatedMonths: json.integer('estimatedMonths'),
    balanceStale: json.boolean('balanceStale'),
    anchorBalance: json.amount('anchorBalance'),
    anchorDate: CalendarDate.parse(json.string('anchorDate')),
    apr: _rateOrNull(json, 'apr'),
    aprSource: TermSource.parse(json.string('aprSource')),
    aprDerivable: json.boolean('aprDerivable'),
    minimumPayment: json.amount('minimumPayment'),
    originalBalance: json.amountOrNull('originalBalance'),
    paidOffSoFar: json.amountOrNull('paidOffSoFar'),
    progressPercent: _rateOrNull(json, 'progressPercent'),
    payment: json.amountOrNull('payment'),
    paymentSource: TermSource.parse(json.string('paymentSource')),
    monthsLeft: json.integerOrNull('monthsLeft'),
    payoffMonth: json.monthOrNull('payoffMonth'),
    horizonSource: TermSource.parse(json.string('horizonSource')),
    totalInterestLeft: json.amountOrNull('totalInterestLeft'),
    projectionReason: json.stringOrNull('projectionReason'),
    rung: json.integerOrNull('rung'),
    planMinimum: json.amountOrNull('planMinimum'),
    planExtra: json.amountOrNull('planExtra'),
    accountId: json.stringOrNull('accountId'),
    billId: json.stringOrNull('billId'),
    // Absent from a server older than card items: no debt there reads its card's ledger.
    balanceFromAccount: json.booleanOr('balanceFromAccount', fallback: false),
    // Absent from a server older than credit limits (#64): no limit, no usage.
    creditLimit: json.amountOrNull('creditLimit'),
    creditLimitFromCard: json.booleanOr('creditLimitFromCard', fallback: false),
    creditUsage: CreditUsage.fromJsonOrNull(json, 'creditUsage'),
    // Absent from a server older than #174, and null for a debt no bank keeps.
    bankCheck: switch (json.objectOrNull('bankCheck')) {
      final JsonMap check => BankCheck.fromJson(check),
      null => null,
    },
    // Absent from a server older than pay addresses: read as none.
    payUrl: json.stringOrNull('payUrl'),
    payAtUrl: json.stringOrNull('payAtUrl'),
    payAtHost: json.stringOrNull('payAtHost'),
    archived: json.boolean('archived'),
    paymentCount: json.integer('paymentCount'),
    version: json.integer('version'),
    // Below: absent from a server older than bill-paid debts, and the screens show what they did.
    escrowPerPayment: json.amountOrNull('escrowPerPayment'),
    insurancePerPayment: json.amountOrNull('insurancePerPayment'),
    feesPerPayment: json.amountOrNull('feesPerPayment'),
    extraPerMonth: json.amountOrNull('extraPerMonth'),
    billPayment: switch (json.objectOrNull('billPayment')) {
      final JsonMap bill => BillPayment.fromJson(bill),
      null => null,
    },
    originalTermMonths: json.integerOrNull('originalTermMonths'),
    originationCheck: switch (json.objectOrNull('originationCheck')) {
      final JsonMap check => OriginationCheck.fromJson(check),
      null => null,
    },
    noRollOver: json.booleanOr('noRollOver', fallback: false),
    planPayoffMonth: json.monthOrNull('planPayoffMonth'),
    rollOver: switch (json.objectOrNull('rollOver')) {
      final JsonMap rollOver => RollOver.fromJson(rollOver),
      null => null,
    },
    // Absent from a server a release behind (ADR-0056): read as none.
    nextTermsChange: json.monthOrNull('nextTermsChange'),
    paidOffAt: json.stringOrNull('paidOffAt'),
    // Absent from a server a release behind (ADR-0092): read as none.
    replacesDebtId: json.stringOrNull('replacesDebtId'),
  );

  final String id;
  final String name;

  /// Per payment of the linked bill, none of which reduces the balance (ADR-0047).
  final String? escrowPerPayment;
  final String? insurancePerPayment;
  final String? feesPerPayment;

  /// The household's own regular extra on this debt, every month.
  final String? extraPerMonth;

  /// What one payment of the linked bill is made of; null without a bill the plan can follow.
  final BillPayment? billPayment;
  final int? originalTermMonths;

  /// The minimum against the formula for the original terms. It never replaces the minimum.
  final OriginationCheck? originationCheck;

  /// The household rolls nothing onto this debt.
  final bool noRollOver;

  /// `YYYY-MM`: when the plan clears it, beside its own [payoffMonth].
  final String? planPayoffMonth;

  /// When the plan's money starts rolling onto it.
  final RollOver? rollOver;

  /// `YYYY-MM`: the month of the next change of terms already scheduled, or null (ADR-0056). The
  /// terms above are today's.
  final String? nextTermsChange;

  /// When the debt was paid off, or null. A paid-off debt's terms are left as they are.
  final String? paidOffAt;

  bool get paidOff => paidOffAt != null;

  /// The wire kind: a newer server's kind is still a debt.
  final String kind;

  /// The wire type, which is what the screens name the debt by.
  final String type;
  final String? servicer;
  final String currency;

  /// Derived: the anchor rolled forward by the payments after it. **Never solved.**
  final String balance;
  final String balanceSource;
  final CalendarDate balanceAsOf;
  final int estimatedMonths;

  /// Past the estimation cap: the figure is the last confirmed one, and a statement is asked for.
  final bool balanceStale;
  final String anchorBalance;
  final CalendarDate anchorDate;

  /// A percentage, or null — and then [aprDerivable] says whether it is "not entered" or "not
  /// available". **Never rendered as 0%.**
  final String? apr;
  final TermSource aprSource;
  final bool aprDerivable;
  final String minimumPayment;
  final String? originalBalance;
  final String? paidOffSoFar;

  /// Null without an original balance: progress is **absent**, never 0%.
  final String? progressPercent;
  final String? payment;
  final TermSource paymentSource;
  final int? monthsLeft;

  /// `YYYY-MM`: months, not days.
  final String? payoffMonth;
  final TermSource horizonSource;
  final String? totalInterestLeft;
  final String? projectionReason;

  /// Null for a debt outside the ladder: archived, settled, or at zero.
  final int? rung;
  final String? planMinimum;

  /// **Can be negative** (ADR-0036): a debt owing less than its own minimum.
  final String? planExtra;
  final String? accountId;
  final String? billId;

  /// A card added to the plan from its page: its balance is the card's ledger, and it is paid from
  /// the card, so this debt takes no payment and no statement here.
  final bool balanceFromAccount;

  /// A revolving debt's own credit limit (#64), as the server's amount string, or null. Ignored
  /// while [creditLimitFromCard]: then the limit is the card's, entered on the card.
  final String? creditLimit;
  final bool creditLimitFromCard;

  /// The balance against the limit in force, with the household's level; null without one.
  final CreditUsage? creditUsage;

  /// For a loan the bank keeps (#165), when Nightjar Budget last reached the bank and whether it is
  /// failing to now (#174, bank-connections.md rule 33b); null for any other debt.
  final BankCheck? bankCheck;

  /// "Where to pay", as stored; and the address to show (the debt's own, else its bill's) with its
  /// host, the visible text.
  final String? payUrl;
  final String? payAtUrl;
  final String? payAtHost;
  final bool archived;
  final int paymentCount;
  final int version;

  /// The hand-kept debt this card-backed one took over from, by Follow the linked card (ADR-0092),
  /// or null.
  final String? replacesDebtId;

  Money money(String wire) => Money.fromWire(wire, currency);

  /// An estimate, or past the cap — either way the confirm sheet is offered.
  bool get estimated => balanceSource == 'ESTIMATED' || balanceStale;
}

/// What one payment of the linked bill is made of (ADR-0047). Every figure is the server's.
final class BillPayment {
  const BillPayment({
    required this.schedule,
    required this.paymentsPerYear,
    required this.billAmount,
    required this.minimumPerPayment,
    required this.escrow,
    required this.insurance,
    required this.fees,
    required this.towardTheLoan,
    required this.extraPerPayment,
    required this.partsExceedBill,
    required this.needsConfirming,
    required this.unexplained,
  });

  factory BillPayment.fromJson(JsonMap json) => BillPayment(
    schedule: json.string('schedule'),
    paymentsPerYear: json.integer('paymentsPerYear'),
    billAmount: json.amount('billAmount'),
    minimumPerPayment: json.amount('minimumPerPayment'),
    escrow: json.amount('escrow'),
    insurance: json.amount('insurance'),
    fees: json.amount('fees'),
    towardTheLoan: json.amount('towardTheLoan'),
    extraPerPayment: json.amount('extraPerPayment'),
    partsExceedBill: json.boolean('partsExceedBill'),
    needsConfirming: json.boolean('needsConfirming'),
    unexplained: json.amount('unexplained'),
  );

  /// `MONTHLY`, `FORTNIGHTLY` or `WEEKLY`.
  final String schedule;
  final int paymentsPerYear;
  final String billAmount;
  final String minimumPerPayment;
  final String escrow;
  final String insurance;
  final String fees;
  final String towardTheLoan;
  final String extraPerPayment;
  final bool partsExceedBill;

  /// The bill is above the minimum and nobody has said what the rest is: ask.
  final bool needsConfirming;
  final String unexplained;
}

/// The minimum against the annuity formula for the original terms. Never replaces it.
final class OriginationCheck {
  const OriginationCheck({
    required this.originalBalance,
    required this.apr,
    required this.termMonths,
    required this.formulaPayment,
    required this.minimumPayment,
    required this.agrees,
  });

  factory OriginationCheck.fromJson(JsonMap json) => OriginationCheck(
    originalBalance: json.amount('originalBalance'),
    apr: json.string('apr'),
    termMonths: json.integer('termMonths'),
    formulaPayment: json.amount('formulaPayment'),
    minimumPayment: json.amount('minimumPayment'),
    agrees: json.boolean('agrees'),
  );

  final String originalBalance;
  final String apr;
  final int termMonths;
  final String formulaPayment;
  final String minimumPayment;
  final bool agrees;
}

/// When the plan's money starts rolling onto a debt, and how much.
final class RollOver {
  const RollOver({
    required this.fromMonth,
    required this.afterName,
    required this.amount,
    required this.ownPayment,
    required this.rolledIn,
  });

  factory RollOver.fromJson(JsonMap json) => RollOver(
    fromMonth: json.month('fromMonth'),
    afterName: json.string('afterName'),
    amount: json.amount('amount'),
    ownPayment: json.amount('ownPayment'),
    rolledIn: json.amount('rolledIn'),
  );

  final String fromMonth;
  final String afterName;
  final String amount;
  final String ownPayment;
  final String rolledIn;
}

/// From [fromMonth], [amount] a month the plan no longer needs.
final class Returned {
  const Returned(this.fromMonth, this.amount);

  factory Returned.fromJson(JsonMap json) =>
      Returned(json.month('fromMonth'), json.amount('amount'));

  final String fromMonth;
  final String amount;
}

/// Interest saved against each debt at its own minimum. Null figures carry a [reason].
final class InterestSaved {
  const InterestSaved({
    this.baselineInterest,
    this.planInterest,
    this.saved,
    this.baselinePayoffMonth,
    this.planPayoffMonth,
    this.monthsSooner,
    this.reason,
    this.excludedNoRate = 0,
  });

  factory InterestSaved.fromJson(JsonMap json) => InterestSaved(
    baselineInterest: json.amountOrNull('baselineInterest'),
    planInterest: json.amountOrNull('planInterest'),
    saved: json.amountOrNull('saved'),
    baselinePayoffMonth: json.monthOrNull('baselinePayoffMonth'),
    planPayoffMonth: json.monthOrNull('planPayoffMonth'),
    monthsSooner: json.integerOrNull('monthsSooner'),
    reason: json.stringOrNull('reason'),
    // Absent from a server a release behind, which never leaves a debt out.
    excludedNoRate: json.integerOrNull('excludedNoRate') ?? 0,
  );

  final String? baselineInterest;
  final String? planInterest;
  final String? saved;
  final String? baselinePayoffMonth;
  final String? planPayoffMonth;
  final int? monthsSooner;

  /// `rate-unknown` for a debt with no rate, which has no saving to work out.
  final String? reason;

  /// In a group's or the plan's total, the debts with no rate it leaves out.
  final int excludedNoRate;
}

InterestSaved? _savedOrNull(JsonMap json) => switch (json.objectOrNull('interestSaved')) {
  final JsonMap saved => InterestSaved.fromJson(saved),
  null => null,
};

/// Before and after: each debt at its own minimum against the plan.
final class BeforeAfter {
  const BeforeAfter({
    required this.baselineBalance,
    required this.planBalance,
    required this.baselineInterest,
    required this.planInterest,
  });

  factory BeforeAfter.fromJson(JsonMap json) => BeforeAfter(
    baselineBalance: _series(json, 'baselineBalance'),
    planBalance: _series(json, 'planBalance'),
    baselineInterest: _series(json, 'baselineInterest'),
    planInterest: _series(json, 'planInterest'),
  );

  final List<SeriesPoint> baselineBalance;
  final List<SeriesPoint> planBalance;
  final List<SeriesPoint> baselineInterest;
  final List<SeriesPoint> planInterest;
}

BeforeAfter? _beforeAfterOrNull(JsonMap json) => switch (json.objectOrNull('beforeAfter')) {
  final JsonMap lines => BeforeAfter.fromJson(lines),
  null => null,
};

/// One debt type the household has, sorted soonest cleared first by the server.
final class TypeGroup {
  const TypeGroup({
    required this.type,
    required this.currency,
    required this.debtCount,
    required this.owed,
    this.debtFreeMonth,
    this.paidOffMonth,
    this.reason,
    this.interestSaved,
  });

  factory TypeGroup.fromJson(JsonMap json) => TypeGroup(
    type: json.string('type'),
    currency: json.string('currency'),
    debtCount: json.integer('debtCount'),
    owed: json.amount('owed'),
    debtFreeMonth: json.monthOrNull('debtFreeMonth'),
    paidOffMonth: json.monthOrNull('paidOffMonth'),
    reason: json.stringOrNull('reason'),
    interestSaved: _savedOrNull(json),
  );

  final String type;
  final String currency;
  final int debtCount;
  final String owed;
  final String? debtFreeMonth;
  final String? paidOffMonth;
  final String? reason;
  final InterestSaved? interestSaved;
}

/// A debt's amortization schedule, by year. `source` is `PLAN` or `OWN`.
final class DebtSchedule {
  const DebtSchedule({
    required this.source,
    required this.currency,
    required this.years,
    this.payoffMonth,
    this.totalInterest,
    this.reason,
  });

  factory DebtSchedule.fromJson(JsonMap json) => DebtSchedule(
    source: json.string('source'),
    currency: json.string('currency'),
    payoffMonth: json.monthOrNull('payoffMonth'),
    totalInterest: json.amountOrNull('totalInterest'),
    reason: json.stringOrNull('reason'),
    years: [for (final y in json.objects('years')) ScheduleYear.fromJson(y)],
  );

  final String source;
  final String currency;
  final String? payoffMonth;
  final String? totalInterest;
  final String? reason;
  final List<ScheduleYear> years;
}

final class ScheduleYear {
  const ScheduleYear({
    required this.year,
    required this.paid,
    required this.interest,
    required this.closingBalance,
    required this.months,
  });

  factory ScheduleYear.fromJson(JsonMap json) => ScheduleYear(
    year: json.integer('year'),
    paid: json.amount('paid'),
    interest: json.amount('interest'),
    closingBalance: json.amount('closingBalance'),
    months: [for (final m in json.objects('months')) ScheduleMonth.fromJson(m)],
  );

  final int year;
  final String paid;
  final String interest;
  final String closingBalance;
  final List<ScheduleMonth> months;
}

final class ScheduleMonth {
  const ScheduleMonth({
    required this.month,
    required this.paid,
    required this.interest,
    required this.principal,
    required this.closingBalance,
    this.plannedExtra,
  });

  factory ScheduleMonth.fromJson(JsonMap json) => ScheduleMonth(
    plannedExtra: json.amountOrNull('plannedExtra'),
    month: json.month('month'),
    paid: json.amount('paid'),
    interest: json.amount('interest'),
    principal: json.amount('principal'),
    closingBalance: json.amount('closingBalance'),
  );

  final String month;
  final String paid;
  final String interest;
  final String principal;
  final String closingBalance;

  /// Of [paid], what a planned extra added (ADR-0057). Null in a month with none.
  final String? plannedExtra;

  /// Whether a planned extra added anything: absent and zero say nothing.
  bool get hasPlannedExtra => plannedExtra != null && !sameAmount(plannedExtra!, '0');
}

/// Every debt, with the totals Bills & income shares. Not a page: the plan ranks every debt, and
/// the per-household cap is what makes that safe. `owed` and the minimums are the base currency
/// only while `debtCount` spans every currency (ADR-0022).
final class DebtList {
  const DebtList({
    required this.debts,
    required this.strategy,
    required this.currency,
    required this.owed,
    required this.debtMinimums,
    required this.debtCount,
  });

  factory DebtList.fromJson(JsonMap json) => DebtList(
    debts: [for (final d in json.objects('debts')) Debt.fromJson(d)],
    strategy: json.string('strategy'),
    currency: json.string('currency'),
    owed: json.amount('owed'),
    debtMinimums: json.amount('debtMinimums'),
    debtCount: json.integer('debtCount'),
  );

  final List<Debt> debts;
  final String strategy;
  final String currency;
  final String owed;
  final String debtMinimums;
  final int debtCount;
}

/// What is still owed at the start of [month].
final class SeriesPoint {
  const SeriesPoint(this.month, this.balance);

  factory SeriesPoint.fromJson(JsonMap json) =>
      SeriesPoint(json.month('month'), json.amount('balance'));

  final String month;
  final String balance;
}

List<SeriesPoint> _series(JsonMap json, String key) => [
  for (final p in json.objects(key)) SeriesPoint.fromJson(p),
];

List<SeriesPoint> _optionalSeries(JsonMap json, String key) =>
    json[key] == null ? const [] : _series(json, key);

/// One debt and the lines its chart draws. `seriesMonthStride` is how many months one point
/// stands for: the server thins a long line rather than truncating it.
final class DebtDetail {
  const DebtDetail({
    required this.debt,
    required this.pace,
    required this.atMinimum,
    required this.seriesMonthStride,
    required this.atMinimumIsTheSameLine,
    this.inYourPlan = const [],
    this.interestSaved,
    this.beforeAfter,
    this.knowsSchedule = false,
  });

  factory DebtDetail.fromJson(JsonMap json) => DebtDetail(
    debt: Debt.fromJson(json.object('debt')),
    pace: _series(json, 'pace'),
    atMinimum: _series(json, 'atMinimum'),
    seriesMonthStride: json.integer('seriesMonthStride'),
    atMinimumIsTheSameLine: json.boolean('atMinimumIsTheSameLine'),
    inYourPlan: _optionalSeries(json, 'inYourPlan'),
    interestSaved: _savedOrNull(json),
    beforeAfter: _beforeAfterOrNull(json),
    // The server sends the key, null or not, from the release that also serves the schedule.
    knowsSchedule: json.containsKey('interestSaved'),
  );

  /// Against the debt at its own minimum; absent from an older server.
  final InterestSaved? interestSaved;
  final BeforeAfter? beforeAfter;

  /// False from a server a release behind, which has no schedule to ask for.
  final bool knowsSchedule;

  final Debt debt;
  final List<SeriesPoint> pace;
  final List<SeriesPoint> atMinimum;
  final int seriesMonthStride;
  final bool atMinimumIsTheSameLine;

  /// The balance with the planned extra payments that reach this debt, from the current month.
  /// Empty when none does, and from a server a release behind, which does not send it.
  final List<SeriesPoint> inYourPlan;
}

/// The card payment that logged a debt payment. The name is null once its account is gone.
final class FromCardPayment {
  const FromCardPayment({required this.transferGroupId, required this.fromAccountName});

  factory FromCardPayment.fromJson(JsonMap json) => FromCardPayment(
    transferGroupId: json.string('transferGroupId'),
    fromAccountName: json.stringOrNull('fromAccountName'),
  );

  final String transferGroupId;
  final String? fromAccountName;
}

/// One payment, with the split as it was recorded and how the row got here.
final class DebtPayment {
  const DebtPayment({
    required this.id,
    required this.paidDate,
    required this.currency,
    required this.amount,
    required this.interest,
    required this.principal,
    required this.balanceAfter,
    required this.provenance,
    this.paidFromAccountId,
    this.note,
    this.plannedExtraId,
    this.plannedExtraPart,
    this.fromCardPayment,
    this.recordedTransaction = false,
  });

  factory DebtPayment.fromJson(JsonMap json) => DebtPayment(
    id: json.string('id'),
    paidDate: CalendarDate.parse(json.string('paidDate')),
    currency: json.string('currency'),
    amount: json.amount('amount'),
    interest: json.amount('interest'),
    principal: json.amount('principal'),
    balanceAfter: json.amount('balanceAfter'),
    provenance: json.string('provenance'),
    paidFromAccountId: json.stringOrNull('paidFromAccountId'),
    // Absent from a server a release behind (#88): nothing was recorded then.
    recordedTransaction: json.booleanOr('recordedTransaction', fallback: false),
    note: json.stringOrNull('note'),
    plannedExtraId: json.stringOrNull('plannedExtraId'),
    plannedExtraPart: json.amountOrNull('plannedExtraPart'),
    fromCardPayment: json.objectOrNull('fromCardPayment') == null
        ? null
        : FromCardPayment.fromJson(json.object('fromCardPayment')),
  );

  /// Set when a card payment logged this one (#66, ADR-0058): it is the card payment's, so it is
  /// undone there and the server refuses to edit or delete it (`409 debt-payment-from-card`).
  /// Absent from a server a release behind.
  final FromCardPayment? fromCardPayment;

  /// The planned extra this payment counts toward, and how much of it does (ADR-0057). Both or
  /// neither; absent from a server a release behind.
  final String? plannedExtraId;
  final String? plannedExtraPart;

  final String id;
  final CalendarDate paidDate;
  final String currency;
  final String amount;
  final String interest;
  final String principal;
  final String balanceAfter;
  final String provenance;

  /// Where the money left — **not** where the debt is held. Nothing is written to it.
  final String? paidFromAccountId;

  /// This payment also wrote the money-out transaction in [paidFromAccountId] (#88): deleting it
  /// takes the transaction with it.
  final bool recordedTransaction;
  final String? note;

  Money money(String wire) => Money.fromWire(wire, currency);
}

/// One page of a debt's history, in **the server's order**: two rows can share a date and only the
/// server knows which came first.
final class DebtPaymentPage {
  const DebtPaymentPage({required this.content, required this.totalElements});

  factory DebtPaymentPage.fromJson(JsonMap json) => DebtPaymentPage(
    content: [for (final p in json.objects('content')) DebtPayment.fromJson(p)],
    totalElements: json.integer('totalElements'),
  );

  final List<DebtPayment> content;
  final int totalElements;
}

/// What logging an amount **would** record — the server's split, through the same code as logging.
/// Read strictly: a body merely shaped like JSON is no preview at all.
final class PaymentPreview {
  const PaymentPreview({
    required this.currency,
    required this.interest,
    required this.principal,
    required this.balanceAfter,
    this.monthInterest,
    this.interestMonth,
    this.billDatesDue = const [],
    this.paidByItsBill,
    this.possibleDueDate,
    this.billDatesNear = const [],
  });

  factory PaymentPreview.fromJson(JsonMap json) => PaymentPreview(
    currency: json.string('currency'),
    interest: json.amount('interest'),
    principal: json.amount('principal'),
    balanceAfter: json.amount('balanceAfter'),
    monthInterest: json.stringOrNull('monthInterest'),
    interestMonth: json.monthOrNull('interestMonth'),
    billDatesDue: json['billDatesDue'] == null
        ? const []
        : [for (final day in json.strings('billDatesDue')) CalendarDate.parse(day)],
    // Absent from a server a release behind (0.8.3).
    billDatesNear: json['billDatesNear'] == null
        ? const []
        : [for (final day in json.strings('billDatesNear')) CalendarDate.parse(day)],
    // Absent from a server a release behind (#176).
    possibleDueDate: switch (json.stringOrNull('possibleDueDate')) {
      final String due => CalendarDate.parse(due),
      null => null,
    },
    paidByItsBill: switch (json.objectOrNull('paidByItsBill')) {
      final JsonMap paid => PaidByItsBill(
        amount: paid.amount('amount'),
        paidDate: CalendarDate.parse(paid.string('paidDate')),
        // Absent from a server a release behind.
        dueDate: switch (paid.stringOrNull('dueDate')) {
          final String due => CalendarDate.parse(due),
          null => null,
        },
      ),
      null => null,
    },
  );

  /// What the debt's bill already recorded in the payment's month (#176): the sheet says so, and
  /// sends `confirmSecondPayment` only when the person says this is another payment. Null when
  /// there is none, and from an older server.
  final PaidByItsBill? paidByItsBill;

  /// The debt's bill dates still due in the payment's month (#176): one is answered by a payment
  /// that moves money; with more, the sheet asks which. Empty from an older server.
  final List<CalendarDate> billDatesDue;

  /// The next bill date this payment may pay when it is near none (#176): the sheet asks "Is this
  /// the {date} payment?", and Yes sends it as `billDueDate`. Null otherwise.
  final CalendarDate? possibleDueDate;

  /// The bill dates still open near the payment when two or more are (0.8.3), nearest first: the
  /// payment's bill date is decided once, as it is logged, so the sheet asks "Which bill date is
  /// this for?" and sends the answer as `billDueDate`. Empty from an older server.
  final List<CalendarDate> billDatesNear;

  final String currency;
  final String interest;
  final String principal;
  final String balanceAfter;

  /// Why the interest is what it is — interest is charged once per debt per month (ADR-0043).
  /// `CARRIED`: the first payment dated in [interestMonth], so it carries that month's interest.
  /// `ALREADY_CARRIED`: an earlier payment did, so this one is all principal. `NONE`, or absent
  /// from an older server: nothing to say. The server decides; the phone only words it.
  final String? monthInterest;

  /// `YYYY-MM`: the month that decision was taken for.
  final String? interestMonth;

  Money money(String wire) => Money.fromWire(wire, currency);
}

/// A payment a debt's bill already recorded in a month (#176).
final class PaidByItsBill {
  const PaidByItsBill({required this.amount, required this.paidDate, this.dueDate});

  final String amount;
  final CalendarDate paidDate;

  /// The bill date it paid (#176): the sheet names it. Null from an older server.
  final CalendarDate? dueDate;
}

/// One debt's place in the ladder, and what the plan allocates it.
final class Rung {
  const Rung({
    required this.rung,
    required this.debtId,
    required this.minimum,
    required this.extra,
    required this.monthlyAmount,
    this.payoffMonth,
    this.name = '',
    this.type,
    this.noRollOver = false,
    this.rollOver,
  });

  factory Rung.fromJson(JsonMap json) => Rung(
    rung: json.integer('rung'),
    debtId: json.string('debtId'),
    name: json.stringOrNull('name') ?? '',
    minimum: json.amount('minimum'),
    extra: json.amount('extra'),
    monthlyAmount: json.amount('monthlyAmount'),
    payoffMonth: json.monthOrNull('payoffMonth'),
    type: json.stringOrNull('type'),
    noRollOver: json.booleanOr('noRollOver', fallback: false),
    rollOver: switch (json.objectOrNull('rollOver')) {
      final JsonMap rollOver => RollOver.fromJson(rollOver),
      null => null,
    },
  );

  final int rung;
  final String debtId;
  final String name;

  /// The debt's type; absent from an older server.
  final String? type;

  /// The household rolls nothing onto this debt.
  final bool noRollOver;

  /// When the plan's money starts rolling onto it.
  final RollOver? rollOver;
  final String minimum;

  /// **Negative** where a rung owes less than its minimum and clears at once (ADR-0036).
  final String extra;

  /// `minimum + extra`, by the server: the figure the household acts on.
  final String monthlyAmount;
  final String? payoffMonth;
}

/// One strategy's answer. Both named strategies are projected whichever is selected.
final class StrategyProjection {
  const StrategyProjection({
    required this.strategy,
    required this.rungs,
    required this.series,
    required this.seriesMonthStride,
    this.debtFreeMonth,
    this.firstWinMonth,
    this.totalInterest,
    this.reason,
    this.returned,
  });

  factory StrategyProjection.fromJson(JsonMap json) => StrategyProjection(
    strategy: json.string('strategy'),
    debtFreeMonth: json.monthOrNull('debtFreeMonth'),
    firstWinMonth: json.monthOrNull('firstWinMonth'),
    totalInterest: json.amountOrNull('totalInterest'),
    reason: json.stringOrNull('reason'),
    rungs: [for (final r in json.objects('rungs')) Rung.fromJson(r)],
    series: _series(json, 'series'),
    seriesMonthStride: json.integer('seriesMonthStride'),
    returned: switch (json.objectOrNull('returned')) {
      final JsonMap returned => Returned.fromJson(returned),
      null => null,
    },
  );

  /// From when the plan no longer needs part of its money: every debt left refuses roll-over.
  final Returned? returned;

  final String strategy;
  final String? debtFreeMonth;
  final String? firstWinMonth;
  final String? totalInterest;
  final String? reason;
  final List<Rung> rungs;
  final List<SeriesPoint> series;
  final int seriesMonthStride;
}

/// One currency's ladder: an extra exists in one currency and cannot be allocated in another
/// without a rate the instance may not have (ADR-0022), so any other currency is projected at its
/// minimums. `surplus` is the extra this group allocates.
final class CurrencyGroup {
  const CurrencyGroup({
    required this.currency,
    required this.planCurrency,
    required this.monthlyAmount,
    required this.minimums,
    required this.surplus,
    required this.owed,
    required this.selected,
    required this.avalanche,
    required this.snowball,
    this.minimumsOnly,
    this.monthsSavedByExtra,
    this.interestSavedByExtra,
    this.interestSaved,
    this.beforeAfter,
  });

  factory CurrencyGroup.fromJson(JsonMap json) => CurrencyGroup(
    currency: json.string('currency'),
    planCurrency: json.boolean('planCurrency'),
    monthlyAmount: json.amount('monthlyAmount'),
    minimums: json.amount('minimums'),
    surplus: json.amount('surplus'),
    owed: json.amount('owed'),
    selected: StrategyProjection.fromJson(json.object('selected')),
    avalanche: StrategyProjection.fromJson(json.object('avalanche')),
    snowball: StrategyProjection.fromJson(json.object('snowball')),
    minimumsOnly: switch (json.objectOrNull('minimumsOnly')) {
      final JsonMap line => StrategyProjection.fromJson(line),
      null => null,
    },
    monthsSavedByExtra: json.integerOrNull('monthsSavedByExtra'),
    interestSavedByExtra: json.amountOrNull('interestSavedByExtra'),
    interestSaved: _savedOrNull(json),
    beforeAfter: _beforeAfterOrNull(json),
  );

  /// Against each debt at its own minimum, nothing rolling over; absent from an older server.
  final InterestSaved? interestSaved;
  final BeforeAfter? beforeAfter;

  final String currency;
  final bool planCurrency;
  final String monthlyAmount;
  final String minimums;
  final String surplus;
  final String owed;
  final StrategyProjection selected;
  final StrategyProjection avalanche;
  final StrategyProjection snowball;

  /// The selected order with no extra, as the server projects it — the chart's comparison line.
  /// Null when there is no extra, since it is then the plan itself.
  final StrategyProjection? minimumsOnly;

  /// How much sooner, and cheaper, the extra clears the group. Null unless both clear.
  final int? monthsSavedByExtra;
  final String? interestSavedByExtra;

  Money money(String wire) => Money.fromWire(wire, currency);
}

/// A paid-off debt whose minimum the plan keeps.
final class FreedMinimum {
  const FreedMinimum({required this.debtId, required this.name, required this.minimum});

  factory FreedMinimum.fromJson(JsonMap json) => FreedMinimum(
    debtId: json.string('debtId'),
    name: json.string('name'),
    minimum: json.amount('minimum'),
  );

  final String debtId;
  final String name;
  final String minimum;
}

/// The plan: the selection, the order, both projections and the comparison. Singular: there is
/// exactly one per household (ADR-0026).
final class Plan {
  const Plan({
    required this.strategy,
    required this.currency,
    required this.monthlyAmount,
    required this.extraAmount,
    required this.minimums,
    required this.debtCount,
    required this.mixedCurrency,
    required this.currencies,
    required this.version,
    this.freedAmount = '0',
    this.freedFrom = const [],
    this.knowsExtra = true,
    this.groups = const [],
    this.plannedExtras = const [],
  });

  /// Lenient about the extra: a server a release behind sends none, and its `monthlyAmount` is the
  /// whole plan. The plan still shows; [knowsExtra] is false, so nothing offers to set an extra
  /// that server would not store.
  factory Plan.fromJson(JsonMap json) {
    final knowsExtra = json['extraAmount'] != null;
    return Plan(
      strategy: json.string('strategy'),
      currency: json.string('currency'),
      monthlyAmount: json.amount('monthlyAmount'),
      extraAmount: json.amount(knowsExtra ? 'extraAmount' : 'monthlyAmount'),
      minimums: json.amount('minimums'),
      freedAmount: json.amountOrNull('freedAmount') ?? '0',
      freedFrom: [
        if (json['freedFrom'] != null)
          for (final freed in json.objects('freedFrom')) FreedMinimum.fromJson(freed),
      ],
      knowsExtra: knowsExtra,
      debtCount: json.integer('debtCount'),
      mixedCurrency: json.boolean('mixedCurrency'),
      currencies: [for (final g in json.objects('currencies')) CurrencyGroup.fromJson(g)],
      version: json.integer('version'),
      groups: [
        if (json['groups'] != null)
          for (final g in json.objects('groups')) TypeGroup.fromJson(g),
      ],
      plannedExtras: [
        if (json['plannedExtras'] != null)
          for (final row in json.objects('plannedExtras')) PlannedExtra.fromJson(row),
      ],
    );
  }

  /// Planned extras for this month and later, nearest first (ADR-0057). Empty from an older server.
  final List<PlannedExtra> plannedExtras;

  /// One per debt type, soonest cleared first. Empty from an older server.
  final List<TypeGroup> groups;

  final String strategy;
  final String currency;

  /// The minimums, the minimums paid-off debts freed, and [extraAmount], worked out by the server
  /// on every read.
  final String monthlyAmount;

  /// What the household puts towards debt each month on top of its minimums.
  final String extraAmount;
  final String minimums;

  /// The minimums of the debts the plan has paid off, kept in it and rolling down (ADR-0046).
  final String freedAmount;

  /// The debts [freedAmount] came from.
  final List<FreedMinimum> freedFrom;

  /// False from a server that predates the extra: it would ignore one sent to it.
  final bool knowsExtra;
  final int debtCount;
  final bool mixedCurrency;

  /// One per currency, the household's base currency first.
  final List<CurrencyGroup> currencies;
  final int version;

  /// The base currency's group, or the first.
  CurrencyGroup? get planGroup {
    for (final g in currencies) {
      if (g.planCurrency) return g;
    }
    return currencies.isEmpty ? null : currencies.first;
  }
}

/// A percentage from the wire (`22.900`), checked at the boundary and kept as the string.
String? _rateOrNull(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  if (value != null && !RegExp(r'^-?[0-9]{1,15}(\.[0-9]{1,6})?$').hasMatch(value)) {
    throw UnexpectedJson('$key is not a rate');
  }
  return value;
}
