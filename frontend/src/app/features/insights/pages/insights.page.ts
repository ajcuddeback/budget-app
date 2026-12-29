import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, plotValue } from '../../../core/money';
import { currentPeriod, periodAsDate, shiftPeriod } from '../../../core/period';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { IconName } from '../../../shared/components/icons.generated';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { Tag } from '../../categories/data/tag.models';
import { TagsService } from '../../categories/data/tags.service';
import { CashBackInsightComponent } from '../components/cash-back-insight.component';
import { IncomeBarsComponent } from '../components/income-bars.component';
import {
  ComparedRow,
  Movement,
  VISIBLE_CATEGORIES,
  comparedRows,
  csvFileName,
  lastCompleteMonth,
  lastMonths,
  unfinishedMonth,
} from '../data/reports-data';
import {
  CategorySpending,
  CurrencyIncomeAndSpending,
  CurrencySpending,
  IncomeAndSpending,
  MonthFigures,
  RANGES,
  RangeMonths,
  ReportName,
  SpendingByCategory,
} from '../data/reports.models';
import { ReportsService } from '../data/reports.service';

/** A translated sentence waiting for its parameters — the template does no logic (style guide). */
interface Said {
  readonly key: MessageKey;
  readonly params?: MessageParams;
}

/** One figure a tile shows: its label, the server's amount, and the line under it. */
interface TileView {
  readonly id: string;
  readonly label: Said;
  readonly amount: string;
  readonly note: Said | null;
}

/** One row of "Where {month} went", with everything the template shows already decided. */
interface CategoryRowView {
  readonly id: string;
  readonly name: string;
  readonly archived: boolean;
  readonly spending: string;
  /** `null` for a non-positive row: it has no share and no bar. */
  readonly share: string | null;
  /** The bar's length in percent, from the server's share: geometry, never a figure shown. */
  readonly bar: number;
  readonly children: readonly CategoryRowView[];
}

interface ComparedRowView extends ComparedRow {
  readonly said: Said;
}

/** One row of the "Show as a table" table — exactly one CSV record. */
interface MonthRowView {
  readonly period: string;
  readonly label: string;
  readonly figures: MonthFigures;
}

/**
 * Insights: how the household's money moved over time (docs/features/reporting.md).
 *
 * Three reads of the two reports: the range by month, this month by category, and the last
 * complete month by category for the comparison. **Every figure is the server's**, formatted with
 * `Intl`; the one thing the page works out is a category's difference from the month before,
 * exactly, from two server figures. Each currency stands alone: nothing is converted or combined.
 *
 * A `VIEWER` sees exactly what an `OWNER` sees. There is no write control on this page to hide.
 */
