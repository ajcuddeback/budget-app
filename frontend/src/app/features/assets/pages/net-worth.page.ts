import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { HeroComponent } from '../../../shared/components/hero.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { KindTotal } from '../data/asset.models';
import {
  HISTORY_RANGES,
  HistoryRange,
  chartPoints,
  heroLine,
  monthEnds,
} from '../data/net-worth-history.models';
import { NetWorthHistoryService } from '../data/net-worth-history.service';
import { AssetsService } from '../data/assets.service';

const RANGE_KEY: Readonly<Record<HistoryRange, MessageKey>> = {
  '3m': 'netWorth.history.range.threeMonths',
  '1y': 'netWorth.history.range.oneYear',
  all: 'netWorth.history.range.all',
};

/**
 * "1 vehicle, 2 metals and 1 other": the kinds of thing owned and how many of each, from the
 * server's `assetsByKind`, in its order. Counts it was given; nothing is added up here.
 */
export function kindsSaid(
  kinds: readonly KindTotal[],
  t: (key: MessageKey, params: Record<string, string | number>) => string,
): string {
  const parts = kinds
    .filter((kind) => kind.count > 0)
    .map((kind) =>
      t(`netWorth.kindCount.${kind.kind}.${kind.count === 1 ? 'one' : 'other'}` as MessageKey, {
        count: kind.count,
      }),
    );
  if (parts.length < 2) {
    return parts[0] ?? '';
  }
  return t('netWorth.list', { list: parts.slice(0, -1).join(', '), last: parts[parts.length - 1] });
}

/**
 * `/net-worth` — what the household has, minus what it owes, in its base currency
 * (docs/features/net-worth-history.md, docs/features/assets.md).
 *
 * The hero is today's figure (`GET /api/net-worth`), where the line started and the line itself
 * (`GET /api/net-worth/history`), with the line's points as a table on request. Below it, the three
 * parts, each opening its page, and a note for each thing another currency leaves out. Every figure
 * is the server's; nothing here adds anything up. A server a release behind has no history endpoint
 * (404), and then the hero shows today's figure alone.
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
    HeroComponent,
    IconComponent,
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

  /** What is owed, said as the minus it takes off: "−$26,480.00". A sign, not a sum. */
  protected readonly owed = computed(() => {
    if (!this.worth.hasValue()) {
      return '';
    }
    const debts = this.worth.value().debts;
    return (compareAmounts(debts, '0') ?? 0) > 0 ? `-${debts}` : debts;
  });

  protected readonly kinds = computed(() =>
    this.worth.hasValue()
      ? kindsSaid(this.worth.value().assetsByKind, (key, params) => this.i18n.t(key, params))
      : '',
  );

  protected readonly ranges = HISTORY_RANGES;
  protected readonly rangeKey = RANGE_KEY;
  protected readonly range = signal<HistoryRange>('1y');
  protected readonly tableShown = signal(false);

  protected readonly history = rxResource({
    params: () => (this.household() ? this.range() : undefined),
    stream: ({ params }) => this.historyService.history(params),
  });

  /** A 404 is a server a release behind: no line, and no error. */
  protected readonly historyUnsupported = computed(
    () => this.history.status() === 'error' && asApiError(this.history.error()).status === 404,
  );

  protected readonly historyFailure = computed(() =>
    this.history.status() === 'error' && !this.historyUnsupported()
      ? asApiError(this.history.error())
      : null,
  );

  /** Fewer than two points: there is no line yet, and the page says so. */
  protected readonly historyEmpty = computed(
    () => this.history.hasValue() && this.history.value().points.length < 2,
  );

  /** "On September 1 it was $6,444.82." or, once the server sends `change`, "Up $2,140.30 since September". */
  protected readonly startLine = computed<string | null>(() => {
    if (!this.history.hasValue()) {
      return null;
    }
    const history = this.history.value();
    const line = heroLine(history);
    if (line === null) {
      return null;
    }
    const amount = this.i18n.formatMoney(line.amount, history.currency);
    if (line.kind === 'was') {
      return this.i18n.t('netWorth.wasOn', { date: this.dayWords(line.day), amount });
    }
    return this.i18n.t(line.kind === 'up' ? 'netWorth.upSince' : 'netWorth.downSince', {
      amount,
      month: this.monthWords(line.day),
    });
  });

  /** Month ends, oldest first: the table under the line. */
  protected readonly monthly = computed(() =>
    this.history.hasValue() ? monthEnds(this.history.value().points) : [],
  );

  protected readonly yFormat = (amount: string): string =>
    this.i18n.formatMoney(amount, this.history.hasValue() ? this.history.value().currency : '');

  /** One line, net worth at each point the server returned. */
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
        color: 'var(--chart-1)',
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

  protected chooseRange(range: HistoryRange): void {
    this.range.set(range);
  }

  protected toggleTable(): void {
    this.tableShown.update((shown) => !shown);
  }

  /** "US dollars", "euros": a currency's name as a sentence says an amount in it. */
  protected currencyWords(code: string): string {
    try {
      const parts = new Intl.NumberFormat(this.i18n.locale(), {
        style: 'currency',
        currency: code,
        currencyDisplay: 'name',
      }).formatToParts(2);
      return parts.find((part) => part.type === 'currency')?.value ?? code;
    } catch {
      return code;
    }
  }

  /** "September 1" this year, "September 1, 2025" in another. A calendar day, read in UTC. */
  private dayWords(day: string): string {
    const sameYear = day.slice(0, 4) === String(new Date().getFullYear());
    return new Intl.DateTimeFormat(this.i18n.locale(), {
      month: 'long',
      day: 'numeric',
      ...(sameYear ? {} : { year: 'numeric' }),
      timeZone: 'UTC',
    }).format(new Date(day));
  }

  /** "September" this year, "September 2025" in another. */
  private monthWords(day: string): string {
    return day.slice(0, 4) === String(new Date().getFullYear())
      ? this.i18n.formatMonthName(Number(day.slice(5, 7)))
      : this.i18n.formatMonth(day.slice(0, 7));
  }
}
