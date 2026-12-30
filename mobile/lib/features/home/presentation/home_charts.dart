import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/home/domain/home_cards.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';

/// The pieces Home draws its charts with (dashboard.md, *The month bar*). Every one takes ratios
/// worked out in `home_cards.dart` or the charts' one conversion, [plotValue]; none adds money.

/// The gap between two filled parts of a bar, so neighbours never merge (the dataviz spacer).
const double _gap = 2;

/// A part of the month bar's own chart colour (dashboard.md, *The month bar*). The four common
/// parts pass the dataviz validator all-pairs in both themes, so any two can meet when a part is
/// zero; `chart1` is never beside `chart2`. Spending past the plan is [ColorTokens.negative],
/// hatched by the painter, so it never reads as a part of the plan.
Color barPartColor(BuildContext context, BarPartKind kind) {
  final c = context.colors;
  return switch (kind) {
    BarPartKind.bills => c.chart3,
    BarPartKind.envelopes => c.chart4,
    BarPartKind.debtPayments => c.chart2,
    BarPartKind.goals => c.chart5,
    BarPartKind.investments => c.chart6,
    BarPartKind.overspent || BarPartKind.notInPlan => c.negative,
  };
}

/// A part of the month bar in words.
String barPartName(BuildContext context, BarPartKind kind) {
  final l = context.l10n;
  return switch (kind) {
    BarPartKind.bills => l.home_bar_bills,
    BarPartKind.envelopes => l.home_bar_envelopes,
    BarPartKind.debtPayments => l.home_bar_debtPayments,
    BarPartKind.goals => l.home_bar_goals,
    BarPartKind.investments => l.home_bar_investments,
    BarPartKind.overspent => l.home_bar_overspent,
    BarPartKind.notInPlan => l.home_bar_notInPlan,
  };
}

/// The month bar under the hero's headline: the month's income as one track, filled by bills,
/// envelopes, debt payments and goals, the empty end what's left. Over plan, everything past the
/// *Coming in* mark is hatched. Under it, each part by name with a small bar of its share.
///
/// The drawing is excluded from semantics; one label states every figure it draws, the bar's text
/// equivalent, as the web's hidden table does.
class MonthBarView extends StatelessWidget {
  const MonthBarView({required this.summary, required this.month, super.key});

  final PeriodSummary summary;

  /// "August", in the phone's language.
  final String month;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    if (heroCase(summary) == HeroCase.empty) {
      return CustomPaint(
        painter: _DashedEdge(color: c.lineStrong, radius: RadiusTokens.sm),
        child: Padding(
          padding: const EdgeInsetsDirectional.symmetric(
            horizontal: SpaceTokens.s4,
            vertical: SpaceTokens.s3,
          ),
          child: Text(
            l.home_bar_empty,
            textAlign: TextAlign.center,
            style: text.bodyMedium?.copyWith(color: c.ink2),
          ),
        ),
      );
    }
    final bar = monthBar(summary);
    if (bar == null) return const SizedBox.shrink();
    String money(String wire) => context.money(summary.money(wire));
    final said = [
      l.home_bar_caption(month),
      '${l.home_hero_comingIn} ${money(summary.income)}',
      for (final part in bar.parts) '${barPartName(context, part.kind)} ${money(part.amount)}',
      '${l.home_bar_leftHeading} ${money(summary.left)}',
    ].join('. ');
    final strong = text.labelMedium?.copyWith(
      fontWeight: const FontWeight(WeightTokens.bold),
      fontFeatures: const [FontFeature.tabularFigures()],
    );
    return Semantics(
      container: true,
      label: said,
      child: ExcludeSemantics(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: SpaceTokens.s1,
          children: [
            if (bar.incomeMark case final mark?)
              Align(
                alignment: AlignmentDirectional(mark * 2 - 1, 0),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  spacing: SpaceTokens.s1,
                  children: [
                    BoIcon(BoIcons.alert, color: c.negative, size: TypeScaleTokens.small),
                    Text(
                      l.home_bar_comingIn(money(summary.income)),
                      style: strong?.copyWith(color: c.negative),
                    ),
                  ],
                ),
              )
            else if (bar.left > 0)
              Align(
                alignment: AlignmentDirectional.centerEnd,
                child: Text(l.home_bar_left(money(summary.left)), style: strong),
              ),
            SizedBox(
              key: const Key('month-bar'),
              height: SpaceTokens.s6,
              child: CustomPaint(
                size: Size.infinite,
                painter: _MonthBarPainter(
                  bar: bar,
                  colors: [for (final part in bar.parts) barPartColor(context, part.kind)],
                  overFill: c.negative,
                  track: c.barTrack,
                  hatch: c.negative,
                  hatchGround: c.negativeSoft,
                  mark: c.ink,
                  rtl: Directionality.of(context) == TextDirection.rtl,
                ),
              ),
            ),
            const SizedBox(height: SpaceTokens.s2),
            LayoutBuilder(
              builder: (context, box) {
                // Two to a row while they fit: at large text, one, so no figure is cut short.
                final scale = MediaQuery.textScalerOf(context).scale(1);
                final columns = box.maxWidth / scale >= 260 ? 2 : 1;
                final width = (box.maxWidth - SpaceTokens.s5 * (columns - 1)) / columns;
                return Wrap(
                  spacing: SpaceTokens.s5,
                  runSpacing: SpaceTokens.s2,
                  children: [
                    for (final part in bar.parts)
                      SizedBox(
                        width: width,
                        child: _PartLine(
                          name: barPartName(context, part.kind),
                          amount: money(part.amount),
                          fraction: part.fraction,
                          over: part.over,
                          color: barPartColor(context, part.kind),
                        ),
                      ),
                  ],
                );
              },
            ),
          ],
        ),
      ),
    );
  }
}

