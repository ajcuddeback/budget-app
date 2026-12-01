import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:material_ui/material_ui.dart';

/// Lines over months, drawn from the server's figures — the web's shared `line-chart`, on a canvas.
///
/// **No charting package** (none is needed to draw a polyline). Three rules carry over unchanged:
///
/// - **It plots what it is given and never resamples.** The server already thinned a long line
///   and reported its stride; the page says the stride in words.
/// - **No amount is parsed into a number.** Each point becomes a dimensionless ratio of the largest
///   value on the chart, computed exactly ([amountFraction]); the figures the chart *states* are
///   the server's own strings, in the sentences the page composes.
/// - **It is readable without seeing it**: one semantics node carries the chart's name and each
///   line's own sentence — the same dates and totals the picture shows.

/// One point: what was owed at the start of [month] (`YYYY-MM`), as the wire amount.
@immutable
final class ChartPoint {
  const ChartPoint(this.month, this.amount);

  final String month;
  final String amount;
}

/// One line. [said] is its text alternative, already translated by the page.
@immutable
final class ChartSeries {
  const ChartSeries({
    required this.id,
    required this.name,
    required this.said,
    required this.points,
    required this.compared,
    this.baseline = false,
  });

  final String id;
  final String name;
  final String said;
  final List<ChartPoint> points;

  /// The comparison: drawn lighter **and** dashed, never told apart by colour alone.
  final bool compared;

  /// What the other lines are measured against (a plan at its minimums), not another answer:
  /// drawn finer and more finely dashed than a comparison, keyed on its own, and never folded into
  /// the lines that coincide.
  final bool baseline;
}

/// An optional vertical mark — a payoff month — and its label.
@immutable
final class ChartMarker {
  const ChartMarker(this.month, this.label);

  final String month;
  final String label;
}

/// One of [MonthsLineChart.markers], placed: where its month falls (0–1), whether its label is
/// drawn on the plot, and on which of the two label rows.
@immutable
final class PlacedMarker {
  const PlacedMarker({
    required this.x,
    required this.label,
    required this.labelled,
    required this.row,
  });

  final double x;

  /// The marker's number in the list under the chart, or the numbers of the marks it shares a
  /// label with.
  final String label;

  /// Of marks sharing a label, the first carries it on the plot; every one is in the list below.
  final bool labelled;
  final int row;
}

/// Closer than this, as a share of the plot's width, and two marks share one label. A display
/// threshold only.
const double sharedMark = 0.04;

/// How close two lines have to be before drawing both is a lie: 0.5% of the largest value, under
/// a pixel at this height. A **display** threshold only — the figures are unchanged and both
/// sentences stay in the text alternative. All lines or none collapse.
const double coincidentTolerance = 0.005;

/// One drawn line: points as fractions of the plot, x along the months and y down from the top.
@immutable
final class PlottedLine {
  const PlottedLine({
    required this.id,
    required this.points,
    required this.compared,
    this.baseline = false,
  });

  final String id;
  final List<Offset> points;
  final bool compared;
  final bool baseline;
}

/// The geometry, and the only place a figure becomes a number.
@immutable
final class ChartPlot {
  const ChartPlot({
    required this.lines,
    required this.firstMonth,
    required this.lastMonth,
    required this.coincident,
    this.markerX,
    this.markers = const [],
  });

  final List<PlottedLine> lines;
  final YearMonth firstMonth;
  final YearMonth lastMonth;

  /// Every line within [coincidentTolerance] of the first: drawn once, keyed once.
  final bool coincident;

  /// Where the marker's month falls, 0–1, or null when it is off the chart.
  final double? markerX;

  /// Each payoff mark on the chart, left to right.
  final List<PlacedMarker> markers;
}

