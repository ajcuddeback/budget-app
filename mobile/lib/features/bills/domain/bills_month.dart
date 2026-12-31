import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/bills/data/statement_names.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/shared/figures.dart';

/// The month as the redesigned Bills & income tab lists it (`bills-and-income.md`, *Redesign (A)*),
/// the web's `data/bills-month.ts` in Dart, with the same test cases.
///
/// Pure functions of what `GET /api/bills?period=` and `GET /api/income?period=` sent, so the
/// screen and its tests read the same rules. **Nothing here adds money up**: the tiles' figures are
/// the server's `total`, `outstanding` and `overdue`; this file only counts rows and orders them.

/// One occurrence of one bill, as a row of its own.
typedef BillRow = ({Bill bill, BillOccurrence occurrence});

/// One paycheck of one source, as a row of its own.
typedef PaycheckRow = ({IncomeSource source, Paycheck paycheck});

List<BillRow> _rows(Iterable<Bill> bills, OccurrenceStatus status) => [
  for (final bill in bills)
    for (final occurrence in bill.occurrences)
      if (occurrence.status == status) (bill: bill, occurrence: occurrence),
];

int _byName(BillRow left, BillRow right) => left.bill.name.compareTo(right.bill.name);

/// *Still to pay*: every `DUE` occurrence across the bills, **overdue first, then by date**, then
/// by name so two bills due the same day keep one order.
List<BillRow> stillToPay(Iterable<Bill> bills) =>
    _rows(bills, OccurrenceStatus.due)..sort((left, right) {
      final late = (right.occurrence.overdue ? 1 : 0) - (left.occurrence.overdue ? 1 : 0);
      if (late != 0) return late;
      final date = left.occurrence.dueDate.compareTo(right.occurrence.dueDate);
      return date != 0 ? date : _byName(left, right);
    });

/// The date a paid row is shown and ordered by: when it was paid, else when it was due.
CalendarDate paidOn(BillOccurrence occurrence) => occurrence.paidDate ?? occurrence.dueDate;

/// *Paid*: every `PAID` occurrence, the latest payment first.
List<BillRow> paidRows(Iterable<Bill> bills) =>
    _rows(bills, OccurrenceStatus.paid)..sort((left, right) {
      final date = paidOn(right.occurrence).compareTo(paidOn(left.occurrence));
      return date != 0 ? date : _byName(left, right);
    });

/// Skipped occurrences, by date. They did not apply this month, so they are listed under *Not due
/// this month* rather than under *Paid*, and neither tile count includes them.
List<BillRow> skippedRows(Iterable<Bill> bills) =>
    _rows(bills, OccurrenceStatus.skipped)..sort((left, right) {
      final date = left.occurrence.dueDate.compareTo(right.occurrence.dueDate);
      return date != 0 ? date : _byName(left, right);
    });

/// Bills with no occurrence at all in the month: a yearly bill in another month, an irregular one.
List<Bill> notDueBills(Iterable<Bill> bills) => [
  for (final bill in bills)
    if (bill.occurrences.isEmpty) bill,
];

/// *Still to pay*'s bills with no set date (#210): an irregular bill with nothing recorded this
/// month. Listed with the month's bills, so it is never out of sight, but counted in no figure until
/// it is paid; once paid it is a *Paid* row like any other.
List<Bill> noSetDateBills(Iterable<Bill> bills) => [
  for (final bill in notDueBills(bills))
    if (hasNoSetDate(bill)) bill,
];

/// *Not due this month*: the bills with nothing this month that do have a date to fall on.
List<Bill> notDueDatedBills(Iterable<Bill> bills) => [
  for (final bill in notDueBills(bills))
    if (!hasNoSetDate(bill)) bill,
];

/// A bill with no date to fall on: it is recorded when it happens (*Mark paid*).
bool hasNoSetDate(Bill bill) =>
    bill.schedule.kind == ScheduleKind.irregular ||
    (bill.schedule.kind == ScheduleKind.oneTime && bill.schedule.anchorDate == null);

