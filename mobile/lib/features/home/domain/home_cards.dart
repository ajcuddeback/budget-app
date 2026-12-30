import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/envelopes/domain/envelope.dart';
import 'package:nightjar/features/goals/domain/goal.dart';
import 'package:nightjar/features/insights/domain/reports.dart';
import 'package:nightjar/shared/figures.dart';

/// What Home's cards choose to show from each endpoint (dashboard.md, Cards). **Selection only**:
/// every figure a card shows is one its endpoint sent, and nothing here adds two amounts.

/// Coming up covers today and the thirteen days after it.
const int comingUpDays = 14;

/// At most this many on one side of one day of Coming up; the rest are counted ("+2 more").
const int comingUpPerSide = 3;
const int envelopeLimit = 4;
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

/// One row of Coming up: a bill due, or a paycheck not yet received.
sealed class ComingUpRow {
  const ComingUpRow();

  CalendarDate get date;
  String get name;
  bool get overdue;
}

final class BillDue extends ComingUpRow {
  const BillDue(this.bill, this.occurrence);

  final Bill bill;
  final BillOccurrence occurrence;

  @override
  CalendarDate get date => occurrence.dueDate;

  @override
  String get name => bill.name;

  @override
  bool get overdue => occurrence.overdue;
}

final class PaycheckDue extends ComingUpRow {
  const PaycheckDue(this.source, this.paycheck);

  final IncomeSource source;
  final Paycheck paycheck;

  @override
  CalendarDate get date => paycheck.payDate;

  @override
  String get name => source.name;

  @override
  bool get overdue => false;
}

/// `DUE` bill occurrences overdue or due from [today] to [comingUpEnd], and paychecks not yet
/// received dated in the same window: overdue first, then by date (a bill before a paycheck on the
/// same day), then by name: everything in the window, because the timeline has a place for each
/// day. [bills] and [income] are this month's and, when the window crosses month end, next month's.
List<ComingUpRow> comingUp(
  Iterable<BillsPage> bills,
  CalendarDate today, {
  Iterable<IncomeList> income = const [],
}) {
  final end = comingUpEnd(today);
  bool inWindow(CalendarDate d) => d.compareTo(today) >= 0 && d.compareTo(end) <= 0;
  final rows =
      <ComingUpRow>[
        for (final page in bills)
          for (final bill in page.content)
            for (final o in bill.occurrences)
              if (o.status == OccurrenceStatus.due && (o.overdue || inWindow(o.dueDate)))
                BillDue(bill, o),
        for (final list in income)
          for (final source in list.content)
            for (final p in source.paychecks)
              if (!p.received && inWindow(p.payDate)) PaycheckDue(source, p),
      ]..sort((a, b) {
        if (a.overdue != b.overdue) return a.overdue ? -1 : 1;
        final byDate = a.date.compareTo(b.date);
        if (byDate != 0) return byDate;
        if (a is BillDue != b is BillDue) return a is BillDue ? -1 : 1;
        return a.name.compareTo(b.name);
      });
  return rows;
}

/// One stop of Coming up's rail: the overdue bills (`date` null), or one day with something on it.
/// `ins` are paychecks, `outs` bills, each cut to [comingUpPerSide] with the rest counted.
typedef ComingUpDay = ({
  CalendarDate? date,
  List<ComingUpRow> ins,
  List<ComingUpRow> outs,
  int moreIns,
  int moreOuts,
});