/// The plot for [series] and [marker], or null when nothing can be drawn: no line with two
/// plottable points, every balance zero, or a single month. A chart of nothing is not drawn; the
/// page says why instead.
ChartPlot? plotOf(
  List<ChartSeries> series,
  ChartMarker? marker, {
  List<ChartMarker> markers = const [],
}) {
  final largest = _largest(series);
  if (largest == null) return null;
  final answers = [
    for (final line in series)
      if (!line.baseline) line,
  ];
  final coincident =
      answers.length > 1 && answers.every((line) => _coincide(answers.first, line, largest));

  // One axis for every line, in MONTHS, not point indices: a short line drawn "index out of count"
  // would appear to reach zero at the far right, and the chart would contradict the page.
  YearMonth? first;
  YearMonth? last;
  for (final line in series) {
    for (final point in line.points) {
      final month = YearMonth.tryParse(point.month);
      if (month == null) continue;
      if (first == null || month < first) first = month;
      if (last == null || month > last) last = month;
    }
  }
  if (first == null || last == null || first == last) return null;
  final span = first.monthsUntil(last);

  final lines = <PlottedLine>[];
  final drawn = coincident ? [answers.first, ...series.where((line) => line.baseline)] : series;
  for (final line in drawn) {
    if (line.points.length < 2) continue;
    final points = <Offset>[];
    for (final point in line.points) {
      final fraction = amountFraction(point.amount, largest);
      final month = YearMonth.tryParse(point.month);
      if (fraction == null || month == null) continue;
      // Clamped at the baseline: an overpaid debt is shown reaching zero, and said in words.
      final y = 1.0 - math.max<double>(0, math.min<double>(1, fraction));
      points.add(Offset(first.monthsUntil(month) / span, y));
    }
    if (points.length >= 2) {
      lines.add(
        PlottedLine(id: line.id, points: points, compared: line.compared, baseline: line.baseline),
      );
    }
  }
  if (lines.isEmpty) return null;

  final mark = YearMonth.tryParse(marker?.month);
  final markerX = mark == null || mark < first || mark > last
      ? null
      : first.monthsUntil(mark) / span;
  return ChartPlot(
    lines: lines,
    firstMonth: first,
    lastMonth: last,
    coincident: coincident,
    markerX: markerX,
    markers: _placed(markers, first, last, span),
  );
}

/// Each marker on the month scale, in order. On the plot a marker is labelled with its number in
/// the list under the chart, since names run into each other at a phone's width. Marks within
/// [sharedMark] of each other share one label ("4, 5"), and labels alternate between two rows.
List<PlacedMarker> _placed(List<ChartMarker> markers, YearMonth first, YearMonth last, int span) {
  final placed = <(double, int)>[];
  for (var i = 0; i < markers.length; i++) {
    final month = YearMonth.tryParse(markers[i].month);
    if (month == null || month < first || month > last) continue;
    placed.add((first.monthsUntil(month) / span, i + 1));
  }
  placed.sort((a, b) => a.$1 != b.$1 ? a.$1.compareTo(b.$1) : a.$2.compareTo(b.$2));
  final result = <PlacedMarker>[];
  var groups = 0;
  for (var i = 0; i < placed.length;) {
    var j = i + 1;
    while (j < placed.length && placed[j].$1 - placed[i].$1 < sharedMark) {
      j++;
    }
    final label = [for (var k = i; k < j; k++) placed[k].$2].join(', ');
    final row = groups++ % 2;
    for (var k = i; k < j; k++) {
      result.add(PlacedMarker(x: placed[k].$1, label: label, labelled: k == i, row: row));
    }
    i = j;
  }
  return result;
}

String? _largest(List<ChartSeries> series) {
  String? largest;
  for (final line in series) {
    for (final point in line.points) {
      if (signOf(point.amount) == null) continue;
      if (largest == null || (compareWire(point.amount, largest) ?? 0) > 0) largest = point.amount;
    }
  }
  // A chart whose largest value is zero has no shape.
  return largest != null && (signOf(largest) ?? 0) > 0 ? largest : null;
}

bool _coincide(ChartSeries left, ChartSeries right, String largest) {
  if (identical(left, right)) return true;
  if (left.points.length != right.points.length || left.points.length < 2) return false;
  for (var i = 0; i < left.points.length; i++) {
    // Same month as well as same height: two lines agreeing on balances at different dates are
    // two lines that happen to share a shape.
    if (left.points[i].month != right.points[i].month) return false;
    final here = amountFraction(left.points[i].amount, largest);
    final there = amountFraction(right.points[i].amount, largest);
    if (here == null || there == null || (here - there).abs() > coincidentTolerance) return false;
  }
  return true;
}

/// The chart, its two end labels, its legend, the marker's label and the assumption it was drawn
/// under — or, with nothing to draw, the sentence that says why, and no legend for lines nobody
/// drew.
class MonthsLineChart extends StatelessWidget {
  const MonthsLineChart({
    required this.label,
    required this.series,
    this.marker,
    this.assumption = '',
    this.unavailable = '',
    this.coincidentLabel = '',
    this.markers = const [],
    this.markersLabel = '',
    super.key,
  });

  /// The chart's accessible name, already translated — "Balance to zero".
  final String label;
  final List<ChartSeries> series;
  final ChartMarker? marker;

  /// Any number of vertical marks — each debt's payoff month. Labelled on the plot where there is
  /// room, and always listed in full under it, the list named by [markersLabel].
  final List<ChartMarker> markers;
  final String markersLabel;

  /// Two rows of marker labels above the plot, so no label covers a line.
  static const double markerBand = SpaceTokens.s4 * 2;
  final String assumption;
  final String unavailable;

