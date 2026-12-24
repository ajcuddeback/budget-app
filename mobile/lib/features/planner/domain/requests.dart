import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart' show sameAmount;
import 'package:budget_owl/features/bills/domain/bill.dart' show Schedule, ScheduleKind;
import 'package:budget_owl/features/bills/domain/requests.dart'
    show ScheduleForm, sameSchedule, scheduleBody;
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/shared/year_month.dart';

/// The Planner's request bodies, built as the web's `planner-logic.ts` builds them.
///
/// Everything here is a pure function of its arguments and none of it computes money: an amount is
/// compared exactly and sent as the string that was typed (ADR-0006).

/// This month and the 24 after it, oldest first, as the month picker lists them.
List<YearMonth> monthOptions(YearMonth thisMonth) => [
  for (var step = 0; step <= monthsAhead; step++) thisMonth.shift(step),
];

/// The planner opens on next month: this one is mixed with what has already been paid.
YearMonth defaultMonth(YearMonth thisMonth) => thisMonth.shift(1);

/// `POST /api/scenarios`: a name, and optionally the scenario whose changes this one starts from.
Map<String, Object?> createScenarioBody(String name, {String? copyOf}) => {
  'name': name.trim(),
  'copyOf': ?copyOf,
};

/// `PATCH /api/scenarios/{id}`.
Map<String, Object?> renameBody(String name, int version) => {
  'name': name.trim(),
  'version': version,
};

/// What the change sheet holds. Every field is a string or a date, as the inputs give them back.
final class ChangeForm {
  const ChangeForm({
    this.name = '',
    this.amount = '',
    this.schedule = const ScheduleForm(),
    this.startDate,
    this.date,
    this.endDate,
    this.month,
  });

  /// A bill's "Ends on" (#85). Null for none.
  final CalendarDate? endDate;

  final String name;
  final String amount;
  final ScheduleForm schedule;
  final CalendarDate? startDate;

  /// "Amount applies from" for an income or bill amount (a bill's by the real bill's rule, #85),
  /// and "Last pay date" for retiring income.
  final CalendarDate? date;

  /// A goal's plan changes from this month on, `YYYY-MM` (#136).
  final String? month;
}

/// The payload a form makes, in the planner's shape for that kind of change.
///
/// An add sends everything. An edit sends **only what differs from the real item**, so the rest
/// keeps following the real plan (planner.md, "Fields left alone follow the real plan"). Null means
/// nothing differs: the sheet says so rather than sending an empty edit the server refuses.
Map<String, Object?>? buildPayload({
  required TargetType type,
  required ChangeKind kind,
  required ChangeForm form,
  required RealItem? real,
  required String month,
}) {
  final amount = form.amount.trim();
  final name = form.name.trim();

  if (type == TargetType.debtPlan) {
    return real != null && sameAmount(real.amount, amount) ? null : {'extraAmount': amount};
  }
  if (type == TargetType.goal) {
    // Both fields are always sent: a plan step is a month and an amount. An amount the real plan
    // already has in force that month changes nothing.
    final from = form.month;
    if (from == null) return null;
    return real != null && sameAmount(real.amount, amount) && real.period == from
        ? null
        : {'fromPeriod': from, 'monthlyAmount': amount};
  }
  if (kind == ChangeKind.remove) {
    return type == TargetType.income ? {'endDate': form.date?.iso} : <String, Object?>{};
  }
  if (type == TargetType.envelope) {
    if (kind == ChangeKind.add) return {'name': name, 'month': month, 'amount': amount};
    return real != null && sameAmount(real.amount, amount) ? null : {'amount': amount};
  }

  final amountField = type == TargetType.bill ? 'expectedAmount' : 'amount';
  final schedule = scheduleBody(form.schedule);
  // Only a repeating bill stops on a date (#85); a one-time item's date is its own end.
  final endDate = type == TargetType.bill && form.schedule.kind != ScheduleKind.oneTime
      ? form.endDate
      : null;
  if (kind == ChangeKind.add) {
    return {
      'name': name,
      amountField: amount,
      'schedule': schedule,
      if (form.startDate != null) 'startDate': form.startDate!.iso,
      if (endDate != null) 'endDate': endDate.iso,
    };
  }

  final payload = <String, Object?>{};
  if (real == null || name != real.name) payload['name'] = name;
  if (real == null || !sameAmount(real.amount, amount)) {
    payload[amountField] = amount;
    // From a date, by the real rule (ADR-0044, ADR-0056): the months before it keep theirs.
    if (form.date != null) payload['effectiveFrom'] = form.date!.iso;
  }
  final realSchedule = real?.schedule;
  if (realSchedule == null || !sameSchedule(realSchedule, schedule)) {
    payload['schedule'] = schedule;
  }
  if (form.startDate != null && form.startDate!.iso != (real?.startDate ?? '')) {
    payload['startDate'] = form.startDate!.iso;
  }
  if (endDate != null && endDate.iso != (real?.endDate ?? '')) payload['endDate'] = endDate.iso;
  return payload.isEmpty ? null : payload;
}

