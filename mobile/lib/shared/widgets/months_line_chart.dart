import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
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
  const ChartPoint(this.month, this.amount, {this.day, this.at});

  final String month;
  final String amount;

  /// `YYYY-MM-DD`. Optional: when **every point of every line** has a valid one, the chart is
  /// placed by day instead of by month, so a daily series is drawn as it was recorded. One point
  /// without it returns the whole chart to months, never half on each scale.
  final String? day;

  /// The reading's own instant (ISO 8601). When **every point of every line** has a valid one the
  /// chart is placed by the minute, so a week of readings is a line and not a column per day. One
  /// point without it returns the chart to days (or months). Needs [day] on every point too, so the
  /// axis can still write dates.
  final String? at;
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
    this.apart = false,
    this.accent2 = false,
    this.color,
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

  /// A line that is not one of the answers being compared — what actually happened, against the
  /// projections that follow it. Drawn and keyed on its own, and **never folded into projections
  /// that coincide**: one stroke standing for "Actual and Avalanche" would claim the past agrees
  /// with the future.
  final bool apart;

  /// Drawn in the second accent, so the line that happened is told apart from the projection that
  /// continues it by more than its place (the web's `tone: 'accent-2'`).
  final bool accent2;

  /// This line's own colour (a metal's), for the stroke and its key. Null draws the chart's usual
  /// accent. The colour never stands alone: the name is on the chart and the key as well.
  final Color? color;
}

/// An optional vertical mark — a payoff month — and its label.
@immutable
final class ChartMarker {
  const ChartMarker(this.month, this.label, {this.day, this.short});

  final String month;
  final String label;

  /// What is written on the plot in place of the mark's number — "Today". Already translated, and
  /// short; the full [label] is still listed under the chart.
  final String? short;

  /// `YYYY-MM-DD`, for a mark that falls on a day ("Today"). Used when the chart is placed by day;
  /// without it a mark on a day-placed chart sits on the first of its month.
  final String? day;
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
    this.apart = false,
    this.accent2 = false,
    this.color,
  });

  final String id;
  final List<Offset> points;
  final bool compared;
  final bool baseline;
  final bool apart;
  final bool accent2;
  final Color? color;
}

/// How the vertical axis is drawn.
enum ChartScale {
  /// Every line against a baseline of zero, as the debt plan does (the default).
  zero,

  /// Fitted to the values, padded by a tenth and rounded to readable steps, negatives allowed — for
  /// a figure such as net worth that moves in a narrow band or below zero. It labels its highest
  /// and lowest values (and zero where the line crosses it), so it is never mistaken for a scale
  /// that starts at zero.
  fit,
}

/// A value written beside a fitted plot, at the height of the value it names: [y] is a fraction
/// down the plot, [amount] the server's own string.
@immutable
final class YLabel {
  const YLabel(this.y, this.amount);

  final double y;
  final String amount;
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
    this.byDay = false,
    this.firstDay,
    this.lastDay,
    this.fit = false,
    this.zeroY,
    this.yLabels = const [],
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

  /// Placed by day rather than by month; [firstDay] and [lastDay] are then the ends.
  final bool byDay;
  final CalendarDate? firstDay;
  final CalendarDate? lastDay;

  /// A fitted scale: no bottom baseline, and [yLabels] say where it starts.
  final bool fit;

  /// Where zero falls (0–1 down the plot) when a fitted range crosses it, else null.
  final double? zeroY;

  /// The highest and lowest values, and zero where it is crossed. Empty unless [fit].
  final List<YLabel> yLabels;
}