  /// What to say when the lines coincide. Supplied always; used only if they do.
  final String coincidentLabel;

  /// The plot's height: five of the largest space step, the web's 11rem.
  static const double height = SpaceTokens.s8 * 5;

  @override
  Widget build(BuildContext context) {
    final plot = plotOf(series, marker, markers: markers);
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.muted);
    final locale = Localizations.localeOf(context).toString();
    if (plot == null) {
      return Semantics(
        label: [label, ...series.map((s) => s.said)].join(' '),
        child: CardNote(unavailable),
      );
    }
    final coincident = plot.coincident && coincidentLabel.isNotEmpty;
    final description = [
      label,
      ...series.map((s) => s.said),
      if (coincident) coincidentLabel,
      ?marker?.label,
    ].join(' ');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Semantics(
          label: description,
          image: true,
          excludeSemantics: true,
          child: SizedBox(
            height: height + (plot.markers.isEmpty ? 0 : markerBand),
            child: CustomPaint(
              painter: _ChartPainter(
                plot: plot,
                rtl: Directionality.of(context) == TextDirection.rtl,
                line: c.accentText,
                compared: c.muted,
                baseline: c.divider,
                mark: c.accent2,
                band: plot.markers.isEmpty ? 0 : markerBand,
                labelStyle: (text.labelSmall ?? const TextStyle()).copyWith(color: c.muted),
                textScaler: MediaQuery.textScalerOf(context),
              ),
            ),
          ),
        ),
        const SizedBox(height: SpaceTokens.s1),
        ExcludeSemantics(
          child: Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            // Flexible, so two long month names at a large text size wrap rather than overflow:
            // "August 2026" and "November 2030" at 2× did not fit a phone's width.
            children: [
              Flexible(child: Text(plot.firstMonth.long(locale), style: muted)),
              const SizedBox(width: SpaceTokens.s2),
              Flexible(
                child: Text(plot.lastMonth.long(locale), style: muted, textAlign: TextAlign.end),
              ),
            ],
          ),
        ),
        const SizedBox(height: SpaceTokens.s2),
        ExcludeSemantics(
          child: Wrap(
            spacing: SpaceTokens.s4,
            runSpacing: SpaceTokens.s2,
            children: [
              if (coincident) ...[
                _Key(
                  name: series.where((s) => !s.baseline).map((s) => s.name).join(' · '),
                  compared: false,
                ),
                for (final s in series.where((s) => s.baseline))
                  _Key(name: s.name, compared: true, baseline: true),
              ] else
                for (final s in series)
                  _Key(name: s.name, compared: s.compared, baseline: s.baseline),
            ],
          ),
        ),
        if (markers.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s2),
          // Every marker, in full and in order, whatever the plot had room to label.
          Semantics(
            label: markersLabel,
            container: true,
            child: Wrap(
              spacing: SpaceTokens.s4,
              runSpacing: SpaceTokens.s1,
              children: [
                // The number apart from the label, so the reading direction orders the two.
                for (var i = 0; i < markers.length; i++)
                  Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text('${i + 1}.', style: muted),
                      const SizedBox(width: SpaceTokens.s1),
                      Flexible(child: Text(markers[i].label, style: muted)),
                    ],
                  ),
              ],
            ),
          ),
        ],
        if (coincident) CardNote(coincidentLabel),
        if (marker != null) CardNote(marker!.label),
        if (assumption.isNotEmpty) CardNote(assumption),
      ],
    );
  }
}

/// A legend key: a short stroke the same weight and dash as its line.
class _Key extends StatelessWidget {
  const _Key({required this.name, required this.compared, this.baseline = false});

  final String name;
  final bool compared;
  final bool baseline;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        CustomPaint(
          size: const Size(SpaceTokens.s6, SpaceTokens.s2),
          painter: _KeyPainter(
            color: compared || baseline ? c.muted : c.accentText,
            dash: baseline ? (1.5, 3) : (compared ? (5, 4) : null),
          ),
        ),
        const SizedBox(width: SpaceTokens.s2),
        Flexible(child: Text(name, style: Theme.of(context).textTheme.bodySmall)),
      ],
    );
  }
}

class _KeyPainter extends CustomPainter {
  const _KeyPainter({required this.color, required this.dash});

  final Color color;
  final (double, double)? dash;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..strokeWidth = 3;
    final y = size.height / 2;
    _stroke(canvas, [Offset(0, y), Offset(size.width, y)], paint, dash: dash);
  }

  @override
  bool shouldRepaint(_KeyPainter old) => old.color != color || old.dash != dash;
}

