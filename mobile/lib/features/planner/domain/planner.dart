import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart' show sameAmount;
import 'package:budget_owl/features/bills/domain/bill.dart' show Schedule;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/year_month.dart';

/// The Planner's wire shapes (planner.md, API). Every amount is the server's string, checked by the
/// strict lexer at the boundary and never parsed to a `double` (ADR-0006). Every difference is the
/// server's: nothing on the phone adds or subtracts money (ADR-0061).

/// 10 scenarios and 100 changes, mirrored from the web so the screen says so before the server does.
const int maxScenarios = 10;
const int maxChanges = 100;

/// This month and the 24 after it.
const int monthsAhead = 24;

enum ChangeKind {
  add('ADD'),
  edit('EDIT'),
  remove('REMOVE');

  ChangeKind(this.wire);

  final String wire;

  static ChangeKind parse(String wire) => values.firstWhere(
    (k) => k.wire == wire,
    orElse: () => throw const UnexpectedJson('unknown change kind'),
  );
}

enum TargetType {
  bill('BILL'),
  income('INCOME'),
  envelope('ENVELOPE'),
  debtPlan('DEBT_PLAN'),

  /// A goal's monthly set-aside from a month on; edit only (#136).
  goal('GOAL');

  TargetType(this.wire);

  final String wire;

  static TargetType parse(String wire) => values.firstWhere(
    (t) => t.wire == wire,
    orElse: () => throw const UnexpectedJson('unknown target type'),
  );

  /// The type a wire string names, or null for one a newer server invents.
  static TargetType? tryParse(String? wire) {
    for (final t in values) {
      if (t.wire == wire) return t;
    }
    return null;
  }
}

/// `targetChanged` still applies; `targetGone` and `unreadable` are skipped and shown. A status a
/// newer server invents reads as `unreadable`: shown, never applied.
enum ChangeStatus {
  applies('APPLIES'),
  targetChanged('TARGET_CHANGED'),
  targetGone('TARGET_GONE'),
  unreadable('UNREADABLE');

  ChangeStatus(this.wire);

  final String wire;

  static ChangeStatus parse(String wire) =>
      values.firstWhere((s) => s.wire == wire, orElse: () => unreadable);

  bool get canApply => this == applies || this == targetChanged;
}

enum LineMark {
  added('ADDED'),
  edited('EDITED'),
  removed('REMOVED'),
  stale('STALE');

  LineMark(this.wire);

  final String wire;

  /// A mark a newer server invents reads as no mark: the line still shows its two amounts.
  static LineMark? parse(String? wire) {
    for (final m in values) {
      if (m.wire == wire) return m;
    }
    return null;
  }
}

/// What a change sets. Only the fields its kind uses are present; a field a newer server adds is
/// ignored here and kept on the server.
final class ChangePayload {
  const ChangePayload({
    this.name,
    this.expectedAmount,
    this.amount,
    this.extraAmount,
    this.schedule,
    this.startDate,
    this.effectiveFrom,
    this.endDate,
    this.month,
    this.fromPeriod,
    this.monthlyAmount,
  });

  factory ChangePayload.fromJson(JsonMap json) => ChangePayload(
    name: json.stringOrNull('name'),
    expectedAmount: json.amountOrNull('expectedAmount'),
    amount: json.amountOrNull('amount'),
    extraAmount: json.amountOrNull('extraAmount'),
    schedule: json.objectOrNull('schedule') == null
        ? null
        : Schedule.fromJson(json.object('schedule')),
    startDate: json.stringOrNull('startDate'),
    effectiveFrom: json.stringOrNull('effectiveFrom'),
    endDate: json.stringOrNull('endDate'),
    month: json.monthOrNull('month'),
    fromPeriod: json.monthOrNull('fromPeriod'),
    monthlyAmount: json.amountOrNull('monthlyAmount'),
  );

  final String? name;

  /// A bill's amount.
  final String? expectedAmount;

  /// An income source's or an envelope's amount.
  final String? amount;

  /// The debt plan's extra on top of the minimums.
  final String? extraAmount;
  final Schedule? schedule;
  final String? startDate;

  /// An income edit's amount takes effect from this date.
  final String? effectiveFrom;

  /// Retiring an income source: its last pay date.
  final String? endDate;

  /// An added envelope's month, `YYYY-MM`.
  final String? month;

  /// A goal's plan changes from this month on, `YYYY-MM` (#136).
  final String? fromPeriod;

  /// A goal's monthly set-aside from [fromPeriod]; zero pauses it.
  final String? monthlyAmount;

  /// The amount a payload sets, whichever field its target keeps it in.
  String? get anyAmount => expectedAmount ?? amount ?? extraAmount ?? monthlyAmount;
}

