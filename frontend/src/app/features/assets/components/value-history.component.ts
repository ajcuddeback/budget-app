import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { signed } from '../data/metal-history.models';
import {
  AssetValueSeries,
  VALUE_RANGES,
  ValuePoint,
  ValueRange,
  lineChange,
  stepPoints,
} from '../data/value-history.models';

const RANGE_KEY: Readonly<Record<ValueRange, MessageKey>> = {
  '1w': 'assets.history.range.1w',
  '1m': 'assets.history.range.1m',
  '3m': 'assets.history.range.3m',
  '1y': 'assets.history.range.1y',
  all: 'assets.history.range.all',
};

interface Panel {
  readonly id: string;
  readonly name: string;
  readonly currency: string;
  readonly now: string | null;
  readonly change: string | null;
  /** Null when the line has fewer than two points: one value is a number, not a line. */
  readonly line: ChartSeries | null;
  readonly isTotal: boolean;
}

/**
 * Value over time (#102): a chart per asset of a kind, each on its own scale so a car is not
 * flattened by a house, and a Total chart when the kind holds more than one asset in the
 * household's currency. A value holds until the next one, so every line is drawn as **steps**.
 *
 * Presentational. Every figure is the server's; the only arithmetic is the difference between a
 * line's first and last point (ADR-0022).
 */
@Component({
  selector: 'app-value-history',
  imports: [TranslatePipe, ErrorAlertComponent, LineChartComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card" [attr.aria-labelledby]="headingId()">
      <h3 class="card-title" [id]="headingId()" [attr.aria-level]="level()">
        {{ 'assets.values.heading' | t }}
      </h3>
      <div class="cluster ranges" role="group" [attr.aria-label]="'assets.history.range.label' | t">
        @for (option of ranges; track option) {
          <button
            type="button"
            class="btn btn-small"
            [class.btn-primary]="option === range()"
            [class.btn-secondary]="option !== range()"
            [attr.aria-pressed]="option === range()"
            (click)="rangeChange.emit(option)"
          >
            {{ rangeKey[option] | t }}
          </button>
        }
      </div>

      @if (failure(); as problem) {
        <app-error-alert [error]="problem" />
        <div>
          <button type="button" class="btn btn-secondary" (click)="retry.emit()">
            {{ 'common.retry' | t }}
          </button>
        </div>
      } @else if (series(); as lines) {
        @if (panels().length === 0) {
          <p class="card-note">{{ 'assets.values.empty' | t }}</p>
        } @else {
          <div class="panels">
            @for (panel of panels(); track panel.id) {
              <section [attr.aria-labelledby]="headingId() + '-' + panel.id">
                <header class="panel-head">
                  <h4
                    class="panel-name"
                    [id]="headingId() + '-' + panel.id"
                    [attr.aria-level]="level() + 1"
                    dir="auto"
                  >
                    {{ panel.name }}
                  </h4>
                  <span class="panel-now">{{ money(panel.now, panel.currency) }}</span>
                  @if (panel.change !== null) {
                    <span class="panel-change">{{ move(panel.change, panel.currency) }}</span>
                  }
                </header>
                @if (panel.line; as line) {
                  <app-line-chart
                    [series]="[line]"
                    [label]="'assets.values.chartLabel' | t: { name: panel.name }"
                    [chartId]="headingId() + '-chart-' + panel.id"
                    scale="fit"
                    [yFormat]="yFormat(panel.currency)"
                  />
                } @else {
                  <p class="card-note">{{ 'assets.values.onePoint' | t }}</p>
                }
              </section>
            }
          </div>
          @if (lines.length > 0) {
            <p class="card-note">{{ 'assets.values.steps' | t }}</p>
          }
        }
      } @else {
        <p role="status">{{ 'common.loading' | t }}</p>
      }
    </section>
  `,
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
  `,
})
export class ValueHistoryComponent {
  private readonly i18n = inject(I18nService);

  /** One line per asset; null while loading. */
  readonly series = input<readonly AssetValueSeries[] | null>(null);
  /** The kind's total in the household's currency; drawn when more than one line is in it. */
  readonly total = input<readonly ValuePoint[] | null>(null);
  readonly totalCurrency = input('');
  readonly range = input.required<ValueRange>();
  readonly failure = input<ApiError | null>(null);
  /** Makes this chart's ids unique when two sit on a page. */
  readonly idPrefix = input('value-history');
  /** The heading level of the card's title; its panels sit one below. */
  readonly level = input(2);

  readonly rangeChange = output<ValueRange>();
  readonly retry = output<void>();

  protected readonly ranges = VALUE_RANGES;
  protected readonly rangeKey = RANGE_KEY;
  protected readonly headingId = computed(() => this.idPrefix());

  protected readonly panels = computed<readonly Panel[]>(() => {
    const series = (this.series() ?? []).filter((line) => line.points.length > 0);
    const panels = series.map((line) =>
      this.panel(line.assetId, line.name, line.currency, line.points, false),
    );
    const total = this.total();
    const inTotal = series.filter((line) => line.currency === this.totalCurrency());
    if (total && total.length > 0 && inTotal.length > 1) {
      return [
        this.panel('total', this.i18n.t('assets.values.total'), this.totalCurrency(), total, true),
        ...panels,
      ];
    }
    return panels;
  });

  private panel(
    id: string,
    name: string,
    currency: string,
    points: readonly ValuePoint[],
    isTotal: boolean,
  ): Panel {
    const figures = lineChange(points);
    const first = points[0];
    const last = points[points.length - 1];
    const stepped = stepPoints(points);
    const line: ChartSeries | null =
      points.length < 2
        ? null
        : {
            id,
            name,
            role: 'selected',
            said: this.i18n.t('assets.values.said', {
              name,
              from: this.i18n.formatMoney(first.value, currency),
              fromDate: this.i18n.formatDate(first.day),
              to: this.i18n.formatMoney(last.value, currency),
              toDate: this.i18n.formatDate(last.day),
            }),
            points: stepped.map((point) => ({
              month: point.day.slice(0, 7),
              day: point.day,
              label: this.i18n.formatDate(point.day),
              amount: point.value,
            })),
          };
    return { id, name, currency, now: figures.now, change: figures.change, line, isTotal };
  }

  protected yFormat(currency: string): (amount: string) => string {
    return (amount) => this.i18n.formatMoney(amount, currency);
  }

  protected money(amount: string | null, currency: string): string {
    return this.i18n.formatMoney(amount, currency);
  }

  protected move(amount: string, currency: string): string {
    return signed(amount, this.money(amount, currency));
  }
}
