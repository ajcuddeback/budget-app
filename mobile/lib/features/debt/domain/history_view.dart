import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/history.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/shared/said.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';

/// How *Balance to zero* is composed once the plan has a past — the web's `debt-history.models.ts`,
/// as plain functions so every rule has a unit test. Placement and wording only: **no figure is
/// computed here**, every balance is the server's own string.

/// The Actual line: solid, day-placed, kept apart from the projections and in the second accent.
/// Every point is placed by its own day, exactly as the server returned it. Null before there is a
/// line to draw (fewer than two points).
ChartSeries? actualSeries(PlanHistory? history, Formats f) {
  if (history == null || !history.hasActualLine) return null;
  final first = history.points.first;
  final last = history.points.last;
  final name = f.message(const Said('debt.history.actual'));
  return ChartSeries(
    id: '${history.currency}-actual',
    name: name,
    said: f.message(
      Said('debt.history.actualSaid', {
        'from': f.money(first.balance, history.currency),
        'fromDate': f.date(CalendarDate.parse(first.day)),
        'to': f.money(last.balance, history.currency),
        'toDate': f.date(CalendarDate.parse(last.day)),
      }),
    ),
    compared: false,
    apart: true,
    accent2: true,
    points: [
      for (final p in history.points) ChartPoint(p.day.substring(0, 7), p.balance, day: p.day),
    ],
  );
}

/// A projection placed on days: each month on its first day, except that nothing is placed before
/// [today] — the first point is what is owed now, so it starts the line at today. Placement only.
///
/// A month already over is not a projection: stacking several on today would draw a cliff there.
/// Only the latest of them is kept, and only when no point opens this month, so the line still
/// starts at today. (The web's `projectionPoints`, rule for rule.)
List<ChartPoint> projectionPoints(List<SeriesPoint> points, String today) {
  final current = today.substring(0, 7);
  final past = [
    for (final p in points)
      if (p.month.compareTo(current) < 0) p,
  ];
  final opensThisMonth = points.any((p) => p.month == current);
  final kept = opensThisMonth || past.isEmpty ? const <SeriesPoint>[] : [past.last];
  return [
    for (final p in [
      ...kept,
      for (final p in points)
        if (p.month.compareTo(current) >= 0) p,
    ])
      ChartPoint(p.month, p.balance, day: _later('${p.month}-01', today)),
  ];
}

String _later(String first, String today) => first.compareTo(today) > 0 ? first : today;

/// Today's own marker: a labelled vertical line, short on the plot and in full in the list.
ChartMarker todayMarker(String today, Formats f) {
  final label = f.message(const Said('debt.history.today'));
  return ChartMarker(today.substring(0, 7), label, day: today, short: label);
}

/// One marker per milestone, oldest first. Worded from the response's own fields, and always with
/// its date, because the list under the chart is what a screen reader has of the timeline.
List<ChartMarker> milestoneMarkers(List<PlanMilestone> milestones, String currency, Formats f) => [
  for (final m in milestones)
    ChartMarker(
      m.day.substring(0, 7),
      f.message(
        m.kind == PlanMilestoneKind.paidOff
            ? Said('debt.history.paidOffOn', {
                'name': m.debtName ?? '',
                'date': f.date(CalendarDate.parse(m.day)),
              })
            : Said('debt.history.changedOn', {
                'change': planChangeSaid(m, currency, f),
                'date': f.date(CalendarDate.parse(m.day)),
              }),
      ),
      day: m.day,
    ),
];

/// *"Switched to snowball"*, *"Monthly total $645.00 → $745.00"*, or both. The server reports the
/// strategy and the monthly total before and after; there is no extra, because a snapshot does not
/// store it.
String planChangeSaid(PlanMilestone m, String currency, Formats f) {
  final parts = <String>[];
  final strategy = m.strategy;
  final known = strategy == null ? null : Strategy.parse(strategy);
  final strategyMoved =
      known != null && m.previousStrategy != null && strategy != m.previousStrategy;
  final totalMoved =
      m.monthlyAmount != null &&
      m.previousMonthlyAmount != null &&
      !sameAmount(m.monthlyAmount!, m.previousMonthlyAmount!);
  if (strategyMoved) parts.add(f.message(Said('debt.history.switched.${known.wire}')));
  if (totalMoved) {
    parts.add(
      f.message(
        Said('debt.history.monthly', {
          'from': f.money(m.previousMonthlyAmount!, currency),
          'to': f.money(m.monthlyAmount!, currency),
        }),
      ),
    );
  }
  if (parts.isEmpty) {
    // Neither moved, so the server's only remaining reason is a custom order.
    parts.add(
      f.message(
        Said(strategy == 'CUSTOM' ? 'debt.history.orderChanged' : 'debt.history.planChanged'),
      ),
    );
  }
  return parts.join(' · ');
}

/// The months shown by default under the chart; the rest are one tap away.
const int paidMonthsShown = 12;

/// Passed months, most recent first. The server sends oldest first; the list sent is not touched.
List<PlanMonthPaid> paidMostRecentFirst(List<PlanMonthPaid> rows) => rows.reversed.toList();

/// Today as `YYYY-MM-DD`: the server's own (the last point of the history, which is live), else the
/// viewer's calendar. A date is a calendar question, not money.
String todayOf(PlanHistory? history, DateTime now) {
  final last = history == null || history.points.isEmpty ? null : history.points.last;
  return last?.day ?? CalendarDate.of(now).iso;
}

/// What *Balance to zero* says about the past: its note, its range switch and what was paid.
final class HistoryView {
  const HistoryView({
    required this.note,
    required this.ranges,
    required this.paid,
    required this.paidTotal,
    required this.paidCapped,
  });

  /// A sentence under the chart: where the line starts, or why there is none yet.
  final Said? note;

  /// The range switch is offered once there is a line to range over.
  final bool ranges;

  /// Passed months, most recent first, capped unless the household asked for all of them.
  final List<PlanMonthPaid> paid;
  final int paidTotal;
  final bool paidCapped;
}

HistoryView historyViewOf(PlanHistory history, {required bool paidAll, required Formats f}) {
  final all = paidMostRecentFirst(history.paidByMonth);
  final Said? note;
  final startsOn = history.startsOn;
  if (startsOn == null) {
    note = const Said('debt.history.noHistory');
  } else if (history.startsWith case final PlanStart start) {
    final date = f.date(CalendarDate.parse(startsOn));
    note = start.isDebt
        ? Said('debt.history.startsDebt', {'date': date, 'name': start.name!})
        : Said('debt.history.startsPlan', {'date': date});
  } else {
    note = null;
  }
  return HistoryView(
    note: note,
    ranges: startsOn != null,
    paid: paidAll ? all : all.take(paidMonthsShown).toList(),
    paidTotal: all.length,
    paidCapped: all.length > paidMonthsShown,
  );
}
