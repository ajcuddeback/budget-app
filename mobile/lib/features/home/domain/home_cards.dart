import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:budget_owl/shared/figures.dart';

/// What Home's cards choose to show from each endpoint (dashboard.md, Cards). **Selection only**:
/// every figure a card shows is one its endpoint sent, and nothing here adds two amounts.

/// Coming up covers today and the thirteen days after it.
const int comingUpDays = 14;
const int comingUpLimit = 5;
const int envelopeLimit = 3;
const int accountLimit = 6;
const int goalLimit = 3;
const int spendingLimit = 6;

/// The last day Coming up covers.
CalendarDate comingUpEnd(CalendarDate today) =>
    CalendarDate.of(DateTime.utc(today.year, today.month, today.day + comingUpDays - 1));

/// Whole days from [from] to [to], by the calendar alone.
int daysBetween(CalendarDate from, CalendarDate to) => DateTime.utc(
  to.year,
  to.month,
  to.day,
).difference(DateTime.utc(from.year, from.month, from.day)).inDays;

/// One row of Coming up.
typedef DueRow = ({Bill bill, BillOccurrence occurrence});

/// `DUE` occurrences that are overdue or due from [today] to [comingUpEnd], overdue first, then by
/// date, then by name; at most [comingUpLimit]. [pages] are this month's and, when the window
/// crosses month end, next month's.
List<DueRow> comingUp(Iterable<BillsPage> pages, CalendarDate today) {
  final end = comingUpEnd(today);
  final rows =
      <DueRow>[
        for (final page in pages)
          for (final bill in page.content)
            for (final o in bill.occurrences)
              if (o.status == OccurrenceStatus.due &&
                  (o.overdue || (o.dueDate.compareTo(today) >= 0 && o.dueDate.compareTo(end) <= 0)))
                (bill: bill, occurrence: o),
      ]..sort((a, b) {
        if (a.occurrence.overdue != b.occurrence.overdue) return a.occurrence.overdue ? -1 : 1;
        final byDate = a.occurrence.dueDate.compareTo(b.occurrence.dueDate);
        return byDate != 0 ? byDate : a.bill.name.compareTo(b.bill.name);
      });
  return rows.take(comingUpLimit).toList();
}

/// The unarchived envelopes.
List<Envelope> openEnvelopes(EnvelopePage page) =>
    page.envelopes.where((e) => !e.archived).toList();

/// The [envelopeLimit] unarchived envelopes with least left as a share of their amount. A zero
/// amount, which [amountFraction] has no share for, sorts first; ties go by name.
List<Envelope> leastLeft(EnvelopePage page) {
  double? share(Envelope e) =>
      amountFraction(e.remaining.amount.toStringAsFixed(4), e.amount.amount.toStringAsFixed(4));
  final open = openEnvelopes(page)
    ..sort((a, b) {
      final x = share(a);
      final y = share(b);
      if (x == null && y != null) return -1;
      if (y == null && x != null) return 1;
      final byShare = x == null || y == null ? 0 : x.compareTo(y);
      return byShare != 0 ? byShare : a.name.compareTo(b.name);
    });
  return open.take(envelopeLimit).toList();
}

/// The open accounts, in the endpoint's order.
List<Account> openAccounts(AccountList accounts) => accounts.where((a) => !a.archived).toList();

/// The open goals, not-reached first, otherwise in the server's order (soonest target month).
List<Goal> openGoals(GoalPage page) {
  final open = page.content.where((g) => !g.archived).toList();
  return [...open.where((g) => !g.reached), ...open.where((g) => g.reached)];
}

/// Every term of the month is zero: nothing is planned yet.
bool nothingPlanned(PeriodSummary s) => [
  s.income,
  s.bills,
  s.envelopesAllocated,
  s.debtMinimumsNotInBills,
  s.goalsSetAside,
].every((wire) => signOf(wire) == 0);

/// The group Spending by category shows: the base currency's, else the first. Never a sum of
/// groups (ADR-0022).
CurrencySpending? spendingGroup(SpendingByCategory report) {
  final code = report.baseCurrency;
  final base = code == null ? null : report.of(code);
  if (base != null) return base;
  return report.currencies.isEmpty ? null : report.currencies.first;
}

/// The top-level categories with positive spending (a non-null `share`), in the server's order
/// (largest first). Not yet limited to [spendingLimit]: the card says how many there are.
List<CategorySpending> spendingRows(CurrencySpending group) =>
    group.categories.where((c) => c.share != null).toList();

/// A bar's length as a fraction of the track: [row]'s spending over the [first] row's, a
/// dimensionless ratio through [amountFraction]. Geometry only; nothing here is a figure.
double spendingBarFraction(CategorySpending row, CategorySpending first) {
  final ratio = amountFraction(
    row.spending.amount.toStringAsFixed(4),
    first.spending.amount.toStringAsFixed(4),
  );
  return ratio == null ? 0 : ratio.clamp(0.0, 1.0);
}