@Component({
  selector: 'app-insights-page',
  imports: [
    AvatarComponent,
    CashBackInsightComponent,
    ErrorAlertComponent,
    IncomeBarsComponent,
    MoneyPipe,
    NoHouseholdComponent,
    RouterLink,
    TranslatePipe,
  ],
  templateUrl: './insights.page.html',
  styleUrl: './insights.page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InsightsPage {
  private readonly reports = inject(ReportsService);
  private readonly tagsService = inject(TagsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly ranges = RANGES;
  /** Less, more or the same, as an icon beside the words that say it. */
  protected readonly movementIcon: Readonly<Record<Movement, IconName>> = {
    less: 'down-left',
    more: 'up-right',
    same: 'check',
  };

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  /** A failure after the page has loaded: a range, a tag or a download that did not come back. */
  protected readonly actionError = signal<ApiError | null>(null);

  protected readonly range = signal<RangeMonths>(12);
  protected readonly selectedCurrency = signal<string | null>(null);
  protected readonly showAll = signal(false);
  protected readonly expanded = signal<ReadonlySet<string>>(new Set());
  protected readonly downloading = signal<ReportName | null>(null);
  protected readonly announcement = signal('');

  /** The household's tags; the Tag choice is offered only when there are some (#96). */
  protected readonly tags = signal<readonly Tag[]>([]);
  /** `''` counts every row; a tag's id counts only the rows that carry it, in every report. */
  protected readonly tagId = signal('');
  protected readonly tagName = computed(
    () => this.tags().find((tag) => tag.id === this.tagId())?.name ?? '',
  );

  /** The month in progress, by the device's date, and the last whole one before it. */
  private readonly thisMonth = currentPeriod();
  private readonly comparedMonth = lastCompleteMonth();

  private readonly income = signal<IncomeAndSpending | null>(null);
  private readonly spending = signal<SpendingByCategory | null>(null);
  private readonly compared = signal<SpendingByCategory | null>(null);

  /** The currencies to choose between: report 1's, base first, in the server's order. */
  protected readonly currencies = computed(
    () => this.income()?.currencies.map((c) => c.currency) ?? [],
  );

  protected readonly currency = computed(
    () => this.selectedCurrency() ?? this.income()?.baseCurrency ?? '',
  );

  private readonly incomeFigures = computed<CurrencyIncomeAndSpending | null>(
    () => this.income()?.currencies.find((c) => c.currency === this.currency()) ?? null,
  );

  private readonly spendingFigures = computed<CurrencySpending | null>(
    () => this.spending()?.currencies.find((c) => c.currency === this.currency()) ?? null,
  );

  /** Nothing recorded in the range: one sentence, not empty bars and a zero average. */
  protected readonly empty = computed(() => (this.incomeFigures()?.transactionCount ?? 0) === 0);

  // ------------------------------------------------------------------------------------ tiles

  /**
   * One figure each, all the server's. The two averages appear only once the server sends them
   * (API gap 9): the page never averages a figure itself.
   */
  protected readonly tiles = computed<readonly TileView[]>(() => {
    const figures = this.incomeFigures();
    if (!figures) {
      return [];
    }
    const over = this.overMonths(figures.completeMonths);
    const tiles: TileView[] = [];
    if (figures.averageSpending) {
      tiles.push({
        id: 'spent',
        label: { key: 'insights.tile.spent' },
        amount: figures.averageSpending,
        note: over,
      });
    }
    if (figures.averageIncome) {
      tiles.push({
        id: 'income',
        label: { key: 'insights.tile.income' },
        amount: figures.averageIncome,
        note: over,
      });
    }
    if (figures.averageKept) {
      tiles.push({
        id: 'kept',
        label: { key: 'insights.tile.kept' },
        amount: figures.averageKept,
        note: over,
      });
    }
    const month = this.spendingFigures();
    const report = this.spending();
    if (month && report) {
      tiles.push({
        id: 'so-far',
        label: { key: 'insights.tile.soFar', params: { month: this.monthName(report.from) } },
        amount: month.spending,
        note: {
          key: 'insights.tile.soFarBefore',
          params: {
            month: this.monthName(report.comparedFrom),
            amount: this.i18n.formatMoney(month.comparedSpending, month.currency),
          },
        },
      });
    }
    return tiles;
  });

  // ------------------------------------------------------------------- coming in, going out

  protected readonly months = computed(() => this.incomeFigures()?.months ?? []);

  /** "Sep": the short month name under each bar pair. */
  protected readonly barLabel = (period: string): string =>
    new Intl.DateTimeFormat(this.i18n.locale(), { month: 'short' }).format(periodAsDate(period));

  protected readonly unfinished = computed<Said | null>(() => {
    const period = unfinishedMonth(this.months());
    return period
      ? { key: 'insights.chart.unfinished', params: { month: this.monthName(period) } }
      : null;
  });

  /** True when a month's spending is negative: the bars hold it at zero, so the page says so. */
  protected readonly hasNegativeSpending = computed(() =>
    this.months().some((month) => (compareAmounts(month.spending, '0') ?? 0) < 0),
  );

  protected readonly monthRows = computed<readonly MonthRowView[]>(() =>
    this.months().map((figures) => {
      const name = this.i18n.formatMonth(figures.period);
      return {
        period: figures.period,
        label: figures.complete ? name : this.i18n.t('insights.soFar', { month: name }),
        figures,
      };
    }),
  );

  protected readonly tableCaption = computed<Said>(() => {
    const report = this.income();
    return {
      key: 'insights.figures.caption',
      params: {
        range: report ? this.i18n.formatMonthRange(report.from, report.to) : '',
        currency: this.currency(),
      },
    };
  });

  // -------------------------------------------------------------------- where {month} went

  protected readonly whereHeading = computed<Said>(() => ({
    key: 'insights.where.heading',
    params: { month: this.monthName(this.thisMonth) },
  }));

  protected readonly whereNothing = computed<Said>(() => ({
    key: 'insights.where.nothing',
    params: { month: this.monthName(this.thisMonth) },
  }));

  protected readonly categoryRows = computed<readonly CategoryRowView[]>(() =>
    (this.spendingFigures()?.categories ?? []).map((row) => this.rowView(row)),
  );

  protected readonly visibleRows = computed(() =>
    this.showAll() ? this.categoryRows() : this.categoryRows().slice(0, VISIBLE_CATEGORIES),
  );

  protected readonly hiddenCount = computed(() =>
    Math.max(0, this.categoryRows().length - VISIBLE_CATEGORIES),
  );

  protected readonly whereUncategorised = computed<string | null>(() => {
    const figures = this.spendingFigures();
    return figures && figures.uncategorised.count > 0 ? figures.uncategorised.spending : null;
  });

  protected readonly whereEmpty = computed(() => {
    const figures = this.spendingFigures();
    return !figures || (figures.categories.length === 0 && figures.uncategorised.count === 0);
  });

  protected readonly showAllSaid = computed<Said>(() =>
    this.showAll()
      ? { key: 'insights.where.showFewer' }
      : { key: 'insights.where.showAll', params: { count: this.categoryRows().length } },
  );

  // ---------------------------------------------------------- compared with the month before

  /** The last complete month against the one before; never the month in progress. */
  protected readonly comparedRows = computed<readonly ComparedRowView[] | null>(() => {
    const rows = comparedRows(this.compared(), this.currency());
    if (!rows) {
      return null;
    }
    const before = this.monthName(shiftPeriod(this.comparedMonth, -1));
    return rows.map((row) => ({ ...row, said: this.movementSaid(row, before) }));
  });

  protected readonly comparedHeading = computed<Said>(() => ({
    key: 'insights.compared.heading',
    params: { month: this.monthName(shiftPeriod(this.comparedMonth, -1)) },
  }));

  constructor() {
    void this.load();
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    // Alongside the reports, not after them; a retry keeps tags it already has.
    if (this.tags().length === 0) {
      void this.loadTags();
    }
    try {
      const [income, spending, compared] = await this.fetchReports(this.tagId());
      this.income.set(income);
      this.spending.set(spending);
      this.compared.set(compared);
      this.noHousehold.set(false);
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 403) {
        this.noHousehold.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  /** A range saves nothing: it asks report 1 again with a different `from`. */
  protected async chooseRange(months: RangeMonths): Promise<void> {
    if (months === this.range()) {
      return;
    }
    this.range.set(months);
    this.actionError.set(null);
    const { from, to } = lastMonths(months);
    try {
      this.income.set(
        await firstValueFrom(this.reports.incomeAndSpending(from, to, this.tagId() || undefined)),
      );
      this.announcement.set(
        this.i18n.t('insights.status.range', { range: this.i18n.t(this.rangeKey(months)) }),
      );
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    }
  }

  /**
   * The Tag choice: every report is asked again, counting only that tag's rows. It saves nothing,
   * like a range. A failure keeps the figures and the choice that were showing.
   */
  protected async chooseTag(tagId: string): Promise<void> {
    if (tagId === this.tagId()) {
      return;
    }
    this.actionError.set(null);
    try {
      const [income, spending, compared] = await this.fetchReports(tagId);
      this.tagId.set(tagId);
      this.income.set(income);
      this.spending.set(spending);
      this.compared.set(compared);
      this.showAll.set(false);
      this.expanded.set(new Set());
      this.announcement.set(
        tagId === ''
          ? this.i18n.t('insights.status.allTags')
          : this.i18n.t('insights.status.tag', { name: this.tagName() }),
      );
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    }
  }

  /** The range by month, this month by category, and the last complete month by category. */
  private fetchReports(
    tagId: string,
  ): Promise<[IncomeAndSpending, SpendingByCategory, SpendingByCategory]> {
    const { from, to } = lastMonths(this.range());
    const tag = tagId || undefined;
    return Promise.all([
      firstValueFrom(this.reports.incomeAndSpending(from, to, tag)),
      firstValueFrom(this.reports.spendingByCategory(this.thisMonth, this.thisMonth, tag)),
      firstValueFrom(this.reports.spendingByCategory(this.comparedMonth, this.comparedMonth, tag)),
    ]);
  }

  /** A failure, or an older server, leaves no tags and so no Tag choice: the page is unchanged. */
  private async loadTags(): Promise<void> {
    this.tags.set(await firstValueFrom(this.tagsService.listOrNone()));
  }

  protected chooseCurrency(currency: string): void {
    this.selectedCurrency.set(currency);
  }

  protected toggleShowAll(): void {
    this.showAll.update((shown) => !shown);
  }

  protected toggleChildren(id: string): void {
    this.expanded.update((open) => {
      const next = new Set(open);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }

  protected isExpanded(id: string): boolean {
    return this.expanded().has(id);
  }

  protected childrenLabel(row: CategoryRowView): string {
    return this.i18n.t(
      this.isExpanded(row.id) ? 'insights.where.hideChildren' : 'insights.where.showChildren',
      { name: row.name },
    );
  }

  protected rangeKey(months: RangeMonths): MessageKey {
    return months === 6 ? 'insights.range.6' : 'insights.range.12';
  }

  protected percent(share: string): string {
    return this.i18n.formatPercent(share);
  }

  /**
   * The file, asked for with `Accept: text/csv` and handed to the browser as a download. Built
   * from the server's bytes untouched: the page neither reads nor rewrites them.
   */
  protected async download(report: ReportName): Promise<void> {
    const period =
      report === 'income-and-spending'
        ? { from: this.income()?.from ?? '', to: this.income()?.to ?? '' }
        : { from: this.thisMonth, to: this.thisMonth };
    if (!period.from || !period.to || this.downloading() !== null) {
      return;
    }
    this.downloading.set(report);
    this.actionError.set(null);
    try {
      const file = await firstValueFrom(
        this.reports.csv(report, period.from, period.to, this.tagId() || undefined),
      );
      const url = URL.createObjectURL(file);
      const link = document.createElement('a');
      link.href = url;
      link.download = csvFileName(report, period.from, period.to);
      link.hidden = true;
      // Attached, and revoked on the next task: Safari and older Firefox can cancel a download
      // from a detached link, or one whose URL is revoked in the same task as the click.
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 0);
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.downloading.set(null);
    }
  }

  protected downloadKey(report: ReportName): MessageKey {
    return this.downloading() === report ? 'insights.downloading' : 'insights.download';
  }

  private overMonths(count: number): Said {
    return count === 1
      ? { key: 'insights.tile.overOne' }
      : { key: 'insights.tile.over', params: { count } };
  }

  /** "August": a month of this year or last, named without its year as the page reads. */
  private monthName(period: string): string {
    return this.i18n.formatMonthName(Number(period.slice(5, 7)));
  }

  private movementSaid(row: ComparedRow, before: string): Said {
    if (row.movement === 'same') {
      return { key: 'insights.compared.same', params: { month: before } };
    }
    return {
      key: row.movement === 'less' ? 'insights.compared.less' : 'insights.compared.more',
      params: { amount: this.i18n.formatMoney(row.difference, this.currency()), month: before },
    };
  }

  private rowView(row: CategorySpending): CategoryRowView {
    return {
      id: row.categoryId,
      name: row.name,
      archived: row.archived,
      spending: row.spending,
      share: row.share,
      bar: row.share ? (plotValue(row.share) ?? 0) * 100 : 0,
      children: row.children.map((child) => this.rowView(child)),
    };
  }
}
