import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart' show sameAmount;
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/shared/figures.dart';

/// Planned extra payments (#68, ADR-0057): an amount for one month, for one debt or for *Let the
/// plan decide*. The web's `planned-extra*.ts`, as plain functions so every rule has a unit test.
///
/// **Amounts are strings and stay strings.** Nothing here adds or subtracts money: the server sends
/// `paid`, `remaining` and `counted`, and this file only orders, compares and places them.

/// Where a planned extra's money goes now. Derived on every read, never stored.
final class PlannedExtraTarget {
  const PlannedExtraTarget({this.debtId, this.name, this.reason});

  factory PlannedExtraTarget.fromJson(JsonMap json) => PlannedExtraTarget(
    debtId: json.stringOrNull('debtId'),
    name: json.stringOrNull('name'),
    reason: json.stringOrNull('reason'),
  );

  /// The debt that takes the money now, or null when none can.
  final String? debtId;
  final String? name;

  /// Null when [debtId] takes it; else `archived`, `paid-off` or `no-rung`.
  final String? reason;
}

/// One planned extra, as `GET /api/debt-plan/planned-extras` sends it.
final class PlannedExtra {
  const PlannedExtra({
    required this.id,
    required this.month,
    required this.currency,
    required this.amount,
    required this.paid,
    required this.remaining,
    required this.counted,
    required this.version,
    this.debtId,
    this.debtName,
    this.note,
    this.target,
    this.notNeeded = false,
  });

  factory PlannedExtra.fromJson(JsonMap json) => PlannedExtra(
    id: json.string('id'),
    debtId: json.stringOrNull('debtId'),
    debtName: json.stringOrNull('debtName'),
    month: json.month('month'),
    currency: json.string('currency'),
    amount: json.amount('amount'),
    note: json.stringOrNull('note'),
    paid: json.amount('paid'),
    remaining: json.amount('remaining'),
    counted: json.amount('counted'),
    target: switch (json.objectOrNull('target')) {
      final JsonMap target => PlannedExtraTarget.fromJson(target),
      null => null,
    },
    notNeeded: json.booleanOr('notNeeded', fallback: false),
    version: json.integer('version'),
  );

  final String id;

  /// Null is *Let the plan decide*.
  final String? debtId;
  final String? debtName;

  /// `YYYY-MM`.
  final String month;
  final String currency;
  final String amount;
  final String? note;

  /// The parts of payments linked to it.
  final String paid;

  /// What is left of [amount], never below zero.
  final String remaining;

  /// What the **plan** counts. The budget's own figure is [BreakdownPlannedExtra.counted].
  final String counted;
  final PlannedExtraTarget? target;

  /// Only on the plan's upcoming list: no rung can take the money.
  final bool notNeeded;
  final int version;
}

/// One page of planned extras, the server's order (oldest month first).
final class PlannedExtraPage {
  const PlannedExtraPage({required this.content, required this.totalElements});

  factory PlannedExtraPage.fromJson(JsonMap json) => PlannedExtraPage(
    content: [for (final row in json.objects('content')) PlannedExtra.fromJson(row)],
    totalElements: json.integer('totalElements'),
  );

  final List<PlannedExtra> content;
  final int totalElements;
}

/// How a limit's maximum is reached that month, as the server worked it out: decimal strings, never
/// recomputed here. `opening + interest - planPayment - otherExtras`, floored at `0`, is the maximum.
final class PlannedExtraFigures {
  const PlannedExtraFigures({
    required this.opening,
    required this.interest,
    required this.planPayment,
    required this.otherExtras,
  });

  factory PlannedExtraFigures.fromJson(JsonMap json) => PlannedExtraFigures(
    opening: json.string('opening'),
    interest: json.string('interest'),
    planPayment: json.string('planPayment'),
    otherExtras: json.string('otherExtras'),
  );

  final String opening;
  final String interest;
  final String planPayment;
  final String otherExtras;
}

/// The most one month can take of a planned extra without overpaying (#128). [debtId] null is
/// *Let the plan decide*. [maximum] is a decimal string and stays one; `0` means the debt is
/// cleared by then.
final class PlannedExtraLimit {
  const PlannedExtraLimit({
    required this.currency,
    required this.maximum,
    this.debtId,
    this.targetDebtId,
    this.targetName,
    this.figures,
  });

  factory PlannedExtraLimit.fromJson(JsonMap json) => PlannedExtraLimit(
    debtId: json.stringOrNull('debtId'),
    currency: json.string('currency'),
    maximum: json.string('maximum'),
    targetDebtId: json.stringOrNull('targetDebtId'),
    targetName: json.stringOrNull('targetName'),
    figures: switch (json['figures']) {
      final JsonMap figures => PlannedExtraFigures.fromJson(figures),
      _ => null,
    },
  );

  final String? debtId;
  final String currency;
  final String maximum;

  /// On *Let the plan decide*'s entry only (#134): the debt its money pays in the month asked, the
  /// first rung that still owes at the start of it. Null when none does, and from a server that
  /// does not say.
  final String? targetDebtId;
  final String? targetName;

  /// The debt's figures that month (the target's, on *Let the plan decide*). Null when the plan has
  /// no row for it then, and from an older server.
  final PlannedExtraFigures? figures;

  /// Nothing more can be planned: the debt is cleared by that month.
  bool get cleared => sameAmount(maximum, '0');
}

/// `GET /api/debt-plan/planned-extras/limits` body: the limits, *Let the plan decide* first.
List<PlannedExtraLimit> plannedExtraLimitsFromJson(JsonMap json) => [
  for (final row in json.objects('limits')) PlannedExtraLimit.fromJson(row),
];

/// How far along a planned extra is, said as one of three sentences.
enum PlannedExtraProgress { unpaid, partly, paid }

