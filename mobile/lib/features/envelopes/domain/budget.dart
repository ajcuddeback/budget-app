import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:decimal/decimal.dart';

/// The envelope the mascot offers to fix: the most negative `remaining`, ties broken by name so the
/// same month always shows the same note. Null when none is over. The web's `furthestOver`.
Envelope? furthestOver(Iterable<Envelope> envelopes) {
  Envelope? worst;
  for (final envelope in envelopes) {
    if (envelope.archived || !envelope.overspent) continue;
    final current = worst;
    if (current == null) {
      worst = envelope;
      continue;
    }
    final order = envelope.remaining.amount.compareTo(current.remaining.amount);
    if (order < 0 || (order == 0 && envelope.name.compareTo(current.name) < 0)) {
      worst = envelope;
    }
  }
  return worst;
}

/// Which term of the month a Still free segment is; the widget maps each to its label and colour.
enum SegmentTerm { bills, envelopes, debtPayments, goals, overPlan, notInPlan, investments, free }

/// One segment of the Still free bar: the server's figure and its share of the bar, 0 to 1.
final class StillFreeSegment {
  const StillFreeSegment(this.term, this.amount, this.share);

  final SegmentTerm term;
  final String amount;

  /// Geometry, never money.
  final double share;
}

/// The Still free bar: each non-zero term of the breakdown in its order, as a share of `income`
/// (of `committed` when the month is over plan), then what is still free. Nothing is summed. Empty
/// from a server older than 0.5.0, which sends no breakdown. The web's `stillFreeSegments`.
List<StillFreeSegment> stillFreeSegments(PeriodSummary summary) {
  final breakdown = summary.breakdown;
  final committed = summary.committed;
  if (breakdown == null || committed == null) return const [];
  final over = parseWireAmount(summary.left).sign < 0;
  final whole = over ? committed : summary.income;
  final terms = <(SegmentTerm, String?)>[
    (SegmentTerm.bills, breakdown.bills.amount),
    (SegmentTerm.envelopes, breakdown.envelopes.amount),
    (SegmentTerm.debtPayments, breakdown.debtPayments.amount),
    (SegmentTerm.goals, breakdown.goals.amount),
    (SegmentTerm.overPlan, breakdown.overPlan?.amount),
    (SegmentTerm.notInPlan, breakdown.notInPlan?.amount),
    (SegmentTerm.investments, summary.movedToInvestments),
    if (!over) (SegmentTerm.free, summary.left),
  ];
  return [
    for (final (term, amount) in terms)
      if (amount != null && parseWireAmount(amount) > Decimal.zero)
        StillFreeSegment(term, amount, (amountFraction(amount, whole) ?? 0.0).clamp(0.0, 1.0)),
  ];
}

/// Days left in [period] counting [today], or null when [today] is not in it.
int? daysToGo(String period, CalendarDate today) {
  if (!today.iso.startsWith('$period-')) return null;
  final lastDay = DateTime.utc(today.year, today.month + 1, 0).day;
  return lastDay - today.day + 1;
}

/// One unpaid occurrence for Bills this month.
final class UnpaidBill {
  const UnpaidBill(this.bill, this.occurrence);

  final Bill bill;
  final BillOccurrence occurrence;
}

/// The month's unpaid occurrences, overdue first, then by due date; at most [limit].
List<UnpaidBill> unpaidBills(Iterable<Bill> bills, {int limit = 3}) {
  final rows =
      [
        for (final bill in bills)
          if (bill.active)
            for (final occurrence in bill.occurrences)
              if (occurrence.status == OccurrenceStatus.due) UnpaidBill(bill, occurrence),
      ]..sort((a, b) {
        if (a.occurrence.overdue != b.occurrence.overdue) return a.occurrence.overdue ? -1 : 1;
        final byDate = a.occurrence.dueDate.compareTo(b.occurrence.dueDate);
        return byDate != 0 ? byDate : a.bill.name.compareTo(b.bill.name);
      });
  return rows.take(limit).toList();
}

/// What *Repeat August's 4 envelopes* did: the names repeated, and the one it stopped on.
final class RepeatAllResult {
  const RepeatAllResult(this.repeated, this.failedOn, this.error);

  final List<String> repeated;
  final String? failedOn;
  final Object? error;
}

/// Repeats each envelope in turn and **stops at the first failure**, so the person is told exactly
/// which were repeated. The web's `repeatAll`.
Future<RepeatAllResult> repeatAll(
  Iterable<Envelope> envelopes,
  Future<void> Function(Envelope) repeat,
) async {
  final repeated = <String>[];
  for (final envelope in envelopes) {
    try {
      await repeat(envelope);
    } on Object catch (error) {
      return RepeatAllResult(repeated, envelope.name, error);
    }
    repeated.add(envelope.name);
  }
  return RepeatAllResult(repeated, null, null);
}
