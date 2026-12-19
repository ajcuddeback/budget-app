import 'package:budget_owl/core/money/money.dart' show sameAmount;
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/history.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/shared/said.dart';

/// Which sentence each planned-extra figure gets (#68, ADR-0057) — the web pages' view logic, as
/// plain functions so every wording rule has a unit test. The server's `target` is read, never
/// worked out here, and nothing computes a figure: the strings are formatted and placed.

/// *"Not paid yet"*, *"Paid $1,500.00 of $2,000.00"* or *"Paid"*.
Said plannedExtraProgressSaid(PlannedExtra row, Formats f) => switch (plannedExtraProgress(row)) {
  PlannedExtraProgress.paid => const Said('plannedExtra.paid'),
  PlannedExtraProgress.unpaid => const Said('plannedExtra.unpaid'),
  PlannedExtraProgress.partly => Said('plannedExtra.partlyPaid', {
    'paid': f.money(row.paid, row.currency),
    'amount': f.money(row.amount, row.currency),
  }),
};

/// Who an upcoming row is for: the debt's name, or *Let the plan decide (Visa now)* in this month
/// and *Let the plan decide (Erica Discover in June 2027)* in a later one (#134): the rung that
/// owes changes as they clear, and the server names the one for the row's own month.
///
/// [thisMonth] is the current `YYYY-MM`; [f] words the row's month.
Said upcomingNameOf(PlannedExtra extra, {required String thisMonth, required Formats f}) {
  if (extra.debtId != null) return Said('plannedExtra.forDebt', {'name': extra.debtName ?? ''});
  final name = extra.target?.debtId == null ? null : extra.target?.name;
  return poolSaid(name, extra.month, thisMonth, f);
}

/// *Let the plan decide* with where it pays in [month]: *(X now)* in [thisMonth] or before, *(X in
/// Month)* after it, and plain when no rung owes then ([name] null or empty).
Said poolSaid(String? name, String month, String thisMonth, Formats f) {
  if (name == null || name.isEmpty) return const Said('plannedExtra.letThePlanDecide');
  return month.compareTo(thisMonth) > 0
      ? Said('plannedExtra.letThePlanDecideIn', {'name': name, 'month': f.month(month)})
      : Said('plannedExtra.letThePlanDecideNow', {'name': name});
}

/// Where the money goes instead, when the debt a row was planned for has cleared: it rolls on to
/// the plan's top rung.
Said? rollsOnOf(PlannedExtra extra) {
  final target = extra.target;
  if (extra.debtId == null || target == null || target.reason != 'paid-off') return null;
  final name = target.name;
  if (name == null || name.isEmpty) return null;
  return Said('plannedExtra.rollsOn', {'name': extra.debtName ?? '', 'target': name});
}

/// A payment's own line when it counts toward a planned extra: *"Counts $1,500.00 toward
/// December's planned extra"*. Both fields or none.
Said? linkedPaymentSaid(DebtPayment payment, Formats f) {
  final part = payment.plannedExtraPart;
  if (payment.plannedExtraId == null || part == null) return null;
  return Said('debt.history.plannedExtra', {
    'part': f.money(part, payment.currency),
    'month': f.month(payment.paidDate.iso.substring(0, 7)),
  });
}

/// A Budget row's label: *"Planned extra: Visa"*, *"Planned extra: let the plan decide (Visa
/// now)"* or *"Planned extra: let the plan decide"*. For a later month ([month], worded) it reads
/// *"Let the plan decide (Visa in June 2027)"* (#134).
Said committedExtraLabel(BreakdownPlannedExtra extra, {String? month}) {
  if (extra.debtId != null) {
    return Said('bills.committed.plannedExtraFor', {'name': extra.debtName ?? ''});
  }
  final name = extra.target?.debtId == null ? null : extra.target?.name;
  if (name == null || name.isEmpty) return const Said('bills.committed.plannedExtraPlan');
  return month == null
      ? Said('bills.committed.plannedExtraPlanNow', {'name': name})
      : Said('plannedExtra.letThePlanDecideIn', {'name': name, 'month': month});
}

/// The plan can spend none of it: no debt can take the money. Said, not hidden.
bool committedExtraUncounted(BreakdownPlannedExtra extra) => sameAmount(extra.counted, '0');

/// *"of which planned extra $500.00"* under a month of *Paid each month*, only when non-zero.
Said? paidPlannedExtraSaid(PlanMonthPaid row, String currency, Formats f) => row.hasPlannedExtra
    ? Said('debt.history.paidPlannedExtra', {'amount': f.money(row.plannedExtra!, currency)})
    : null;

/// Whether any month of a schedule carries a planned extra: the column is drawn only then.
bool scheduleHasPlannedExtras(DebtSchedule schedule) =>
    schedule.years.any((year) => year.months.any((month) => month.hasPlannedExtra));