/// Whether anything has been paid against a row, and whether it is all paid. Ordering only.
PlannedExtraProgress plannedExtraProgress(PlannedExtra row) {
  if (sameAmount(row.remaining, '0')) return PlannedExtraProgress.paid;
  return sameAmount(row.paid, '0') ? PlannedExtraProgress.unpaid : PlannedExtraProgress.partly;
}

/// A row for a month before this one is history: shown, deletable, never changed. `YYYY-MM`
/// strings order the way the months do.
bool isPastMonth(String month, String currentMonth) => month.compareTo(currentMonth) < 0;

/// Payments are counted toward the row, so it cannot move, change debt or drop below them.
bool hasPaymentsLinked(PlannedExtra row) => !sameAmount(row.paid, '0');

/// This month and later first, soonest first; then the months that have passed, latest first — the
/// order the Payments tab lists a debt's rows in. The server sends oldest first.
List<PlannedExtra> plannedExtrasForList(List<PlannedExtra> rows, String currentMonth) {
  final ahead = [
    for (final row in rows)
      if (!isPastMonth(row.month, currentMonth)) row,
  ];
  final past = [
    for (final row in rows)
      if (isPastMonth(row.month, currentMonth)) row,
  ].reversed;
  return [...ahead, ...past];
}

/// What the add and edit sheet holds. [debtId] of `''` is *Let the plan decide*.
final class PlannedExtraForm {
  const PlannedExtraForm({
    required this.debtId,
    required this.month,
    required this.amount,
    this.note = '',
  });

  final String debtId;

  /// `YYYY-MM`.
  final String month;

  /// As typed.
  final String amount;
  final String note;
}

/// `POST /api/debt-plan/planned-extras`. `debtId` is left out for *Let the plan decide*, and a
/// blank note is left out too.
Map<String, Object?> createPlannedExtraBody(PlannedExtraForm form) => {
  if (form.debtId.isNotEmpty) 'debtId': form.debtId,
  'month': form.month,
  'amount': form.amount.trim(),
  if (form.note.trim().isNotEmpty) 'note': form.note.trim(),
};

/// `PATCH /api/debt-plan/planned-extras/{id}`: only what changed, with the version that was read.
/// A field that did not change is **absent**, and a row's debt or note is `null` only when the
/// household cleared it: the server reads absent and `null` as different instructions.
Map<String, Object?> updatePlannedExtraBody(PlannedExtra before, PlannedExtraForm form) {
  final patch = <String, Object?>{'version': before.version};
  if (form.month != before.month) patch['month'] = form.month;
  final amount = form.amount.trim();
  if (!sameAmount(amount, before.amount)) patch['amount'] = amount;
  final debtId = form.debtId.isEmpty ? null : form.debtId;
  if (debtId != before.debtId) patch['debtId'] = debtId;
  final note = form.note.trim();
  if (note != (before.note ?? '')) patch['note'] = note.isEmpty ? null : note;
  return patch;
}

/// The planned extras a payment to [debtId] dated in [month] could count toward: unpaid ones for
/// that month, the debt's own and the *Let the plan decide* ones whose target is this debt now.
/// Earliest first, the way the server lists them.
List<PlannedExtra> openExtrasFor(List<PlannedExtra> rows, String debtId, String month) => [
  for (final row in rows)
    if (row.month == month &&
        !sameAmount(row.remaining, '0') &&
        (row.debtId == debtId || (row.debtId == null && row.target?.debtId == debtId)))
      row,
];

/// The open planned extra a payment of [debtId] in [month] counts toward: the one the person
/// picked (the row's *I've paid it*, #186) while it is still open there, else the first. As the
/// web's `chosenExtra`.
PlannedExtra? chosenExtra(List<PlannedExtra> rows, String debtId, String month, String? picked) {
  final open = openExtrasFor(rows, debtId, month);
  for (final row in open) {
    if (row.id == picked) return row;
  }
  return open.isEmpty ? null : open.first;
}

/// What to pre-fill as the part: what is left of the planned extra, capped at the payment. A
/// payment that is not yet a figure leaves the whole of what is left. Comparison only.
String defaultExtraPart(String remaining, String payment) {
  final order = compareWire(payment.trim(), remaining);
  return trimAmount(order != null && order < 0 ? payment.trim() : remaining);
}

/// The name *Let the plan decide* would go to now: the first rung of the base-currency ladder that
/// takes roll-over. Null when there is none, and the picker then says nothing about it.
String? planTopRungName(Plan? plan) {
  final group = plan?.planGroup;
  if (group == null || !group.planCurrency) return null;
  for (final rung in group.selected.rungs) {
    if (!rung.noRollOver) return rung.name.isEmpty ? null : rung.name;
  }
  return null;
}

/// One planned extra of the viewed month, as the budget lists it
/// (`breakdown.debtPayments.plannedExtras[]`). [counted] is the part the budget counts, whether or
/// not it is paid yet: a payment never moves What's left.
final class BreakdownPlannedExtra {
  const BreakdownPlannedExtra({
    required this.id,
    required this.amount,
    required this.counted,
    this.debtId,
    this.debtName,
    this.target,
  });

  factory BreakdownPlannedExtra.fromJson(JsonMap json) => BreakdownPlannedExtra(
    id: json.string('id'),
    debtId: json.stringOrNull('debtId'),
    debtName: json.stringOrNull('debtName'),
    target: switch (json.objectOrNull('target')) {
      final JsonMap target => PlannedExtraTarget.fromJson(target),
      null => null,
    },
    amount: json.amount('amount'),
    counted: json.amount('counted'),
  );

  final String id;

  /// Null is *Let the plan decide*.
  final String? debtId;
  final String? debtName;
  final PlannedExtraTarget? target;
  final String amount;
  final String counted;
}