class _ChartPainter extends CustomPainter {
  const _ChartPainter({
    required this.plot,
    required this.rtl,
    required this.line,
    required this.compared,
    required this.baseline,
    required this.mark,
    this.band = 0,
    this.labelStyle = const TextStyle(),
    this.textScaler = TextScaler.noScaling,
  });

  final ChartPlot plot;

  /// Time runs with the reading direction: mirrored, the first month is on the right.
  final bool rtl;
  final Color line;
  final Color compared;
  final Color baseline;
  final Color mark;

  /// Height above the plot that carries the payoff markers' labels.
  final double band;
  final TextStyle labelStyle;
  final TextScaler textScaler;

  Offset _at(Offset fraction, Size size) {
    final x = rtl ? 1 - fraction.dx : fraction.dx;
    return Offset(x * size.width, fraction.dy * size.height);
  }

  @override
  void paint(Canvas whole, Size full) {
    if (band > 0) _paintMarkers(whole, full);
    whole
      ..save()
      ..translate(0, band);
    _paintPlot(whole, Size(full.width, full.height - band));
    whole.restore();
  }

  /// Each payoff mark: a fine dotted line through the plot, and its label in the band above it,
  /// hung to the left of its line past the middle so it stays inside the card.
  void _paintMarkers(Canvas canvas, Size full) {
    final paint = Paint()
      ..color = mark
      ..strokeWidth = 1;
    final rowHeight = band / 2;
    for (final m in plot.markers) {
      final x = (rtl ? 1 - m.x : m.x) * full.width;
      _stroke(canvas, [Offset(x, band), Offset(x, full.height)], paint, dash: (2, 3));
      if (!m.labelled) continue;
      final text = TextPainter(
        text: TextSpan(text: m.label, style: labelStyle),
        textDirection: rtl ? TextDirection.rtl : TextDirection.ltr,
        textScaler: textScaler,
        maxLines: 1,
        ellipsis: '…',
      )..layout(maxWidth: full.width);
      final hangLeft = rtl ? m.x <= 0.5 : m.x > 0.5;
      final left = (hangLeft ? x - text.width : x).clamp(0.0, full.width - text.width);
      final top = m.row * rowHeight + (rowHeight - text.height) / 2;
      text.paint(canvas, Offset(left, top));
    }
  }

  void _paintPlot(Canvas canvas, Size size) {
    canvas.drawLine(
      Offset(0, size.height),
      Offset(size.width, size.height),
      Paint()
        ..color = baseline
        ..strokeWidth = 1,
    );
    final markerX = plot.markerX;
    if (markerX != null) {
      final x = (rtl ? 1 - markerX : markerX) * size.width;
      _stroke(
        canvas,
        [Offset(x, 0), Offset(x, size.height)],
        Paint()
          ..color = mark
          ..strokeWidth = 2,
        dash: (2, 3),
      );
    }
    // The comparison first, so the line in force is drawn over it.
    final ordered = [
      ...plot.lines.where((l) => l.baseline),
      ...plot.lines.where((l) => l.compared && !l.baseline),
      ...plot.lines.where((l) => !l.compared && !l.baseline),
    ];
    for (final drawn in ordered) {
      final muted = drawn.compared || drawn.baseline;
      final paint = Paint()
        ..color = muted ? compared : line
        ..strokeWidth = drawn.baseline ? 1.5 : (drawn.compared ? 2 : 2.5)
        ..style = PaintingStyle.stroke
        ..strokeJoin = StrokeJoin.round
        ..strokeCap = StrokeCap.round;
      _stroke(
        canvas,
        [for (final p in drawn.points) _at(p, size)],
        paint,
        dash: drawn.baseline ? (1.5, 4) : (drawn.compared ? (5, 4) : null),
      );
    }
  }

  @override
  bool shouldRepaint(_ChartPainter old) =>
      old.plot != plot ||
      old.rtl != rtl ||
      old.line != line ||
      old.compared != compared ||
      old.labelStyle != labelStyle ||
      old.band != band;
}

/// A polyline, solid or dashed (`on`, `off` in logical pixels).
void _stroke(Canvas canvas, List<Offset> points, Paint paint, {(double, double)? dash}) {
  final path = ui.Path()..moveTo(points.first.dx, points.first.dy);
  for (final p in points.skip(1)) {
    path.lineTo(p.dx, p.dy);
  }
  paint.style = PaintingStyle.stroke;
  if (dash == null) {
    canvas.drawPath(path, paint);
    return;
  }
  final (on, off) = dash;
  for (final metric in path.computeMetrics()) {
    var distance = 0.0;
    while (distance < metric.length) {
      final end = math.min(distance + on, metric.length);
      canvas.drawPath(metric.extractPath(distance, end), paint);
      distance = end + off;
    }
  }
}