/// The debt a removed bill pays: its minimum goes too in the scenario, and stays in the real
/// budget (#135). Absent from an older server's answer.
final class DebtRemoved {
  const DebtRemoved({required this.debtId, required this.debtName});

  factory DebtRemoved.fromJson(JsonMap json) =>
      DebtRemoved(debtId: json.string('debtId'), debtName: json.string('debtName'));

  static DebtRemoved? maybe(JsonMap json) {
    final raw = json.objectOrNull('debtRemoved');
    return raw == null ? null : DebtRemoved.fromJson(raw);
  }

  final String debtId;
  final String debtName;
}

final class ScenarioChange {
  const ScenarioChange({
    required this.id,
    required this.seq,
    required this.kind,
    required this.targetType,
    required this.status,
    required this.payload,
    this.targetId,
    this.targetName,
    this.debtRemoved,
  });

  factory ScenarioChange.fromJson(JsonMap json) => ScenarioChange(
    id: json.string('id'),
    seq: json.integer('seq'),
    kind: ChangeKind.parse(json.string('kind')),
    targetType: TargetType.parse(json.string('targetType')),
    targetId: json.stringOrNull('targetId'),
    targetName: json.stringOrNull('targetName'),
    status: ChangeStatus.parse(json.string('status')),
    payload: json.objectOrNull('payload') == null
        ? const ChangePayload()
        : ChangePayload.fromJson(json.object('payload')),
    debtRemoved: DebtRemoved.maybe(json),
  );

  /// A change of a kind of target this build does not know (a newer server's) is left out of a
  /// list rather than failing the whole screen.
  static ScenarioChange? tryFromJson(JsonMap json) =>
      TargetType.tryParse(json.stringOrNull('targetType')) == null
      ? null
      : ScenarioChange.fromJson(json);

  final String id;
  final int seq;
  final ChangeKind kind;
  final TargetType targetType;
  final String? targetId;
  final String? targetName;
  final ChangeStatus status;
  final ChangePayload payload;

  /// On the removal of a bill that pays a debt: that debt's minimum goes too, in the scenario only.
  final DebtRemoved? debtRemoved;

  /// An edit or a removal carries the real item's version; an add carries none.
  bool get needsVersion => kind != ChangeKind.add;

  /// What the change is about, in words: the stored name, else the one the payload sets.
  String get subject => targetName ?? payload.name ?? '';
}

final class Scenario {
  const Scenario({
    required this.id,
    required this.name,
    required this.changeCount,
    required this.needsLookCount,
    required this.version,
    this.changes = const [],
    this.createdBy,
  });

  factory Scenario.fromJson(JsonMap json) => Scenario(
    id: json.string('id'),
    name: json.string('name'),
    createdBy: json.stringOrNull('createdBy'),
    changeCount: json.integer('changeCount'),
    needsLookCount: json.integer('needsLookCount'),
    version: json.integer('version'),
    // Empty in a list.
    changes: json['changes'] == null
        ? const []
        : [for (final c in json.objects('changes')) ?ScenarioChange.tryFromJson(c)],
  );

  final String id;
  final String name;
  final int changeCount;
  final int needsLookCount;
  final int version;
  final List<ScenarioChange> changes;

  /// The user id of the member who made it; the list names them (planner.md, Redesign (A)).
  final String? createdBy;
}

final class ScenarioPage {
  const ScenarioPage({required this.content});

  factory ScenarioPage.fromJson(JsonMap json) =>
      ScenarioPage(content: [for (final s in json.objects('content')) Scenario.fromJson(s)]);

  final List<Scenario> content;
}

/// One side of the month: income, the committed total and its four parts, and What's left.
final class Figures {
  const Figures({
    required this.income,
    required this.billsExcludingDebts,
    required this.envelopesAllocated,
    required this.debtPayments,
    required this.goalsSetAside,
    required this.committed,
    required this.left,
    this.overPlan,
    this.notInPlan,
  });

  factory Figures.fromJson(JsonMap json) => Figures(
    income: json.amount('income'),
    billsExcludingDebts: json.amount('billsExcludingDebts'),
    envelopesAllocated: json.amount('envelopesAllocated'),
    debtPayments: json.amount('debtPayments'),
    goalsSetAside: json.amount('goalsSetAside'),
    committed: json.amount('committed'),
    left: json.amount('left'),
    // ADR-0064 (#108): absent from an older server.
    overPlan: json.amountOrNull('overPlan'),
    notInPlan: json.amountOrNull('notInPlan'),
  );

  final String? overPlan;
  final String? notInPlan;
  final String income;
  final String billsExcludingDebts;
  final String envelopesAllocated;
  final String debtPayments;
  final String goalsSetAside;
  final String committed;
  final String left;
}