/// The plot for [series] and [marker], or null when nothing can be drawn: no line with two
/// plottable points, every balance zero (zero scale), or a single month or day. A chart of nothing
/// is not drawn; the page says why instead.
ChartPlot? plotOf(
  List<ChartSeries> series,
  ChartMarker? marker, {
  List<ChartMarker> markers = const [],
  ChartScale scale = ChartScale.zero,
}) {
  final fit = scale == ChartScale.fit;
  final largest = fit ? _highest(series) : _largest(series);
  if (largest == null) return null;
  final extents = fit ? _fitExtents(series) : null;
  if (fit && extents == null) return null;
  // The lines that answer the question, which are the ones that can coincide. A baseline is what
  // they are measured against, and a line kept apart is what happened, not an answer.
  final answers = [
    for (final line in series)
      if (!line.baseline && !line.apart) line,
  ];
  final coincident =
      !fit &&
      answers.length > 1 &&
      answers.every((line) => _coincide(answers.first, line, largest));

  // One axis for every line, in MONTHS (or DAYS, when every point says its day), not point
  // indices: a short line drawn "index out of count" would appear to reach zero at the far right,
  // and the chart would contradict the page. By day only when every point of every line has one.
  final byDay =
      series.any((line) => line.points.isNotEmpty) &&
      series.every((line) => line.points.every((point) => _dayOrdinal(point.day) != null));
  final byInstant =
      byDay &&
      series.every((line) => line.points.every((point) => _instantOrdinal(point.at) != null));
  // Minutes in an instant chart, so a day is [perDay] of them; days or months otherwise.
  final perDay = byInstant ? _minutesPerDay : 1;
  int? ordinalOf(ChartPoint point) => byInstant
      ? _instantOrdinal(point.at)
      : byDay
      ? _dayOrdinal(point.day)
      : YearMonth.tryParse(point.month)?.ordinal;
  int? first;
  int? last;
  for (final line in series) {
    for (final point in line.points) {
      final ordinal = ordinalOf(point);
      if (ordinal == null) continue;
      if (first == null || ordinal < first) first = ordinal;
      if (last == null || ordinal > last) last = ordinal;
    }
  }
  if (first == null || last == null || first == last) return null;
  final span = last - first;

  final lines = <PlottedLine>[];
  final drawn = coincident
      ? [
          ...series.where((line) => line.apart),
          answers.first,
          ...series.where((line) => line.baseline),
        ]
      : series;
  for (final line in drawn) {
    if (line.points.length < 2) continue;
    final points = <Offset>[];
    for (final point in line.points) {
      final y = extents == null
          ? _zeroScaled(point.amount, largest)
          : _fitted(point.amount, extents);
      final ordinal = ordinalOf(point);
      if (y == null || ordinal == null) continue;
      points.add(Offset((ordinal - first) / span, y));
    }
    if (points.length >= 2) {
      lines.add(
        PlottedLine(
          id: line.id,
          points: points,
          compared: line.compared,
          baseline: line.baseline,
          apart: line.apart,
          accent2: line.accent2,
          color: line.color,
        ),
      );
    }
  }
  if (lines.isEmpty) return null;

  final markOrdinal = marker == null ? null : _markOrdinal(marker, byDay, perDay);
  final markerX = markOrdinal == null || markOrdinal < first || markOrdinal > last
      ? null
      : (markOrdinal - first) / span;
  final crosses = extents != null && extents.lo < 0 && extents.hi > 0;
  return ChartPlot(
    lines: lines,
    firstMonth: byDay ? YearMonth.of(_dayOf(first ~/ perDay)) : _monthOf(first),
    lastMonth: byDay ? YearMonth.of(_dayOf(last ~/ perDay)) : _monthOf(last),
    coincident: coincident,
    markerX: markerX,
    markers: _placed(markers, byDay, perDay, first, last, span),
    byDay: byDay,
    firstDay: byDay ? _dayOf(first ~/ perDay) : null,
    lastDay: byDay ? _dayOf(last ~/ perDay) : null,
    fit: fit,
    zeroY: crosses ? _fitted('0', extents) : null,
    yLabels: extents == null ? const [] : _yLabels(series, extents),
  );
}

/// Zero-based: a fraction of the largest value, clamped at the baseline. An overpaid debt goes
/// below zero, and the chart shows it reaching zero; the figure itself is reported in words.
double? _zeroScaled(String amount, String largest) {
  final fraction = amountFraction(amount, largest);
  return fraction == null ? null : 1.0 - math.max<double>(0, math.min<double>(1, fraction));
}

/// Fitted: where the amount falls between the scale's lowest and highest, down from the top.
double? _fitted(String amount, ({double lo, double hi}) extents) {
  final value = plotValue(amount);
  return value == null ? null : 1.0 - (value - extents.lo) / (extents.hi - extents.lo);
}

