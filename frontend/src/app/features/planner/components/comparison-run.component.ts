import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { diffKey, directionOf, magnitude, toneOf } from '../data/planner-logic';
import { ComparisonRun } from '../data/planner.models';

/**
 * The next 12 months of What's left, real beside scenario (#86). Presentational.
 *
 * A line for each side, and a row a month with the server's difference in words, so the chart
 * is never the only way to read it. Nothing here adds or subtracts money.
 */
@Component({
  selector: 'app-comparison-run',
  imports: [TranslatePipe, MoneyPipe, LineChartComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './comparison-run.component.html',
  // The one-month table's own rules: the same table, a row a month.
  styleUrl: './comparison-figures.component.css',
})
export class ComparisonRunComponent {
  private readonly i18n = inject(I18nService);

  readonly run = input.required<ComparisonRun>();

  protected readonly yFormat = (amount: string): string =>
    this.i18n.formatMoney(amount, this.run().currency);

  protected readonly series = computed<readonly ChartSeries[]>(() => {
    const { months, currency } = this.run();
    const first = months[0];
    const last = months[months.length - 1];
    const line = (
      side: 'real' | 'scenario',
      role: ChartSeries['role'],
      color: string,
    ): ChartSeries => ({
      id: side,
      name: this.i18n.t(`planner.side.${side}`),
      role,
      color,
      points: months.map((month) => ({
        month: month.month,
        label: this.i18n.formatMonthShort(month.month),
        amount: month[side].left,
      })),
      said: this.i18n.t(`planner.run.said.${side}`, {
        first: this.i18n.formatMoney(first[side].left, currency),
        firstMonth: this.i18n.formatMonth(first.month),
        last: this.i18n.formatMoney(last[side].left, currency),
        lastMonth: this.i18n.formatMonth(last.month),
      }),
    });
    return [
      line('scenario', 'selected', 'var(--chart-1)'),
      line('real', 'compared', 'var(--chart-3)'),
    ];
  });

  protected readonly rows = computed(() =>
    this.run().months.map((month) => {
      const direction = directionOf(month.difference.left);
      return {
        month: month.month,
        name: this.i18n.formatMonth(month.month),
        real: month.real.left,
        scenario: month.scenario.left,
        amount: magnitude(month.difference.left),
        tone: toneOf('left', direction),
        diffKey: diffKey('left', direction),
      };
    }),
  );

  /** Said only when both sides clear every debt; a plan that never does has no date to give. */
  protected readonly debtFree = computed(() => {
    const { realDebtFree, scenarioDebtFree } = this.run();
    return realDebtFree && scenarioDebtFree
      ? {
          real: this.i18n.formatMonth(realDebtFree),
          scenario: this.i18n.formatMonth(scenarioDebtFree),
        }
      : null;
  });
}
