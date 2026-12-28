import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:decimal/decimal.dart';
import 'package:material_ui/material_ui.dart';

/// Where a value sits between the baseline and the top of the chart, in ten-thousandths:
/// `0`–`10000`. **A dimensionless ratio, worked out in [Decimal]**, so no amount ever passes
/// through a floating-point number; only this integer reaches the painter (reporting.md, Charts).
///
/// A value below zero sits on the baseline, as the web's chart holds it, and the screen says so.
int heightRatio(Money value, Decimal top) {
  if (top <= Decimal.zero || value.amount <= Decimal.zero) return 0;
  final ratio = (value.amount * Decimal.fromInt(10000) / top).toDecimal(
    scaleOnInfinitePrecision: 4,
  );
  final whole = ratio.round().toBigInt().toInt();
  return whole > 10000 ? 10000 : whole;
}

/// The highest month of either series: the tallest bar.
Decimal chartTop(List<MonthFigures> months) {
  var top = Decimal.zero;
  for (final month in months) {
    if (month.income.amount > top) top = month.income.amount;
    if (month.spending.amount > top) top = month.spending.amount;
  }
  return top;
}

/// Coming in and going out: a bar pair a month, income in `--chart-1` and spending in `--chart-2`,
/// the unfinished month hatched in its own colours. A picture only, as the web's is `aria-hidden`:
/// the figures are said in the table beneath it. A month where refunds beat spending stands at
/// zero, and the screen says so.
class IncomeChart extends StatelessWidget {
  const IncomeChart({required this.months, required this.labelOf, super.key});

  final List<MonthFigures> months;

  /// The short month name under each pair, by period.
  final String Function(String period) labelOf;

  @override
  Widget build(BuildContext context) {
    final top = chartTop(months);
    final text = Theme.of(context).textTheme.labelSmall?.copyWith(color: context.colors.ink2);
    return ExcludeSemantics(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SizedBox(
            height: SpaceTokens.s14 * 3,
            child: CustomPaint(
              painter: _BarsPainter(
                income: [for (final m in months) heightRatio(m.income, top)],
                spending: [for (final m in months) heightRatio(m.spending, top)],
                unfinished: [for (final m in months) !m.complete],
                incomeColour: context.colors.chart1,
                spendingColour: context.colors.chart2,
              ),
            ),
          ),
          const SizedBox(height: SpaceTokens.s1),
          Row(
            children: [
              for (final month in months)
                Expanded(
                  child: Text(
                    labelOf(month.period),
                    style: text,
                    textAlign: TextAlign.center,
                    maxLines: 1,
                    overflow: TextOverflow.clip,
                    softWrap: false,
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }
}

final class _BarsPainter extends CustomPainter {
  _BarsPainter({
    required this.income,
    required this.spending,
    required this.unfinished,
    required this.incomeColour,
    required this.spendingColour,
  });

  final List<int> income;
  final List<int> spending;
  final List<bool> unfinished;
  final Color incomeColour;
  final Color spendingColour;

  @override
  void paint(Canvas canvas, Size size) {
    if (income.isEmpty) return;
    final slot = size.width / income.length;
    const gap = SpaceTokens.s1;
    final bar = (slot - gap * 3) / 2;
    for (var i = 0; i < income.length; i++) {
      final left = slot * i + gap;
      _bar(canvas, size, left, bar, income[i], incomeColour, hatched: unfinished[i]);
      _bar(
        canvas,
        size,
        left + bar + gap,
        bar,
        spending[i],
        spendingColour,
        hatched: unfinished[i],
      );
    }
  }

  void _bar(
    Canvas canvas,
    Size size,
    double left,
    double width,
    int ratio,
    Color colour, {
    required bool hatched,
  }) {
    if (ratio == 0 || width <= 0) return;
    final height = size.height * (ratio / 10000);
    final rect = Rect.fromLTWH(left, size.height - height, width, height);
    final shape = RRect.fromRectAndCorners(
      rect,
      topLeft: const Radius.circular(RadiusTokens.xs),
      topRight: const Radius.circular(RadiusTokens.xs),
    );
    if (!hatched) {
      canvas.drawRRect(shape, Paint()..color = colour);
      return;
    }
    // Stripes of the series' own colour inside its outline, so the month still reads as its pair.
    final stroke = Paint()
      ..color = colour
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    canvas
      ..save()
      ..clipRRect(shape);
    final stripe = Paint()
      ..color = colour
      ..strokeWidth = SpaceTokens.s1;
    for (var x = rect.left - rect.height; x < rect.right; x += SpaceTokens.s2) {
      canvas.drawLine(Offset(x, rect.bottom), Offset(x + rect.height, rect.top), stripe);
    }
    canvas
      ..restore()
      ..drawRRect(shape.deflate(0.5), stroke);
  }

  @override
  bool shouldRepaint(_BarsPainter old) =>
      old.incomeColour != incomeColour ||
      old.spendingColour != spendingColour ||
      old.income.join(',') != income.join(',') ||
      old.spending.join(',') != spending.join(',') ||
      old.unfinished.join(',') != unfinished.join(',');
}
