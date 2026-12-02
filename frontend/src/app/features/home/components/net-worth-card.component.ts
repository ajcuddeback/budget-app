import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { LineChartComponent, ChartSeries } from '../../../shared/components/line-chart.component';
import { NetWorth } from '../../assets/data/asset.models';
import { NetWorthHistory, chartPoints } from '../../assets/data/net-worth-history.models';

/**
 * Net worth, restated from `GET /api/net-worth`: the figure and its three parts, nothing added up
 * here. The page shows this card only once the household has an asset.
 */
@Component({
  selector: 'app-net-worth-card',
  imports: [MoneyPipe, TranslatePipe, LineChartComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="headline">
      <span class="headline-amount">{{ worth().netWorth | money: worth().currency }}</span>
    </p>
    <p class="card-note">{{ 'home.netWorth.parts' | t: parts() }}</p>
    @if (sparkline(); as line) {
      <div class="spark">
        <app-line-chart
          [series]="line.series"
          [label]="line.said"
          chartId="home-net-worth-spark"
          [compact]="true"
          scale="fit"
        />
      </div>
    }
  `,
  styles: `
    .headline {
      margin: 0 0 var(--space-3);
    }

    .spark {
      margin-block-start: var(--space-3);
    }

    .headline-amount {
      font-size: 1.5rem;
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class NetWorthCardComponent {
  private readonly i18n = inject(I18nService);

  readonly worth = input.required<NetWorth>();

  /** The last year of history, or null when it is not known (not read, or not offered). */
  readonly history = input<NetWorthHistory | null>(null);

  /** A one-line sparkline, only with two or more points. Named by its two ends. */
  protected readonly sparkline = computed<{ series: readonly ChartSeries[]; said: string } | null>(
    () => {
      const history = this.history();
      if (history === null) {
        return null;
      }
      if (history.points.length < 2) {
        return null;
      }
      const first = history.points[0];
      const last = history.points[history.points.length - 1];
      const said = this.i18n.t('home.netWorth.sparkline', {
        from: this.i18n.formatMoney(first.netWorth, history.currency),
        fromMonth: this.i18n.formatMonth(first.day.slice(0, 7)),
        to: this.i18n.formatMoney(last.netWorth, history.currency),
        toMonth: this.i18n.formatMonth(last.day.slice(0, 7)),
      });
      return {
        said,
        series: [
          {
            id: 'net-worth',
            name: this.i18n.t('netWorth.history.line'),
            role: 'selected',
            said,
            points: chartPoints(history.points, (day) => this.i18n.formatDate(day)),
          },
        ],
      };
    },
  );

  protected readonly parts = computed(() => {
    const { assets, accounts, debts, currency } = this.worth();
    return {
      assets: this.i18n.formatMoney(assets, currency),
      accounts: this.i18n.formatMoney(accounts, currency),
      debts: this.i18n.formatMoney(debts, currency),
    };
  });
}