/// One part under the month bar: its name, its figure, and a thin bar of its share.
class _PartLine extends StatelessWidget {
  const _PartLine({
    required this.name,
    required this.amount,
    required this.fraction,
    required this.over,
    required this.color,
  });

  final String name;
  final String amount;
  final double fraction;
  final bool over;

  /// The part's colour on the bar, repeated by its swatch and its small bar.
  final Color color;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s1,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: SpaceTokens.s2,
          children: [
            Row(
              mainAxisSize: MainAxisSize.min,
              spacing: SpaceTokens.s2,
              children: [
                _Swatch(color: color, hatched: over),
                Flexible(
                  child: Text(
                    name,
                    style: text.bodySmall?.copyWith(color: over ? c.negative : c.ink2),
                  ),
                ),
              ],
            ),
            Text(
              amount,
              textDirection: context.amountDirection,
              style: text.bodyMedium?.copyWith(
                color: over ? c.negative : c.ink,
                fontWeight: const FontWeight(WeightTokens.bold),
                fontFeatures: const [FontFeature.tabularFigures()],
              ),
            ),
          ],
        ),
        Meter(fraction: fraction, color: color, hatched: over),
      ],
    );
  }
}

class _MonthBarPainter extends CustomPainter {
  _MonthBarPainter({
    required this.bar,
    required this.colors,
    required this.overFill,
    required this.track,
    required this.hatch,
    required this.hatchGround,
    required this.mark,
    required this.rtl,
  });

  final MonthBar bar;

  /// Each part's colour, in the order of `bar.parts`.
  final List<Color> colors;
  final Color overFill;
  final Color track;
  final Color hatch;
  final Color hatchGround;
  final Color mark;
  final bool rtl;

  @override
  void paint(Canvas canvas, Size size) {
    final whole = Offset.zero & size;
    canvas
      ..save()
      ..clipRRect(RRect.fromRectAndRadius(whole, const Radius.circular(RadiusTokens.sm)))
      ..drawRect(whole, Paint()..color = track);
    double x(double from) => rtl ? size.width - from : from;
    final gaps = bar.parts.length - 1 + (bar.left > 0 ? 1 : 0);
    final room = size.width - _gap * (gaps < 0 ? 0 : gaps);
    var at = 0.0;
    for (final (i, part) in bar.parts.indexed) {
      final width = (part.fraction * room).clamp(_gap, size.width);
      final left = x(at);
      final right = x(at + width);
      final rect = Rect.fromLTRB(rtl ? right : left, 0, rtl ? left : right, size.height);
      if (part.over) {
        // Spending past the plan: hatched, one way for Overspent and the other for Not in plan.
        _hatch(canvas, rect, flip: part.kind == BarPartKind.notInPlan);
      } else {
        canvas.drawRect(rect, Paint()..color = colors[i]);
      }
      at += width + _gap;
    }
    if (bar.incomeMark case final mark?) {
      final from = x(mark * size.width);
      final past = rtl
          ? Rect.fromLTRB(0, 0, from, size.height)
          : Rect.fromLTRB(from, 0, size.width, size.height);
      canvas
        ..save()
        ..clipRect(past)
        ..drawRect(past, Paint()..color = hatchGround);
      paintHatch(canvas, past, hatch);
      canvas
        ..restore()
        ..drawRect(
          Rect.fromLTWH(from - _gap / 2, 0, _gap, size.height),
          Paint()..color = this.mark,
        );
    }
    canvas.restore();
  }

