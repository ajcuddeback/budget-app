import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { amountFraction, compareAmounts } from '../../../core/money';
import { largestFigure } from '../data/reports-data';
import { MonthFigures } from '../data/reports.models';

interface BarView {
  readonly period: string;
  readonly label: string;
  /** Percentages of the tallest bar: geometry from exact ratios, never a figure shown. */
  readonly income: number;
  readonly spending: number;
  readonly unfinished: boolean;
}

/**
 * Coming in and going out: a bar pair a month, income in `--chart-1` and spending in `--chart-2`,
 * the unfinished month hatched. A picture only (`aria-hidden`): the page's table says every figure.
 * A month where refunds beat spending is drawn at zero, and the page says so.
 */
@Component({
  selector: 'app-income-bars',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="bars" aria-hidden="true">
      @for (bar of bars(); track bar.period) {
        <div class="month" [class.unfinished]="bar.unfinished">
          <div class="pair">
            <span class="bar income" [style.block-size.%]="bar.income"></span>
            <span class="bar spending" [style.block-size.%]="bar.spending"></span>
          </div>
          <span class="label">{{ bar.label }}</span>
        </div>
      }
    </div>
  `,
  styles: `
    .bars {
      display: grid;
      grid-auto-flow: column;
      grid-auto-columns: minmax(0, 1fr);
      gap: var(--space-2);
      block-size: calc(var(--space-14) * 3);
    }

    .month {
      display: grid;
      grid-template-rows: minmax(0, 1fr) auto;
      gap: var(--space-1);
      min-inline-size: 0;
    }

    .pair {
      display: flex;
      align-items: flex-end;
      gap: var(--space-1);
    }

    .bar {
      flex: 1 1 0;
      min-inline-size: 0;
      border-start-start-radius: var(--radius-xs);
      border-start-end-radius: var(--radius-xs);
    }

    .income {
      --bar: var(--chart-1);
      background: var(--bar);
    }

    .spending {
      --bar: var(--chart-2);
      background: var(--bar);
    }

    /* Hatched: stripes of the series' own colour, so the month still reads as its pair. */
    .unfinished .bar {
      background: repeating-linear-gradient(
        135deg,
        var(--bar) 0 var(--space-1),
        transparent var(--space-1) var(--space-2)
      );
      box-shadow: inset 0 0 0 1px var(--bar);
    }

    /* Twelve months on a phone leave a column a hair narrower than "May": the name spills,
       centred, into the gap beside it rather than being cut ("Ma"). */
    .label {
      display: flex;
      justify-content: center;
      font-size: var(--text-micro);
      color: var(--ink-2);
      white-space: nowrap;
    }
  `,
})
export class IncomeBarsComponent {
  readonly months = input.required<readonly MonthFigures[]>();
  /** The short month name under each pair, by period. */
  readonly labelOf = input.required<(period: string) => string>();

  protected readonly bars = computed<readonly BarView[]>(() => {
    const months = this.months();
    const largest = largestFigure(months);
    const height = (figure: string): number =>
      (compareAmounts(figure, '0') ?? 0) > 0 ? (amountFraction(figure, largest) ?? 0) * 100 : 0;
    return months.map((month) => ({
      period: month.period,
      label: this.labelOf()(month.period),
      income: height(month.income),
      spending: height(month.spending),
      unfinished: !month.complete,
    }));
  });
}
