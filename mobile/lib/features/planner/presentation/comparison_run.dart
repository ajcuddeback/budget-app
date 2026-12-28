import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/comparison_card.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:material_ui/material_ui.dart';

/// The next 12 months of What's left, real beside scenario (#86): a line for each side (this
/// scenario solid in `chart-1`, the real budget dashed in `chart-3`), then **Show as a table**: a
/// block a month with the server's difference in words, so the chart is never the only way to read
/// it. Nothing here adds or subtracts money.
class ComparisonRunCard extends StatefulWidget {
  const ComparisonRunCard({required this.run, super.key});

  final ComparisonRun run;

  @override
  State<ComparisonRunCard> createState() => _ComparisonRunCardState();
}

class _ComparisonRunCardState extends State<ComparisonRunCard> {
  bool _table = false;

  @override
  Widget build(BuildContext context) {
    final run = widget.run;
    final c = context.colors;
    final l = context.l10n;
    final locale = context.localeName;
    final first = run.months.first;
    final last = run.months.last;
    String money(String wire) => formatMoney(Money.fromWire(wire, run.currency), locale);
    ChartSeries line(
      String id,
      String name,
      bool compared,
      String Function(RunMonth) left,
      String Function(String first, String firstMonth, String last, String lastMonth) said,
      Color color,
    ) => ChartSeries(
      id: id,
      name: name,
      compared: compared,
      color: color,
      points: [for (final month in run.months) ChartPoint(month.month, left(month))],
      said: said(
        money(left(first)),
        monthText(first.month, locale),
        money(left(last)),
        monthText(last.month, locale),
      ),
    );
    final realDebtFree = run.realDebtFree;
    final scenarioDebtFree = run.scenarioDebtFree;
    return PlanCard(
      title: l.planner_run_heading,
      children: [
        MonthsLineChart(
          label: l.planner_run_chart,
          coincidentLabel: l.planner_run_coincident,
          scale: ChartScale.fit,
          yFormat: money,
          series: [
            line(
              'scenario',
              l.planner_side_scenario,
              false,
              (m) => m.scenario.left,
              l.planner_run_said_scenario,
              c.chart1,
            ),
            line(
              'real',
              l.planner_side_real,
              true,
              (m) => m.real.left,
              l.planner_run_said_real,
              c.chart3,
            ),
          ],
        ),
        if (realDebtFree != null && scenarioDebtFree != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          Sentence(
            l.planner_run_debtFree(
              monthText(scenarioDebtFree, locale),
              monthText(realDebtFree, locale),
            ),
          ),
        ],
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton.icon(
            onPressed: () => setState(() => _table = !_table),
            icon: Icon(_table ? Icons.expand_less : Icons.expand_more),
            label: Text(l.planner_run_showTable),
          ),
        ),
        if (_table)
          for (final month in run.months) ...[
            const Divider(),
            FigureBlock(
              label: monthText(month.month, locale),
              real: month.real.left,
              scenario: month.scenario.left,
              difference: month.difference.left,
              currency: run.currency,
              isLeft: true,
            ),
          ],
      ],
    );
  }
}