/// The lowest and highest amounts on the chart, as the strings the server sent.
({String min, String max})? _extremes(List<ChartSeries> series) {
  String? min;
  String? max;
  for (final line in series) {
    for (final point in line.points) {
      if (signOf(point.amount) == null) continue;
      if (min == null || (compareWire(point.amount, min) ?? 0) < 0) min = point.amount;
      if (max == null || (compareWire(point.amount, max) ?? 0) > 0) max = point.amount;
    }
  }
  return min == null || max == null ? null : (min: min, max: max);
}

/// Any plottable amount at all: a fitted chart has a shape even when every value is negative.
String? _highest(List<ChartSeries> series) => _extremes(series)?.max;

/// The fitted scale: the values' range padded by a tenth each way and rounded outwards to a
/// readable step (1, 2 or 5 times a power of ten). It never reaches across zero unless the values
/// do, so an all-positive line does not grow a zero line. Display geometry, not money.
({double lo, double hi})? _fitExtents(List<ChartSeries> series) {
  final found = _extremes(series);
  final min = found == null ? null : plotValue(found.min);
  final max = found == null ? null : plotValue(found.max);
  if (min == null || max == null) return null;
  final spread = max - min;
  final pad = spread > 0 ? spread * 0.1 : math.max(max.abs() * 0.1, 1);
  final rawLo = min - pad;
  final rawHi = max + pad;
  final step = _niceStep((rawHi - rawLo) / 4);
  var lo = (rawLo / step).floorToDouble() * step;
  var hi = (rawHi / step).ceilToDouble() * step;
  if (min >= 0) lo = math.max(lo, 0);
  if (max <= 0) hi = math.min(hi, 0);
  return (lo: lo, hi: hi);
}

/// The step for about four divisions of a range: 1, 2 or 5 times a power of ten.
double _niceStep(double rough) {
  // The power of ten at or below [rough], by steps: no logarithm to be a hair off on 1000.
  var magnitude = 1.0;
  while (magnitude * 10 <= rough) {
    magnitude *= 10;
  }
  while (magnitude > rough) {
    magnitude /= 10;
  }
  final ratio = rough / magnitude;
  return (ratio <= 1
          ? 1
          : ratio <= 2
          ? 2
          : ratio <= 5
          ? 5
          : 10) *
      magnitude;
}

/// The highest and lowest values written beside a fitted plot, and zero where it is crossed — unless
/// a value label already sits where its own words would collide.
List<YLabel> _yLabels(List<ChartSeries> series, ({double lo, double hi}) extents) {
  final found = _extremes(series);
  if (found == null) return const [];
  final labels = <YLabel>[];
  final top = _fitted(found.max, extents);
  final bottom = _fitted(found.min, extents);
  if (top != null) labels.add(YLabel(top, found.max));
  if (bottom != null && compareWire(found.min, found.max) != 0) {
    labels.add(YLabel(bottom, found.min));
  }
  if (extents.lo < 0 && extents.hi > 0) {
    final zero = _fitted('0', extents);
    if (zero != null && labels.every((label) => (label.y - zero).abs() > 0.1)) {
      labels.add(YLabel(zero, '0'));
    }
  }
  return labels;
}

final RegExp _dayWire = RegExp(r'^(\d{4})-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$');

/// `2027-04-09` as a count of days, for placing a point along a day axis. Null if it is not one.
int? _dayOrdinal(String? day) {
  final match = day == null ? null : _dayWire.firstMatch(day);
  if (match == null) return null;
  final year = int.parse(match.group(1)!);
  final month = int.parse(match.group(2)!);
  final date = int.parse(match.group(3)!);
  final utc = DateTime.utc(year, month, date);
  // 2027-02-30 rolls into March: not a day.
  if (utc.month != month || utc.day != date) return null;
  return utc.millisecondsSinceEpoch ~/ Duration.millisecondsPerDay;
}

const int _minutesPerDay = 24 * 60;

/// An ISO 8601 instant as whole minutes since the epoch, for placing a reading along an instant
/// axis. Null if it is not one, or has no zone: an instant without one is the phone's guess.
int? _instantOrdinal(String? at) {
  if (at == null || !RegExp(r'(Z|[+-]\d{2}:?\d{2})$').hasMatch(at)) return null;
  final parsed = DateTime.tryParse(at);
  return parsed == null
      ? null
      : parsed.toUtc().millisecondsSinceEpoch ~/ Duration.millisecondsPerMinute;
}

