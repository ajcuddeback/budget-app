import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { Metal } from '../data/asset.models';
import { METAL_COLOR, METAL_KEY } from '../data/asset-text';
import {
  METAL_RANGES,
  MetalHistory,
  MetalRange,
  MetalResolution,
  changes,
  signed,
} from '../data/metal-history.models';

const RANGE_KEY: Readonly<Record<MetalRange, MessageKey>> = {
  '1w': 'assets.history.range.1w',
  '1m': 'assets.history.range.1m',
  '3m': 'assets.history.range.3m',
  '1y': 'assets.history.range.1y',
  all: 'assets.history.range.all',
};

const RESOLUTION_KEY: Readonly<Record<MetalResolution, MessageKey>> = {
  readings: 'assets.history.resolution.readings',
  'four-hourly': 'assets.history.resolution.four-hourly',
  daily: 'assets.history.resolution.daily',
  weekly: 'assets.history.resolution.weekly',
  monthly: 'assets.history.resolution.monthly',
};

/**
 * One line per metal, told apart by weight and dash as well as colour, so four lines stay apart
 * in greyscale (the chart's `role` and `tone`).
 */
const LINE: Readonly<Record<Metal, { role: ChartSeries['role'] }>> = {
  GOLD: { role: 'selected' },
  SILVER: { role: 'selected' },
  PLATINUM: { role: 'compared' },
  PALLADIUM: { role: 'baseline' },
};

/**
 * What the household's metals were worth over time: a line per metal held, a range switch, and
 * under it what each is worth now and how far it moved over the range, and the total.
 *
 * Presentational. Every figure is the server's; the only arithmetic is the difference between two
 * of its points and the sum of those differences (ADR-0022).
 */
@Component({
  selector: 'app-metal-history',
  imports: [TranslatePipe, ErrorAlertComponent, LineChartComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './metal-history.component.html',
  styles: `
    .ranges {
      margin-block: var(--space-3);
    }

    .panels {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 22rem), 1fr));
      gap: var(--space-6);
    }

    .panel-head {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--space-1) var(--space-3);
      margin-block-end: var(--space-2);
    }

    .panel-swatch {
      flex: none;
      align-self: center;
      inline-size: 0.875rem;
      block-size: 0.875rem;
      border-radius: var(--radius-sm);
    }

    .panel-name {
      margin: 0;
      font-size: 1.125rem;
    }

    .panel-now {
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }

    .panel-change {
      color: var(--color-muted);
      font-variant-numeric: tabular-nums;
    }

    .history-table {
      inline-size: 100%;
      border-collapse: collapse;
      margin-block-start: var(--space-4);
      font-variant-numeric: tabular-nums;
    }

    .history-table th,
    .history-table td {
      padding: var(--space-2) var(--space-3);
      border-block-end: 1px solid var(--color-divider);
      text-align: start;
    }

    .history-table thead th {
      color: var(--color-muted);
      font-weight: 600;
    }

    .history-table .num {
      text-align: end;
    }

    .history-table tfoot th,
    .history-table tfoot td {
      font-weight: 700;
    }
  `,
})
export class MetalHistoryComponent {
  private readonly i18n = inject(I18nService);

  readonly history = input<MetalHistory | null>(null);
  readonly range = input.required<MetalRange>();
  readonly failure = input<ApiError | null>(null);

  readonly rangeChange = output<MetalRange>();
  readonly retry = output<void>();

  protected readonly ranges = METAL_RANGES;
  protected readonly rangeKey = RANGE_KEY;
  protected readonly metalKey = METAL_KEY;
  protected readonly metalColor = METAL_COLOR;

  protected readonly resolutionKey = computed(() => {
    const history = this.history();
    return history ? RESOLUTION_KEY[history.resolution] : null;
  });

  protected readonly figures = computed(() => changes(this.history()?.series ?? []));

  /** Lines with something to draw; a metal held with no price has none, and says so in the table. */
  protected readonly lines = computed<readonly ChartSeries[]>(() => {
    const history = this.history();
    if (!history) {
      return [];
    }
    // The axis writes two ends, so a date: a time of day wraps at a phone's width.
    const label = (at: string): string => this.i18n.formatDate(at.slice(0, 10));
    return history.series
      .filter((line) => line.points.length >= 2)
      .map((line) => {
        const first = line.points[0];
        const last = line.points[line.points.length - 1];
        return {
          id: line.metal,
          name: this.i18n.t(METAL_KEY[line.metal]),
          ...LINE[line.metal],
          color: METAL_COLOR[line.metal],
          said: this.i18n.t('assets.history.said', {
            metal: this.i18n.t(METAL_KEY[line.metal]),
            from: this.i18n.formatMoney(first.value, history.currency),
            fromDate: this.i18n.formatDate(first.at.slice(0, 10)),
            to: this.i18n.formatMoney(last.value, history.currency),
            toDate: this.i18n.formatDate(last.at.slice(0, 10)),
          }),
          points: line.points.map((point) => ({
            month: point.at.slice(0, 7),
            day: point.at.slice(0, 10),
            at: point.at,
            label: label(point.at),
            amount: point.value,
          })),
        };
      });
  });

  /** Small multiples: one chart per metal, each on its own scale, so none is flattened by another. */
  protected readonly panels = computed(() =>
    this.lines().map((line) => {
      const row = this.figures().rows.find((candidate) => candidate.metal === line.id);
      return {
        line,
        metal: line.id as Metal,
        series: [line],
        now: row?.now ?? null,
        change: row?.change ?? null,
      };
    }),
  );

  protected readonly yFormat = (amount: string): string =>
    this.i18n.formatMoney(amount, this.history()?.currency ?? '');

  protected money(amount: string | null): string {
    return this.i18n.formatMoney(amount, this.history()?.currency ?? '');
  }

  protected move(amount: string | null): string {
    return amount === null ? '' : signed(amount, this.money(amount));
  }
}
