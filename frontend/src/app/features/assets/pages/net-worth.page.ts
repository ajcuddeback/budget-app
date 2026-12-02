import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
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
import {
  HISTORY_RANGES,
  HistoryRange,
  chartPoints,
  monthEnds,
} from '../data/net-worth-history.models';
import { NetWorthHistoryService } from '../data/net-worth-history.service';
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
 * and **net worth over time** (`GET /api/net-worth/history`) as a line with a range switch and the
 * month-end figures in a table beneath it. The response's assets-only `trend` is no longer drawn.
 * Every figure is the server's; nothing here adds anything up. A server a release behind has no
 * history endpoint (404), and then the card is simply absent.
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
  private readonly historyService = inject(NetWorthHistoryService);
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

  protected readonly ranges = HISTORY_RANGES;
  protected readonly range = signal<HistoryRange>('1y');

  private readonly rangeKey: Readonly<Record<HistoryRange, MessageKey>> = {
    '3m': 'netWorth.history.range.threeMonths',
    '1y': 'netWorth.history.range.oneYear',
    all: 'netWorth.history.range.all',
  };

  protected rangeName(range: HistoryRange): MessageKey {
    return this.rangeKey[range];
  }

  protected chooseRange(range: HistoryRange): void {
    this.range.set(range);
  }

  protected readonly history = rxResource({
    params: () => (this.household() ? this.range() : undefined),
    stream: ({ params }) => this.historyService.history(params),
  });

  /** A 404 is a server a release behind: no section, and no error. */
  protected readonly historyUnsupported = computed(
    () => this.history.status() === 'error' && asApiError(this.history.error()).status === 404,
  );

  protected readonly historyFailure = computed(() =>
    this.history.status() === 'error' && !this.historyUnsupported()
      ? asApiError(this.history.error())
      : null,
  );

  /** Month ends, oldest first: what the chart plots and the table lists. */
  protected readonly monthly = computed(() =>
    this.history.hasValue() ? monthEnds(this.history.value().points) : [],
  );

  /** Fewer than two points: there is no line yet, and the page says so. */
  protected readonly historyEmpty = computed(
    () => this.history.hasValue() && this.history.value().points.length < 2,
  );

  /**
   * "History starts March 2025, when Mortgage's balance was first recorded." — only when history
   * starts later than the range asked for, and the server named what sets the start.
   */
  protected readonly startsSaid = computed(() => {
    if (!this.history.hasValue() || this.range() === 'all') {
      return null;
    }
    const { startsOn, startsWith } = this.history.value();
    if (startsOn === null || startsWith === null || startsOn <= this.rangeStart()) {
      return null;
    }
    return {
      key:
        startsWith.part === 'ASSET'
          ? ('netWorth.history.startsValue' as const)
          : ('netWorth.history.startsBalance' as const),
      params: { month: this.i18n.formatMonth(startsOn.slice(0, 7)), name: startsWith.name },
    };
  });

  /** One line, net worth on each day the server returned. */
  protected readonly yFormat = (amount: string): string =>
    this.i18n.formatMoney(amount, this.history.hasValue() ? this.history.value().currency : '');

  /** One line, net worth at each point the server returned. Its words are the chart's text alternative. */
  protected readonly chart = computed<readonly ChartSeries[]>(() => {
    if (!this.history.hasValue() || this.history.value().points.length < 2) {
      return [];
    }
    const { currency, points } = this.history.value();
    const first = points[0];
    const last = points[points.length - 1];
    return [
      {
        id: 'net-worth',
        name: this.i18n.t('netWorth.history.line'),
        role: 'selected',
        said: this.i18n.t('netWorth.history.said', {
          from: this.i18n.formatMoney(first.netWorth, currency),
          fromMonth: this.i18n.formatMonth(first.day.slice(0, 7)),
          to: this.i18n.formatMoney(last.netWorth, currency),
          toMonth: this.i18n.formatMonth(last.day.slice(0, 7)),
        }),
        points: chartPoints(points, (day) => this.i18n.formatDate(day)),
      },
    ];
  });

  /** `YYYY-MM-DD` of the first day the chosen range covers (a calendar comparison, not money). */
  private rangeStart(): string {
    const start = new Date();
    start.setMonth(start.getMonth() - (this.range() === '3m' ? 3 : 12));
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${start.getFullYear()}-${pad(start.getMonth() + 1)}-${pad(start.getDate())}`;
  }
}