/// One bill, income source or envelope in the chosen month. Null on a side where it is not.
final class ComparisonLine {
  const ComparisonLine({
    required this.id,
    required this.name,
    this.real,
    this.scenario,
    this.mark,
    this.debtRemoved,
    this.pausedFrom,
    this.needsLook = false,
    this.startsLater,
  });

  factory ComparisonLine.fromJson(JsonMap json) => ComparisonLine(
    id: json.string('id'),
    name: json.string('name'),
    real: json.amountOrNull('real'),
    scenario: json.amountOrNull('scenario'),
    mark: LineMark.parse(json.stringOrNull('mark')),
    debtRemoved: DebtRemoved.maybe(json),
    pausedFrom: json.monthOrNull('pausedFrom'),
    needsLook: json.booleanOr('needsLook', fallback: false),
  );

  final String id;
  final String name;
  final String? real;
  final String? scenario;
  final LineMark? mark;

  /// On a removed bill that pays a debt: that debt's minimum goes too, in the scenario only.
  final DebtRemoved? debtRemoved;

  /// On a goal the scenario pauses (a monthly amount of zero): the month it is paused from, `YYYY-MM`.
  final String? pausedFrom;

  /// The line's change no longer applies as written, so it says *Needs a look* as the Changes list
  /// does (#91). False from a server older than that.
  final bool needsLook;

  /// Worked out on the phone from the scenario's changes, never sent: on a goal whose change starts
  /// after the month shown, that change, so the line can say when it starts.
  final GoalChangeAhead? startsLater;

  ComparisonLine withStartsLater(GoalChangeAhead? ahead) => ComparisonLine(
    id: id,
    name: name,
    real: real,
    scenario: scenario,
    mark: mark,
    debtRemoved: debtRemoved,
    pausedFrom: pausedFrom,
    needsLook: needsLook,
    startsLater: ahead,
  );
}

/// A goal change that starts after the month shown (#136): the line shows the same real and
/// scenario amount until then.
final class GoalChangeAhead {
  const GoalChangeAhead({required this.fromPeriod, required this.monthlyAmount});

  final String fromPeriod;
  final String monthlyAmount;

  bool get pauses => sameAmount(monthlyAmount, '0');
}

/// The goal changes that start after [month], by goal id. A pause already in force is the line's own
/// `pausedFrom`, so the caller leaves those lines alone.
Map<String, GoalChangeAhead> goalChangesAfter(List<ScenarioChange> changes, YearMonth month) {
  final later = <String, GoalChangeAhead>{};
  for (final change in changes) {
    final from = YearMonth.tryParse(change.payload.fromPeriod);
    final amount = change.payload.monthlyAmount;
    final id = change.targetId;
    if (change.targetType == TargetType.goal &&
        change.kind == ChangeKind.edit &&
        id != null &&
        amount != null &&
        from != null &&
        from > month) {
      later[id] = GoalChangeAhead(fromPeriod: from.wire, monthlyAmount: amount);
    }
  }
  return later;
}

final class DebtPlanLine {
  const DebtPlanLine({this.real, this.scenario, this.mark, this.needsLook = false});

  factory DebtPlanLine.fromJson(JsonMap json) => DebtPlanLine(
    real: json.amountOrNull('real'),
    scenario: json.amountOrNull('scenario'),
    mark: LineMark.parse(json.stringOrNull('mark')),
    needsLook: json.booleanOr('needsLook', fallback: false),
  );

  final String? real;
  final String? scenario;
  final LineMark? mark;

  /// As on [ComparisonLine.needsLook].
  final bool needsLook;
}

final class Comparison {
  const Comparison({
    required this.month,
    required this.currency,
    required this.real,
    required this.scenario,
    required this.difference,
    required this.bills,
    required this.income,
    required this.envelopes,
    required this.debtPlanExtra,
    required this.changes,
    this.goals = const [],
    this.noteCode,
  });

  factory Comparison.fromJson(JsonMap json) => Comparison(
    month: json.month('month'),
    currency: json.string('currency'),
    real: Figures.fromJson(json.object('real')),
    scenario: Figures.fromJson(json.object('scenario')),
    difference: Figures.fromJson(json.object('difference')),
    bills: [for (final l in json.objects('bills')) ComparisonLine.fromJson(l)],
    income: [for (final l in json.objects('income')) ComparisonLine.fromJson(l)],
    envelopes: [for (final l in json.objects('envelopes')) ComparisonLine.fromJson(l)],
    debtPlanExtra: DebtPlanLine.fromJson(json.object('debtPlanExtra')),
    changes: [for (final c in json.objects('changes')) ?ScenarioChange.tryFromJson(c)],
    // Absent from a server before #136.
    goals: json['goals'] == null
        ? const []
        : [for (final l in json.objects('goals')) ComparisonLine.fromJson(l)],
    // The client words the note from its code (ADR-0023); the server's message is never shown.
    noteCode: json.objectOrNull('note')?.stringOrNull('code'),
  );

