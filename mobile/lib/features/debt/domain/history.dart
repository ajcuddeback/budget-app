import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart' show sameAmount;
import 'package:budget_owl/shared/figures.dart';

/// The shapes `GET /api/debt-plan/history` and a debt's kept balances send (debt-plan.md, "Actual
/// progress and the Today line", #73). **Every amount is a string** and stays one: nothing here
/// parses a figure, and the only thing that ever becomes a number is the chart's own plotting
/// (ADR-0006). Every day is an ISO date, kept as the server's string.

/// The span the history is asked for: its wire value is the `range` query parameter. The web's
/// `PLAN_HISTORY_RANGES`; the server refuses anything else with a `400`.
enum PlanHistoryRange {
  oneYear('1y'),
  all('all');

  PlanHistoryRange(this.wire);

  final String wire;
}

/// One day of the Actual line. The last point is today, live.
final class PlanHistoryPoint {
  const PlanHistoryPoint({required this.day, required this.balance});

  factory PlanHistoryPoint.fromJson(JsonMap json) =>
      PlanHistoryPoint(day: _day(json, 'day'), balance: json.amount('balance'));

  /// `YYYY-MM-DD`, in the instance time zone.
  final String day;
  final String balance;
}

/// What a milestone marks. A kind a newer server adds is [other] and is worded as a plain change.
enum PlanMilestoneKind {
  paidOff,
  planChanged,
  other;

  static PlanMilestoneKind parse(String wire) => switch (wire) {
    'PAID_OFF' => paidOff,
    'PLAN_CHANGED' => planChanged,
    _ => other,
  };
}

/// A small mark on the timeline: a debt paid off, or a change to the plan. A `PLAN_CHANGED` carries
/// the plan after the change and before it — **no extra**, because a snapshot does not store it.
final class PlanMilestone {
  const PlanMilestone({
    required this.day,
    required this.kind,
    this.debtName,
    this.strategy,
    this.monthlyAmount,
    this.previousStrategy,
    this.previousMonthlyAmount,
  });

  factory PlanMilestone.fromJson(JsonMap json) => PlanMilestone(
    day: _day(json, 'day'),
    kind: PlanMilestoneKind.parse(json.string('kind')),
    debtName: json.stringOrNull('debtName'),
    strategy: json.stringOrNull('strategy'),
    monthlyAmount: json.amountOrNull('monthlyAmount'),
    previousStrategy: json.stringOrNull('previousStrategy'),
    previousMonthlyAmount: json.amountOrNull('previousMonthlyAmount'),
  );

  final String day;
  final PlanMilestoneKind kind;

  /// A paid-off milestone names its debt.
  final String? debtName;
  final String? strategy;
  final String? monthlyAmount;
  final String? previousStrategy;
  final String? previousMonthlyAmount;
}

/// What was paid towards the plan's debts in one month that has passed.
final class PlanMonthPaid {
  const PlanMonthPaid({required this.month, required this.paid, this.plannedExtra});

  factory PlanMonthPaid.fromJson(JsonMap json) => PlanMonthPaid(
    month: json.month('month'),
    paid: json.amount('paid'),
    plannedExtra: json.amountOrNull('plannedExtra'),
  );

  /// `YYYY-MM`.
  final String month;
  final String paid;

  /// Of [paid], the parts of payments linked to planned extras (#68). Null with none.
  final String? plannedExtra;

  /// *"of which planned extra"* is said only when it is there and not zero.
  bool get hasPlannedExtra => plannedExtra != null && !sameAmount(plannedExtra!, '0');
}

/// What sets where the line starts: the plan's first save, or a debt's first known balance.
final class PlanStart {
  const PlanStart({required this.part, required this.name});

  factory PlanStart.fromJson(JsonMap json) =>
      PlanStart(part: json.string('part'), name: json.stringOrNull('name'));

  /// `PLAN` or `DEBT`.
  final String part;
  final String? name;

  bool get isDebt => part == 'DEBT' && name != null && name!.isNotEmpty;
}

/// `GET /api/debt-plan/history?range=`.
final class PlanHistory {
  const PlanHistory({
    required this.currency,
    required this.startsOn,
    required this.startsWith,
    required this.points,
    required this.milestones,
    required this.paidByMonth,
  });

  factory PlanHistory.fromJson(JsonMap json) => PlanHistory(
    currency: json.string('currency'),
    startsOn: _dayOrNull(json, 'startsOn'),
    startsWith: json.objectOrNull('startsWith') == null
        ? null
        : PlanStart.fromJson(json.object('startsWith')),
    points: [for (final p in json.objects('points')) PlanHistoryPoint.fromJson(p)],
    milestones: [for (final m in json.objects('milestones')) PlanMilestone.fromJson(m)],
    paidByMonth: [for (final m in json.objects('paidByMonth')) PlanMonthPaid.fromJson(m)],
  );

  final String currency;

  /// The first day of the Actual line, or null when there is no plan history yet.
  final String? startsOn;
  final PlanStart? startsWith;

  /// Oldest first. A day before the start is absent, not zero.
  final List<PlanHistoryPoint> points;
  final List<PlanMilestone> milestones;

  /// Passed months, oldest first.
  final List<PlanMonthPaid> paidByMonth;

  /// The Actual line is drawn from two points; with fewer there is no line.
  bool get hasActualLine => startsOn != null && points.length >= 2;
}

/// One balance kept for a debt. [removable] is true for every one but the current balance (#74;
/// an older server marks old statements only): it is the server's word, never matched against
/// [source] for permission.
final class KeptBalance {
  const KeptBalance({
    required this.id,
    required this.date,
    required this.balance,
    required this.source,
    required this.removable,
  });

  factory KeptBalance.fromJson(JsonMap json) => KeptBalance(
    id: json.string('id'),
    date: _day(json, 'date'),
    balance: json.amount('balance'),
    source: json.string('source'),
    removable: json.boolean('removable'),
  );

  final String id;

  /// `YYYY-MM-DD`.
  final String date;
  final String balance;
  final String source;
  final bool removable;

  bool get isOldStatement => source == 'PAST_STATEMENT';
}

/// `GET /api/debts/{id}/balances`: newest date first.
final class KeptBalancePage {
  const KeptBalancePage({required this.content, required this.totalElements});

  factory KeptBalancePage.fromJson(JsonMap json) => KeptBalancePage(
    content: [for (final b in json.objects('content')) KeptBalance.fromJson(b)],
    totalElements: json.integer('totalElements'),
  );

  final List<KeptBalance> content;
  final int totalElements;

  /// Some are a page away: the card says so rather than imply the list is whole.
  bool get hasMore => totalElements > content.length;
}

String _day(JsonMap json, String key) {
  final value = _dayOrNull(json, key);
  if (value == null) throw UnexpectedJson('$key is not a day');
  return value;
}

String? _dayOrNull(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  if (value == null) return null;
  try {
    CalendarDate.parse(value);
  } on FormatException {
    throw UnexpectedJson('$key is not a day');
  }
  return value;
}