/// What a replacement of a bill change must say to clear a date the change had (#85): the server
/// keeps a date a replacement leaves out, so a phone a release behind never drops one, and only an
/// explicit null removes it. Returns [payload] with those nulls added.
Map<String, Object?> clearingDates(
  Map<String, Object?> payload,
  ScenarioChange? existing,
  ChangeForm form,
) {
  if (existing == null ||
      existing.kind != ChangeKind.edit ||
      existing.targetType != TargetType.bill) {
    return payload;
  }
  return {
    ...payload,
    if (existing.payload.endDate != null && form.endDate == null) 'endDate': null,
    if (existing.payload.effectiveFrom != null &&
        payload.containsKey('expectedAmount') &&
        form.date == null)
      'effectiveFrom': null,
  };
}

/// `POST /api/scenarios/{id}/changes`. The debt plan has no target id.
Map<String, Object?> createChangeBody({
  required ChangeKind kind,
  required TargetType type,
  required Map<String, Object?> payload,
  String? targetId,
}) => {
  'kind': kind.wire,
  'targetType': type.wire,
  if (type != TargetType.debtPlan && targetId != null) 'targetId': targetId,
  'payload': payload,
};

/// `PATCH /api/scenarios/{id}/changes/{changeId}`: replaces what the change sets.
Map<String, Object?> replaceChangeBody(Map<String, Object?> payload) => {'payload': payload};

/// `POST /api/scenarios/{id}/changes/{changeId}/apply`. An edit or a removal carries the live
/// version the confirmation showed, so a view that has gone stale is refused (`409`); an add
/// carries none. `today` is the phone's date.
Map<String, Object?> applyBody(ScenarioChange change, RealItem? live, CalendarDate today) => {
  if (change.needsVersion && live != null) 'targetVersion': live.version,
  'today': today.iso,
};

/// What a form for an added item starts from: what the change already sets.
RealItem addBase(ChangePayload payload) => RealItem(
  name: payload.name ?? '',
  amount: payload.anyAmount ?? '',
  schedule: payload.schedule,
  startDate: payload.startDate,
  endDate: payload.endDate,
  version: 0,
  period: payload.fromPeriod,
);

/// What a form for an edit starts from: the real item, with the change's own values over it.
RealItem editBase(RealItem real, ChangePayload? payload) {
  if (payload == null) return real;
  return RealItem(
    name: payload.name ?? real.name,
    amount: payload.anyAmount ?? real.amount,
    schedule: payload.schedule ?? real.schedule,
    startDate: payload.startDate ?? real.startDate,
    endDate: payload.endDate ?? real.endDate,
    version: real.version,
    period: payload.fromPeriod ?? real.period,
  );
}

enum PreviewField {
  name,
  amount,
  schedule,
  startDate,
  effectiveFrom,
  endDate,

  /// A bill's end date (#85), worded as its own field: income's is a last pay date.
  endsOn,
  month,
  fromPeriod,
}

/// One row of "this is what will be written": the real value, then the new one.
final class PreviewRow {
  const PreviewRow(this.field, {this.from, this.to = '', this.fromSchedule, this.toSchedule});

  final PreviewField field;

  /// Null when there is nothing real to compare to: an add, or a field not on the item.
  final String? from;
  final String to;
  final Schedule? fromSchedule;
  final Schedule? toSchedule;
}

/// The fields a change will write, real beside new. Strings only: amounts and dates stay the
/// strings they arrived as, and the sheet formats them.
List<PreviewRow> previewRows(ScenarioChange change, RealItem? live) {
  final p = change.payload;
  final amount = p.anyAmount;
  return [
    if (p.name != null) PreviewRow(PreviewField.name, from: live?.name, to: p.name!),
    if (amount != null) PreviewRow(PreviewField.amount, from: live?.amount, to: amount),
    if (p.effectiveFrom != null) PreviewRow(PreviewField.effectiveFrom, to: p.effectiveFrom!),
    if (p.schedule != null)
      PreviewRow(PreviewField.schedule, fromSchedule: live?.schedule, toSchedule: p.schedule),
    if (p.startDate != null)
      PreviewRow(PreviewField.startDate, from: live?.startDate, to: p.startDate!),
    if (p.month != null) PreviewRow(PreviewField.month, to: p.month!),
    if (p.fromPeriod != null) PreviewRow(PreviewField.fromPeriod, to: p.fromPeriod!),
    if (p.endDate != null && change.targetType == TargetType.bill)
      PreviewRow(PreviewField.endsOn, from: live?.endDate, to: p.endDate!)
    else if (p.endDate != null)
      PreviewRow(PreviewField.endDate, to: p.endDate!),
  ];
}

/// A goal change that sets nothing aside from its month on: the goal is paused there.
bool pausesGoal(ScenarioChange change) =>
    change.targetType == TargetType.goal &&
    change.payload.monthlyAmount != null &&
    sameAmount(change.payload.monthlyAmount!, '0');

/// The amount a goal's plan has in force in [month]: its latest step at or before it, and nothing
/// before the first. Picks a step; it adds and subtracts no money. `YYYY-MM` sorts as text.
String stepInForce(Iterable<({String fromPeriod, String monthlyAmount})> steps, String month) {
  ({String fromPeriod, String monthlyAmount})? found;
  for (final step in steps) {
    if (step.fromPeriod.compareTo(month) <= 0 &&
        (found == null || step.fromPeriod.compareTo(found.fromPeriod) > 0)) {
      found = step;
    }
  }
  return found?.monthlyAmount ?? '0';
}