  /// `YYYY-MM`.
  final String month;
  final String currency;
  final Figures real;
  final Figures scenario;

  /// Scenario less real, worked out by the server.
  final Figures difference;
  final List<ComparisonLine> bills;
  final List<ComparisonLine> income;
  final List<ComparisonLine> envelopes;
  final DebtPlanLine debtPlanExtra;

  /// Each unarchived goal's set-aside for the month (#136).
  final List<ComparisonLine> goals;
  final List<ScenarioChange> changes;
  final String? noteCode;
}

/// One month of the run: each side's figures and scenario less real, all from the server.
final class RunMonth {
  const RunMonth({
    required this.month,
    required this.real,
    required this.scenario,
    required this.difference,
  });

  factory RunMonth.fromJson(JsonMap json) => RunMonth(
    month: json.month('month'),
    real: Figures.fromJson(json.object('real')),
    scenario: Figures.fromJson(json.object('scenario')),
    difference: Figures.fromJson(json.object('difference')),
  );

  /// `YYYY-MM`.
  final String month;
  final Figures real;
  final Figures scenario;
  final Figures difference;
}

/// The next 12 months, real beside scenario (#86).
final class ComparisonRun {
  const ComparisonRun({
    required this.currency,
    required this.months,
    this.realDebtFree,
    this.scenarioDebtFree,
  });

  factory ComparisonRun.fromJson(JsonMap json) => ComparisonRun(
    currency: json.string('currency'),
    months: [for (final m in json.objects('months')) RunMonth.fromJson(m)],
    realDebtFree: json.stringOrNull('realDebtFree'),
    scenarioDebtFree: json.stringOrNull('scenarioDebtFree'),
  );

  final String currency;

  /// Next month first.
  final List<RunMonth> months;

  /// `YYYY-MM`, when each side clears its last debt; null when one never clears or there is none.
  final String? realDebtFree;
  final String? scenarioDebtFree;
}

/// The real item a change is about, as an edit's form and the apply confirmation read it. Only
/// what a scenario can express: the real model's other fields are never read.
final class RealItem {
  const RealItem({
    required this.name,
    required this.amount,
    required this.version,
    this.schedule,
    this.startDate,
    this.endDate,
    this.period,
  });

  /// A bill (`expectedAmount`), an income source (`amount`) or an envelope (`amount`).
  factory RealItem.fromJson(TargetType type, JsonMap json) => RealItem(
    name: json.string('name'),
    amount: json.amount(type == TargetType.bill ? 'expectedAmount' : 'amount'),
    schedule: json.objectOrNull('schedule') == null
        ? null
        : Schedule.fromJson(json.object('schedule')),
    startDate: json.stringOrNull('startDate'),
    // A bill's last day (#85); absent from income, an envelope and a server a release behind.
    endDate: type == TargetType.bill ? json.stringOrNull('endDate') : null,
    version: json.integer('version'),
  );

  /// The debt plan: no name, and the extra in `extraAmount` (`monthlyAmount` on an older server).
  factory RealItem.fromPlan(JsonMap json) => RealItem(
    name: '',
    amount: json.amount(json['extraAmount'] != null ? 'extraAmount' : 'monthlyAmount'),
    version: json.integer('version'),
  );

  /// A goal: its name and version, and the amount its plan has in force in [period] (the month
  /// the change starts from), picked from the plan's steps.
  factory RealItem.fromGoal(JsonMap goal, String amount, String period) => RealItem(
    name: goal.string('name'),
    amount: amount,
    version: goal.integer('version'),
    period: period,
  );

  final String name;
  final String amount;
  final Schedule? schedule;
  final String? startDate;

  /// A bill's "Ends on", `YYYY-MM-DD`, or null (#85).
  final String? endDate;
  final int version;

  /// A goal's plan: the month the amount is read for, `YYYY-MM`.
  final String? period;
}

/// Which way a server-computed difference points, read from its sign. String inspection: any
/// non-zero digit makes it a real difference.
enum Direction { more, less, same }

Direction directionOf(String difference) {
  if (!RegExp('[1-9]').hasMatch(difference)) return Direction.same;
  return difference.trim().startsWith('-') ? Direction.less : Direction.more;
}

/// The magnitude of a signed amount string, for "$120.00 more left".
String magnitudeOfDifference(String difference) =>
    difference.trim().replaceFirst(RegExp('^[-+]'), '');

/// Whether a figure is below zero, for the accent text colour on a negative What's left.
bool isNegativeFigure(String wire) => isNegativeWire(wire);
