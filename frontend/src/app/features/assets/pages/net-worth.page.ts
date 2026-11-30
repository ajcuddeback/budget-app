import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { NotInTotal } from '../data/asset.models';
import { KIND_KEY } from '../data/asset-text';
import { AssetsService } from '../data/assets.service';

const PART_KEY: Readonly<Record<NotInTotal['part'], MessageKey>> = {
  ASSET: 'netWorth.part.ASSET',
  ACCOUNT: 'netWorth.part.ACCOUNT',
  DEBT: 'netWorth.part.DEBT',
};

/**
 * `/net-worth` — what the household owns minus what it owes, each thing counted once, in its base
 * currency (docs/features/assets.md).
 *
 * The headline, its three parts, the assets by kind, what is in another currency and so left out,
 * and **a trend of the assets** — the only part with stored history — as a line with the same
 * figures in a table beneath it. Every figure is the server's; nothing here adds anything up.
 */
@Component({
  selector: 'app-net-worth-page',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    PeriodPipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    LineChartComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './net-worth.page.html',
  styleUrl: './net-worth.page.css',
})
export class NetWorthPage {
  private readonly assets = inject(AssetsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly kindKey = KIND_KEY;
  protected readonly partKey = PART_KEY;

  protected readonly household = computed(() => this.auth.membership() !== null);

  protected readonly worth = rxResource({
    params: () => (this.household() ? true : undefined),
    stream: () => this.assets.netWorth(),
  });

  protected readonly failure = computed(() =>
    this.worth.status() === 'error' ? asApiError(this.worth.error()) : null,
  );

  protected readonly negative = computed(
    () => this.worth.hasValue() && this.worth.value().netWorth.startsWith('-'),
  );

  /** One line, the assets' value at each month end. Its words are the chart's text alternative. */
  protected readonly chart = computed<readonly ChartSeries[]>(() => {
    if (!this.worth.hasValue()) {
      return [];
    }
    const { trend, currency } = this.worth.value();
    if (trend.length < 2) {
      return [];
    }
    const first = trend[0];
    const last = trend[trend.length - 1];
    return [
      {
        id: 'assets',
        name: this.i18n.t('netWorth.trend.line'),
        role: 'selected',
        said: this.i18n.t('netWorth.trend.said', {
          from: this.i18n.formatMoney(first.assets, currency),
          fromMonth: this.i18n.formatMonth(first.month),
          to: this.i18n.formatMoney(last.assets, currency),
          toMonth: this.i18n.formatMonth(last.month),
        }),
        points: trend.map((point) => ({
          month: point.month,
          label: this.i18n.formatMonthShort(point.month),
          amount: point.assets,
        })),
      },
    ];
  });
}