/// *"5 of 9 paid"*: the occurrences the bills `total` counts — paid and due. **A skipped one counts
/// in neither number**, as it counts nothing in `total` (`BillPlan.forPeriod`).
({int paid, int count}) billCounts(Iterable<Bill> bills) {
  var paid = 0;
  var due = 0;
  for (final bill in bills) {
    for (final one in bill.occurrences) {
      if (one.status == OccurrenceStatus.paid) paid++;
      if (one.status == OccurrenceStatus.due) due++;
    }
  }
  return (paid: paid, count: paid + due);
}

/// *"1 of 3 paychecks received"*, counted from `paychecks[].received` over every source sent.
({int received, int count}) paycheckCounts(Iterable<IncomeSource> sources) {
  final paychecks = [for (final source in sources) ...source.paychecks];
  return (received: paychecks.where((one) => one.received).length, count: paychecks.length);
}

/// *Coming in*: each paycheck of the given sources, by pay date, then by source name.
List<PaycheckRow> paycheckRows(Iterable<IncomeSource> sources) =>
    [
      for (final source in sources)
        for (final paycheck in source.paychecks) (source: source, paycheck: paycheck),
    ]..sort((left, right) {
      final date = left.paycheck.payDate.compareTo(right.paycheck.payDate);
      return date != 0 ? date : left.source.name.compareTo(right.source.name);
    });

/// Whole calendar days from [from] to [to]; negative when [to] is earlier.
int daysBetween(CalendarDate from, CalendarDate to) => DateTime.utc(
  to.year,
  to.month,
  to.day,
).difference(DateTime.utc(from.year, from.month, from.day)).inDays;

/// Whole days an overdue occurrence is late, by the viewer's calendar. Never below one.
int daysLate(CalendarDate dueDate, CalendarDate today) {
  final days = daysBetween(dueDate, today);
  return days < 1 ? 1 : days;
}

/// Whether a date is today, tomorrow, or another day, by the viewer's calendar.
enum NearDay { today, tomorrow, date }

NearDay nearDay(CalendarDate date, CalendarDate today) => switch (daysBetween(today, date)) {
  0 => NearDay.today,
  1 => NearDay.tomorrow,
  _ => NearDay.date,
};

/// A figure the server sent that is zero, read from its digits and never from a parse.
bool isZeroAmount(String amount) => RegExp(r'^[-+]?0*(\.0*)?$').hasMatch(amount.trim());

/// The key [asksAbout] matches a due occurrence by: its bill and its date.
String dueKey(String billId, CalendarDate dueDate) => '$billId:${dueDate.iso}';

/// The statement-name questions about a bill still to pay: any choice naming one of [due], each a
/// [dueKey]. In the order the server sent them. Needs you keeps the whole list.
List<BillAsk> asksAbout(List<BillAsk> asks, Set<String> due) => [
  for (final ask in asks)
    if (ask.choices.any(
      (choice) => choice.dueDate != null && due.contains(dueKey(choice.billId, choice.dueDate!)),
    ))
      ask,
];

/// *Paid so far* (0.9.1): the month's bills as three shares of one bar, the web's `paidChart`.
///
/// Each share is a ratio of the server's `total` through [amountFraction] (`outstanding`, and
/// `overdue` within it), so no money is summed or subtracted; the figures the card states are the
/// server's own strings. Null for a month with no bills to draw.
({double paid, double overdue, double due})? paidShares(BillsPage page) {
  if (billCounts(page.content).count == 0) return null;
  double share(String amount) => (amountFraction(amount, page.total) ?? 0).clamp(0.0, 1.0);
  final outstanding = share(page.outstanding);
  final overdue = share(page.overdue).clamp(0.0, outstanding);
  return (paid: 1 - outstanding, overdue: overdue, due: outstanding - overdue);
}