  void _hatch(Canvas canvas, Rect rect, {required bool flip}) {
    canvas
      ..save()
      ..clipRect(rect)
      ..drawRect(rect, Paint()..color = hatchGround);
    paintHatch(canvas, rect, overFill, flip: flip);
    canvas.restore();
  }

  @override
  bool shouldRepaint(_MonthBarPainter old) =>
      old.bar != bar || old.colors != colors || old.track != track || old.rtl != rtl;
}

/// A thin bar: [fraction] of the track filled, rounded ends. Hidden from semantics by the caller,
/// whose words already say what it draws. [outlined] draws the over-budget outline instead.
class Meter extends StatelessWidget {
  const Meter({
    required this.fraction,
    required this.color,
    this.height = SizeTokens.barH,
    this.outlined = false,
    this.hatched = false,
    super.key,
  });

  final double fraction;
  final Color color;
  final double height;
  final bool outlined;

  /// Spending past the plan: [color] in diagonal stripes, as on the month bar.
  final bool hatched;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final radius = BorderRadius.circular(RadiusTokens.pill);
    if (outlined) {
      return Container(
        height: height,
        decoration: BoxDecoration(
          borderRadius: radius,
          border: Border.all(color: color, width: SizeTokens.jarEdge),
        ),
      );
    }
    return ClipRRect(
      borderRadius: radius,
      child: SizedBox(
        height: height,
        child: Stack(
          fit: StackFit.expand,
          children: [
            ColoredBox(color: c.barTrack),
            FractionallySizedBox(
              alignment: AlignmentDirectional.centerStart,
              widthFactor: fraction.clamp(0.0, 1.0),
              child: hatched ? _Hatched(color: color) : ColoredBox(color: color),
            ),
          ],
        ),
      ),
    );
  }
}

/// Diagonal stripes of [color] across [rect]: the texture that says "past the plan" wherever the
/// month bar shows it, so it is never told by colour alone. [flip] turns them the other way.
void paintHatch(Canvas canvas, Rect rect, Color color, {bool flip = false}) {
  final stripe = Paint()
    ..color = color
    ..strokeWidth = 3;
  final h = rect.height;
  canvas
    ..save()
    ..clipRect(rect);
  for (var s = rect.left - h; s < rect.right + h; s += SpaceTokens.s2) {
    if (flip) {
      canvas.drawLine(Offset(s, rect.top), Offset(s + h, rect.bottom), stripe);
    } else {
      canvas.drawLine(Offset(s, rect.bottom), Offset(s + h, rect.top), stripe);
    }
  }
  canvas.restore();
}

/// [color] hatched on its soft ground, filling its box.
class _Hatched extends StatelessWidget {
  const _Hatched({required this.color});

  final Color color;

  @override
  Widget build(BuildContext context) => CustomPaint(
    painter: _HatchPainter(color: color, ground: context.colors.negativeSoft),
  );
}

class _HatchPainter extends CustomPainter {
  _HatchPainter({required this.color, required this.ground});

  final Color color;
  final Color ground;

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Offset.zero & size;
    canvas.drawRect(rect, Paint()..color = ground);
    paintHatch(canvas, rect, color);
  }

  @override
  bool shouldRepaint(_HatchPainter old) => old.color != color || old.ground != ground;
}

/// A part's key on the month bar: a small square in its colour, hatched for spending past the plan.
class _Swatch extends StatelessWidget {
  const _Swatch({required this.color, required this.hatched});

  final Color color;
  final bool hatched;

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: BorderRadius.circular(RadiusTokens.xs),
    child: SizedBox.square(
      dimension: SpaceTokens.s3,
      child: hatched ? _Hatched(color: color) : ColoredBox(color: color),
    ),
  );
}

/// An empty track with an outline: a chart waiting for its first figure.
class GhostTrack extends StatelessWidget {
  const GhostTrack({super.key});

  @override
  Widget build(BuildContext context) => Container(
    height: SpaceTokens.s3,
    decoration: BoxDecoration(
      borderRadius: BorderRadius.circular(RadiusTokens.pill),
      border: Border.all(color: context.colors.lineStrong),
    ),
  );
}

/// A small line with a soft area under it: the debt plan falling to zero, or net worth over time.
/// [label] names it as an image (its text equivalent); without one it is hidden from semantics.
class Sparkline extends StatelessWidget {
  const Sparkline({
    required this.amounts,
    required this.color,
    this.fromZero = false,
    this.label,
    this.height = SpaceTokens.s14,
    super.key,
  });

  /// Decimal strings as the API sent them, oldest first.
  final List<String> amounts;
  final Color color;
  final bool fromZero;
  final String? label;
  final double height;