CalendarDate _dayOf(int ordinal) {
  final utc = DateTime.fromMillisecondsSinceEpoch(
    ordinal * Duration.millisecondsPerDay,
    isUtc: true,
  );
  return CalendarDate(utc.year, utc.month, utc.day);
}

YearMonth _monthOf(int ordinal) => YearMonth(ordinal ~/ 12, ordinal % 12 + 1);

/// A marker's place on whichever axis the chart uses: its day if it has one, else its month's first.
int? _markOrdinal(ChartMarker mark, bool byDay, int perDay) {
  if (!byDay) return YearMonth.tryParse(mark.month)?.ordinal;
  final day = _dayOrdinal(mark.day ?? '${mark.month}-01');
  return day == null ? null : day * perDay;
}

/// Each marker on the axis, in order. On the plot a marker is labelled with its number in
/// the list under the chart, since names run into each other at a phone's width. Marks within
/// [sharedMark] of each other share one label ("4, 5"), and labels alternate between two rows.
List<PlacedMarker> _placed(
  List<ChartMarker> markers,
  bool byDay,
  int perDay,
  int first,
  int last,
  int span,
) {
  final placed = <(double, int, String)>[];
  for (var i = 0; i < markers.length; i++) {
    final ordinal = _markOrdinal(markers[i], byDay, perDay);
    if (ordinal == null || ordinal < first || ordinal > last) continue;
    placed.add(((ordinal - first) / span, i + 1, markers[i].short ?? '${i + 1}'));
  }
  placed.sort((a, b) => a.$1 != b.$1 ? a.$1.compareTo(b.$1) : a.$2.compareTo(b.$2));
  final result = <PlacedMarker>[];
  var groups = 0;
  for (var i = 0; i < placed.length;) {
    var j = i + 1;
    while (j < placed.length && placed[j].$1 - placed[i].$1 < sharedMark) {
      j++;
    }
    final label = [for (var k = i; k < j; k++) placed[k].$3].join(', ');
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
///
/// [scale] `fit` is opt-in; [compact] is a sparkline: the line (and a fitted scale's zero line)
/// alone, with [label] as its whole accessible name.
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
    this.scale = ChartScale.zero,
    this.yFormat,
    this.compact = false,
    this.showKey = true,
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

  /// Two rows of marker labels above the plot, so no label covers a line. At least this tall; at a
  /// large text size each row grows to hold its label ([_bandFor]).
  static const double markerBand = SpaceTokens.s4 * 2;
  final String assumption;
  final String unavailable;

  /// What to say when the lines coincide. Supplied always; used only if they do.
  final String coincidentLabel;

  /// The vertical scale. A fitted one labels its values with [yFormat].
  final ChartScale scale;

  /// Writes an amount for a fitted scale's label, in the reader's locale. Used only by `fit`.
  final String Function(String wire)? yFormat;

  /// A sparkline: no labels, legend or notes, and a shorter plot.
  final bool compact;

  /// Whether the legend is drawn under the plot. False for a chart that is one line under a heading
  /// which already names it.
  final bool showKey;

  /// The plot's height: five of the largest space step, the web's 11rem.
  static const double height = SpaceTokens.s8 * 5;

  /// A sparkline's height: the web's 3rem.
  static const double compactHeight = SpaceTokens.s8 * 1.5;

  @override
  Widget build(BuildContext context) {
    final plot = plotOf(series, marker, markers: markers, scale: scale);
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.muted);
    final locale = Localizations.localeOf(context).toString();
    if (plot == null) {
      if (compact) return const SizedBox.shrink();
      return Semantics(
        label: [label, ...series.map((s) => s.said)].join(' '),
        child: CardNote(unavailable),
      );
    }
    final rtl = Directionality.of(context) == TextDirection.rtl;
    final amountRtl = context.amountDirection == TextDirection.rtl;
    final labelStyle = (text.labelSmall ?? const TextStyle()).copyWith(color: c.muted);
    final scaler = MediaQuery.textScalerOf(context);
    final format = yFormat ?? (String wire) => wire;
    final yLabels = compact
        ? const <(double, String)>[]
        : [for (final l in plot.yLabels) (l.y, format(l.amount))];
    if (compact) {
      return Semantics(
        label: label,
        image: true,
        excludeSemantics: true,
        child: SizedBox(
          height: compactHeight,
          child: CustomPaint(
            size: Size.infinite,
            painter: _ChartPainter(
              plot: plot,
              rtl: rtl,
              line: c.accentText,
              compared: c.muted,
              baseline: c.divider,
              mark: c.accent2,
              yLabels: yLabels,
              amountRtl: amountRtl,
            ),
          ),
        ),
      );
    }
    final band = plot.markers.isEmpty ? 0.0 : _bandFor(labelStyle, scaler);
    final coincident = plot.coincident && coincidentLabel.isNotEmpty;
    final description = [
      label,
      ...series.map((s) => s.said),
      if (coincident) coincidentLabel,
      ?marker?.label,
    ].join(' ');
    final firstLabel = plot.firstDay?.medium(locale) ?? plot.firstMonth.long(locale);
    final lastLabel = plot.lastDay?.medium(locale) ?? plot.lastMonth.long(locale);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Semantics(
          label: description,
          image: true,
          excludeSemantics: true,
          child: SizedBox(
            height: height + band,
            child: CustomPaint(
              size: Size.infinite,
              painter: _ChartPainter(
                plot: plot,
                rtl: rtl,
                line: c.accentText,
                compared: c.muted,
                baseline: c.divider,
                mark: c.accent2,
                band: band,
                labelStyle: labelStyle,
                textScaler: scaler,
                yLabels: yLabels,
                amountRtl: amountRtl,
              ),
            ),
          ),
        ),
        const SizedBox(height: SpaceTokens.s1),
        // A fitted plot starts after its value labels, so its end labels start there too.
        LayoutBuilder(
          builder: (context, box) {
            final gutter = _gutter(
              _yPainters(yLabels, labelStyle, scaler, amountRtl, box.maxWidth),
              box.maxWidth,
            );
            return Padding(
              padding: EdgeInsetsDirectional.only(start: gutter),
              child: ExcludeSemantics(
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  // Flexible, so two long month names at a large text size wrap rather than
                  // overflow: "August 2026" and "November 2030" at 2× did not fit a phone's width.
                  children: [
                    Flexible(child: Text(firstLabel, style: muted)),
                    const SizedBox(width: SpaceTokens.s2),
                    Flexible(
                      child: Text(lastLabel, style: muted, textAlign: TextAlign.end),
                    ),
                  ],
                ),
              ),
            );
          },
        ),
        if (showKey) const SizedBox(height: SpaceTokens.s2),
        if (showKey)
          ExcludeSemantics(
            child: Wrap(
              spacing: SpaceTokens.s4,
              runSpacing: SpaceTokens.s2,
              children: [
                if (coincident) ...[
                  for (final s in series.where((s) => s.apart))
                    _Key(name: s.name, compared: false, accent2: s.accent2, color: s.color),
                  _Key(
                    name: series
                        .where((s) => !s.baseline && !s.apart)
                        .map((s) => s.name)
                        .join(' · '),
                    compared: false,
                  ),
                  for (final s in series.where((s) => s.baseline))
                    _Key(name: s.name, compared: true, baseline: true),
                ] else
                  for (final s in series)
                    _Key(
                      name: s.name,
                      compared: s.compared,
                      baseline: s.baseline,
                      accent2: s.accent2,
                      color: s.color,
                    ),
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

/// The height of the marker band: two rows, each tall enough for a label at the reader's text size,
/// so a large type setting does not stack one row's words over the other's.
double _bandFor(TextStyle style, TextScaler scaler) {
  final row = scaler.scale((style.fontSize ?? 12) * (style.height ?? 1.3));
  return math.max(MonthsLineChart.markerBand, row * 2);
}

/// The value labels of a fitted scale, laid out: one line each, never wider than 40% of the chart.
/// They are amounts, so they read in the language's direction ([amountRtl]) wherever the layout
/// puts them.
List<(double, TextPainter)> _yPainters(
  List<(double, String)> labels,
  TextStyle style,
  TextScaler scaler,
  bool amountRtl,
  double width,
) => [
  for (final (y, text) in labels)
    (
      y,
      TextPainter(
        text: TextSpan(text: text, style: style),
        // The language's direction, not the layout's: "-$2,968.42" must not become "$2,968.42-".
        textDirection: amountRtl ? TextDirection.rtl : TextDirection.ltr,
        textScaler: scaler,
        maxLines: 1,
        ellipsis: '…',
      )..layout(maxWidth: width * 0.4),
    ),
];

/// Room the value labels take beside the plot: the widest, and a gap. Zero with no labels.
double _gutter(List<(double, TextPainter)> painters, double width) {
  if (painters.isEmpty) return 0;
  final widest = painters.map((p) => p.$2.width).reduce(math.max);
  return math.min(widest, width * 0.4) + SpaceTokens.s2;
}

/// A legend key: a short stroke the same weight and dash as its line.
class _Key extends StatelessWidget {
  const _Key({
    required this.name,
    required this.compared,
    this.baseline = false,
    this.accent2 = false,
    this.color,
  });

  final String name;
  final bool compared;
  final bool baseline;
  final bool accent2;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        CustomPaint(
          size: const Size(SpaceTokens.s6, SpaceTokens.s2),
          painter: _KeyPainter(
            color: color ?? (compared || baseline ? c.muted : (accent2 ? c.accent2 : c.accentText)),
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
    this.yLabels = const [],
    this.amountRtl = false,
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

  /// A fitted scale's value labels (fraction down the plot, text), written beside the plot at the
  /// start of the reading direction.
  final List<(double, String)> yLabels;

  /// Whether the language reads right to left, which is how an amount is written.
  final bool amountRtl;

  Offset _at(Offset fraction, Size size) {
    final x = rtl ? 1 - fraction.dx : fraction.dx;
    return Offset(x * size.width, fraction.dy * size.height);
  }

  @override
  void paint(Canvas whole, Size full) {
    final labels = _yPainters(yLabels, labelStyle, textScaler, amountRtl, full.width);
    final gutter = _gutter(labels, full.width);
    final plotWidth = full.width - gutter;
    whole
      ..save()
      // The labels sit at the reading direction's start: left, or right when mirrored.
      ..translate(rtl ? 0 : gutter, 0);
    if (band > 0) _paintMarkers(whole, Size(plotWidth, full.height));
    whole
      ..save()
      ..translate(0, band);
    _paintPlot(whole, Size(plotWidth, full.height - band));
    whole
      ..restore()
      ..restore();
    for (final (y, painter) in labels) {
      final centre = band + y * (full.height - band);
      final room = math.max<double>(0, full.height - painter.height);
      final top = math.min<double>(room, math.max<double>(0, centre - painter.height / 2));
      final left = rtl ? plotWidth + SpaceTokens.s2 : gutter - SpaceTokens.s2 - painter.width;
      painter.paint(whole, Offset(left, top));
    }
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
    // A fitted scale does not start at zero, so it draws no floor to be mistaken for one.
    if (!plot.fit) {
      canvas.drawLine(
        Offset(0, size.height),
        Offset(size.width, size.height),
        Paint()
          ..color = baseline
          ..strokeWidth = 1,
      );
    }
    final zeroY = plot.zeroY;
    if (zeroY != null) {
      final y = zeroY * size.height;
      _stroke(
        canvas,
        [Offset(0, y), Offset(size.width, y)],
        Paint()
          ..color = compared
          ..strokeWidth = 1,
        dash: (4, 3),
      );
    }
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
      ...plot.lines.where((l) => l.apart),
      ...plot.lines.where((l) => !l.compared && !l.baseline && !l.apart),
    ];
    for (final drawn in ordered) {
      final muted = drawn.compared || drawn.baseline;
      final paint = Paint()
        ..color = drawn.color ?? (muted ? compared : (drawn.accent2 ? mark : line))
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
      old.mark != mark ||
      old.compared != compared ||
      old.labelStyle != labelStyle ||
      old.band != band ||
      old.textScaler != textScaler ||
      old.yLabels.length != yLabels.length ||
      !_sameLabels(old.yLabels, yLabels);
}

bool _sameLabels(List<(double, String)> a, List<(double, String)> b) {
  for (var i = 0; i < a.length; i++) {
    if (a[i] != b[i]) return false;
  }
  return true;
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
