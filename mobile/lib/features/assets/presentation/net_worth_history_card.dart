import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:material_ui/material_ui.dart';

/// The one line net worth draws: every point the server returned, by day, with its two ends said
/// in a sentence — the chart's text alternative.
ChartSeries netWorthSeries(
  BuildContext context,
  NetWorthHistory history, {
  required String name,
  Color? color,
}) {
  final l = context.l10n;
  final locale = context.localeName;
  final first = history.points.first;
  final last = history.points.last;
  String m(String wire) => context.money(Money.fromWire(wire, history.currency));
  return ChartSeries(
    id: 'net-worth',
    name: name,
    said: l.netWorth_history_said(
      m(first.netWorth),
      monthText(first.month, locale),
      m(last.netWorth),
      monthText(last.month, locale),
    ),
    points: [for (final p in history.points) ChartPoint(p.month, p.netWorth, day: p.day)],
    compared: false,
    color: color,
  );
}

/// Home's one-year sparkline: the line alone on a fitted scale, with a dashed zero line where the
/// year crossed it and no labels. Named for a screen reader by its two ends.
class NetWorthSparkline extends StatelessWidget {
  const NetWorthSparkline({required this.history, super.key});

  final NetWorthHistory history;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final first = history.points.first;
    final last = history.points.last;
    String m(String wire) => context.money(Money.fromWire(wire, history.currency));
    final said = l.home_netWorth_sparkline(
      m(first.netWorth),
      monthText(first.month, locale),
      m(last.netWorth),
      monthText(last.month, locale),
    );
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      child: MonthsLineChart(
        label: said,
        series: [netWorthSeries(context, history, name: l.netWorth_history_line)],
        scale: ChartScale.fit,
        compact: true,
      ),
    );
  }
}