/// [rows] (in [comingUp]'s order) grouped into the rail's stops: overdue first, then each day.
List<ComingUpDay> comingUpStops(List<ComingUpRow> rows) {
  final stops = <ComingUpDay>[];
  ComingUpDay stop(CalendarDate? date, Iterable<ComingUpRow> on) {
    final ins = on.whereType<PaycheckDue>().toList();
    final outs = on.whereType<BillDue>().toList();
    return (
      date: date,
      ins: ins.take(comingUpPerSide).toList(),
      outs: outs.take(comingUpPerSide).toList(),
      moreIns: ins.length > comingUpPerSide ? ins.length - comingUpPerSide : 0,
      moreOuts: outs.length > comingUpPerSide ? outs.length - comingUpPerSide : 0,
    );
  }

  final overdue = rows.where((r) => r.overdue).toList();
  if (overdue.isNotEmpty) stops.add(stop(null, overdue));
  final dates = <CalendarDate>[
    for (final r in rows)
      if (!r.overdue) r.date,
  ];
  final seen = <CalendarDate>{};
  for (final date in dates) {
    if (!seen.add(date)) continue;
    stops.add(stop(date, rows.where((r) => !r.overdue && r.date == date)));
  }
  return stops;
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

/// What the hero's sentence says about What's left (dashboard.md, *Redesign (A)*).
enum HeroCase { covered, planned, over, empty }

/// From the summary alone: every term zero is [HeroCase.empty]; otherwise the sign of `left`.
HeroCase heroCase(PeriodSummary s) {
  final left = signOf(s.left) ?? 0;
  if (left > 0) return HeroCase.covered;
  if (left < 0) return HeroCase.over;
  final terms = [s.income, s.bills, s.committed];
  return terms.every((wire) => (signOf(wire) ?? 0) == 0) ? HeroCase.empty : HeroCase.planned;
}

/// The first word of a display name.
String firstName(String displayName) => displayName.trim().split(RegExp(r'\s+')).first;

/// Days after [today] in its month: 0 on the last day.
int daysLeft(CalendarDate today) => DateTime.utc(today.year, today.month + 1, 0).day - today.day;

/// The first-run steps, each done once its read is non-empty.
typedef SetUp = ({bool accounts, bool plan, bool envelopes});

SetUp setUpSteps({
  required List<Account> openAccounts,
  required IncomeList? income,
  required BillsPage? bills,
  required EnvelopePage? envelopes,
}) => (
  accounts: openAccounts.isNotEmpty,
  plan: (income?.content.isNotEmpty ?? false) || (bills?.content.isNotEmpty ?? false),
  envelopes: envelopes?.envelopes.isNotEmpty ?? false,
);

int stepsDone(SetUp steps) => [steps.accounts, steps.plan, steps.envelopes].where((d) => d).length;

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

/// *This month against last* (0.9.1): this month so far and all of last month, each a fraction of
/// the larger, so the two bars share one scale — the web's `versus`. Two ratios through
/// [amountFraction]; no money is summed. Null when last month had no spending.
({double now, double before})? spendingVersus(CurrencySpending group) {
  final now = group.spending.amount;
  final before = group.comparedSpending.amount;
  if (before.sign == 0) return null;
  final larger = (now >= before ? now : before).toStringAsFixed(4);
  double fraction(String value) => (amountFraction(value, larger) ?? 0).clamp(0.0, 1.0);
  return (now: fraction(now.toStringAsFixed(4)), before: fraction(before.toStringAsFixed(4)));
}

/// Which part of `committed` a piece of the month bar is: each is a field of the summary.
enum BarPartKind { bills, envelopes, debtPayments, goals, investments, overspent, notInPlan }

/// One filled part of the month bar: the summary's own figure and its share of the bar, a
/// dimensionless ratio. `over` is spending past the plan (ADR-0064).
typedef BarPart = ({BarPartKind kind, String amount, double fraction, bool over});

/// The month bar (dashboard.md, *The month bar*): the month's income as a track, filled by the
/// parts of `committed`, the empty end `left`. Over plan the track is `committed` long and
/// `incomeMark` says where income ends. The web's `monthBar`, to the ratio.
typedef MonthBar = ({List<BarPart> parts, double left, double? incomeMark, bool over});

/// The bar for [s], or null with nothing to draw: nothing planned, no income to measure against,
/// or a server older than ADR-0049 with no `committed` and none of its parts. Every amount is the
/// summary's string; the only arithmetic is each part's length as a ratio of the whole.
MonthBar? monthBar(PeriodSummary s) {
  final committed = s.committed;
  final bills = s.billsExcludingDebts;
  final debt = s.debtPayments;
  if (committed == null || bills == null || debt == null || heroCase(s) == HeroCase.empty) {
    return null;
  }
  final over = (signOf(s.left) ?? 0) < 0;
  final whole = over ? committed : s.income;
  if ((signOf(whole) ?? 0) <= 0) return null;
  double share(String amount) => (amountFraction(amount, whole) ?? 0).clamp(0.0, 1.0);
  final fields = <(BarPartKind, String?, bool)>[
    (BarPartKind.bills, bills, false),
    (BarPartKind.envelopes, s.envelopesAllocated, false),
    (BarPartKind.debtPayments, debt, false),
    (BarPartKind.goals, s.goalsSetAside, false),
    (BarPartKind.investments, s.movedToInvestments, false),
    (BarPartKind.overspent, s.overPlan, true),
    (BarPartKind.notInPlan, s.notInPlan, true),
  ];
  return (
    parts: [
      for (final (kind, amount, past) in fields)
        if (amount != null && (signOf(amount) ?? 0) > 0)
          (kind: kind, amount: amount, fraction: share(amount), over: past),
    ],
    left: over ? 0.0 : share(s.left),
    incomeMark: over ? (amountFraction(s.income, committed) ?? 0).clamp(0.0, 1.0) : null,
    over: over,
  );
}

/// A card's limit bar: what it owes (a balance below zero) as a share of its limit, and whether
/// that is past it. Null for an account with no usable limit. A ratio, never a figure.
({String limit, double fraction, bool over})? cardLimit(Account account) {
  final limit = account.creditLimit;
  if (limit == null || (signOf(limit) ?? 0) <= 0) return null;
  final balance = account.balance.amount;
  final owed = balance.sign < 0 ? (-balance).toStringAsFixed(4) : '0';
  final share = amountFraction(owed, limit) ?? 0;
  return (limit: limit, fraction: share.clamp(0.0, 1.0), over: share > 1);
}