  @override
  Widget build(BuildContext context) {
    final values = [for (final a in amounts) ?plotValue(a)];
    if (values.length < 2) return const SizedBox.shrink();
    final drawn = SizedBox(
      height: height,
      child: CustomPaint(
        size: Size.infinite,
        painter: _SparkPainter(
          values: values,
          color: color,
          fromZero: fromZero,
          rtl: Directionality.of(context) == TextDirection.rtl,
        ),
      ),
    );
    final said = label;
    return said == null
        ? ExcludeSemantics(child: drawn)
        : Semantics(
            image: true,
            label: said,
            child: ExcludeSemantics(child: drawn),
          );
  }
}

class _SparkPainter extends CustomPainter {
  _SparkPainter({
    required this.values,
    required this.color,
    required this.fromZero,
    required this.rtl,
  });

  final List<double> values;
  final Color color;
  final bool fromZero;
  final bool rtl;

  @override
  void paint(Canvas canvas, Size size) {
    var top = values.first;
    var bottom = values.first;
    for (final v in values) {
      if (v > top) top = v;
      if (v < bottom) bottom = v;
    }
    if (fromZero && bottom > 0) bottom = 0;
    final span = top - bottom == 0 ? 1.0 : top - bottom;
    final step = size.width / (values.length - 1);
    final line = Path();
    for (var i = 0; i < values.length; i++) {
      final along = i * step;
      final x = rtl ? size.width - along : along;
      final y = size.height - (values[i] - bottom) / span * size.height;
      if (i == 0) {
        line.moveTo(x, y);
      } else {
        line.lineTo(x, y);
      }
    }
    final area = Path.from(line)
      ..lineTo(rtl ? 0 : size.width, size.height)
      ..lineTo(rtl ? size.width : 0, size.height); // a filled path closes itself
    canvas
      ..drawPath(area, Paint()..color = color.withValues(alpha: 0.14))
      ..drawPath(
        line,
        Paint()
          ..color = color
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2
          ..strokeJoin = StrokeJoin.round
          ..strokeCap = StrokeCap.round,
      );
  }

  @override
  bool shouldRepaint(_SparkPainter old) =>
      old.values != values || old.color != color || old.rtl != rtl;
}

/// A dashed rounded edge, for a chart that has nothing to draw yet.
class _DashedEdge extends CustomPainter {
  _DashedEdge({required this.color, required this.radius});

  final Color color;
  final double radius;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = SizeTokens.jarEdge;
    final outline = Path()
      ..addRRect(
        RRect.fromRectAndRadius(
          (Offset.zero & size).deflate(SizeTokens.jarEdge / 2),
          Radius.circular(radius),
        ),
      );
    for (final metric in outline.computeMetrics()) {
      for (var d = 0.0; d < metric.length; d += SpaceTokens.s3) {
        canvas.drawPath(metric.extractPath(d, d + SpaceTokens.s2), paint);
      }
    }
  }

  @override
  bool shouldRepaint(_DashedEdge old) => old.color != color;
}

/// The axis of Coming up with nothing on it: fourteen ticks and today, so the empty card still
/// shows what will fill it. Decorative.
class EmptyAxis extends StatelessWidget {
  const EmptyAxis({required this.today, super.key});

  /// "Today", in the phone's language.
  final String today;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return ExcludeSemantics(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: SpaceTokens.s1,
        children: [
          Text(
            today,
            style: text.labelSmall?.copyWith(fontWeight: const FontWeight(WeightTokens.bold)),
          ),
          SizedBox(
            height: SpaceTokens.s3,
            child: CustomPaint(
              size: Size.infinite,
              painter: _AxisPainter(
                line: c.lineStrong,
                today: c.ink3,
                rtl: Directionality.of(context) == TextDirection.rtl,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _AxisPainter extends CustomPainter {
  _AxisPainter({required this.line, required this.today, required this.rtl});

  final Color line;
  final Color today;
  final bool rtl;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = line
      ..strokeWidth = 1;
    final mid = size.height / 2;
    canvas.drawLine(Offset(0, mid), Offset(size.width, mid), paint);
    final step = size.width / (comingUpDays - 1);
    for (var i = 0; i < comingUpDays; i++) {
      final x = i * step;
      canvas.drawLine(Offset(x, mid - SpaceTokens.s1), Offset(x, mid + SpaceTokens.s1), paint);
    }
    final start = rtl ? size.width : 0.0;
    canvas.drawLine(
      Offset(start, 0),
      Offset(start, size.height),
      Paint()
        ..color = today
        ..strokeWidth = 2,
    );
  }

  @override
  bool shouldRepaint(_AxisPainter old) => old.line != line;
}
