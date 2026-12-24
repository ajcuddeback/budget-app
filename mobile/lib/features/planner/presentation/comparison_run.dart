import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/comparison_card.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:material_ui/material_ui.dart';

/// The next 12 months of What's left, real beside scenario (#86): a line for each side, then a
/// block a month with the server's difference in words, so the chart is never the only way to read
/// it. Nothing here adds or subtracts money.
class ComparisonRunCard extends StatelessWidget {
  const ComparisonRunCard({required this.run, super.key});

  final ComparisonRun run;

  @override
  Widget build(BuildContext context) {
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
    ) => ChartSeries(
      id: id,
      name: name,
      compared: compared,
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
              l.planner_figures_scenario,
              false,
              (m) => m.scenario.left,
              l.planner_run_said_scenario,
            ),
            line('real', l.planner_figures_real, true, (m) => m.real.left, l.planner_run_said_real),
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
