import { ChangeDetectionStrategy, Component, ResourceRef, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, forkJoin, map, of } from 'rxjs';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate, shiftDate, shiftPeriod } from '../../../core/period';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { AccountsService } from '../../accounts/data/accounts.service';
import { AssetsService } from '../../assets/data/assets.service';
import { NetWorthHistoryService } from '../../assets/data/net-worth-history.service';
import { BillsService } from '../../bills/data/bills.service';
import { PeriodSummaryService } from '../../bills/data/summary.service';
import { HomeBankLinesComponent } from '../../bank/components/home-bank-lines.component';
import { CheckInPromptComponent } from '../../check-in/components/check-in-prompt.component';
import { DebtPlanService } from '../../debt/data/debt-plan.service';
import { EnvelopesService } from '../../envelopes/data/envelopes.service';
import { GoalsService } from '../../goals/data/goals.service';
import { ReportsService } from '../../insights/data/reports.service';
import { AccountsCardComponent } from '../components/accounts-card.component';
import { COMING_UP_DAYS, ComingUpCardComponent } from '../components/coming-up-card.component';
import { DebtCardComponent } from '../components/debt-card.component';
import { EnvelopesCardComponent } from '../components/envelopes-card.component';
import { GoalsCardComponent } from '../components/goals-card.component';
import { CardState, HomeCardComponent } from '../components/home-card.component';
import { SpendingCardComponent } from '../../../shared/components/spending-card.component';
import { NetWorthCardComponent } from '../components/net-worth-card.component';
import { WhatsLeftCardComponent } from '../components/whats-left-card.component';
import { WhatsNewNoticeComponent } from '../../whats-new/components/whats-new-notice.component';
import { AdviceService } from '../../advice/data/advice.service';
import { knownTips } from '../../advice/data/advice.models';
import { MoneyTipsComponent } from '../../advice/components/money-tips.component';
import { OverByComponent } from '../../advice/components/over-by.component';

/**
 * Home (`docs/features/dashboard.md`): one window onto each page that already exists.
 *
 * **Writes nothing** but hiding the bank's "matched" line, which a `VIEWER` is not offered. **Each card reads one existing
 * endpoint** — the same one its own page reads — in parallel, and loads, fails and retries on its
 * own. No card adds up another card's figures. The month is the device's own.
 */
@Component({
  selector: 'app-home-page',
  imports: [
    AccountsCardComponent,
    CheckInPromptComponent,
    ComingUpCardComponent,
    DebtCardComponent,
    EnvelopesCardComponent,
    GoalsCardComponent,
    HomeBankLinesComponent,
    HomeCardComponent,
    MoneyTipsComponent,
    NetWorthCardComponent,
    NoHouseholdComponent,
    OverByComponent,
    RouterLink,
    SpendingCardComponent,
    TranslatePipe,
    WhatsLeftCardComponent,
    WhatsNewNoticeComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './home.page.html',
  styleUrl: './home.page.css',
})
export class HomePage {
  private readonly i18n = inject(I18nService);
  private readonly auth = inject(AuthService);
  private readonly summaryService = inject(PeriodSummaryService);
  private readonly billsService = inject(BillsService);
  private readonly envelopesService = inject(EnvelopesService);
  private readonly accountsService = inject(AccountsService);
  private readonly goalsService = inject(GoalsService);
  private readonly debtPlanService = inject(DebtPlanService);
  private readonly assetsService = inject(AssetsService);
  private readonly reportsService = inject(ReportsService);
  private readonly historyService = inject(NetWorthHistoryService);
  private readonly adviceService = inject(AdviceService);

  private readonly now = new Date();
  protected readonly today = currentDate(this.now);
  private readonly period = this.today.slice(0, 7);

  protected readonly household = computed(() => this.auth.membership() !== null);
  /** The quick actions open a write; a `VIEWER` is not offered them. */
  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  /** Every read waits on a household: with none, nothing is asked and the invitation shows. */
  private readonly ask = computed(() => (this.household() ? this.period : undefined));

  protected readonly monthName = computed(() => this.i18n.formatMonth(this.period));
  protected readonly lastMonthName = computed(() =>
    this.i18n.formatMonth(shiftPeriod(this.period, -1)),
  );
  protected readonly heading = computed(() => {
    const [year, month] = this.period.split('-').map(Number);
    return this.i18n.t('home.heading', {
      month: this.monthName(),
      day: this.now.getDate(),
      days: new Date(year, month, 0).getDate(),
    });
  });

  protected readonly summary = rxResource({
    params: this.ask,
    stream: ({ params }) => this.summaryService.get(params),
  });

  /** This month's bills, and next month's too when the two weeks ahead reach into it. */
  protected readonly bills = rxResource({
    params: this.ask,
    stream: ({ params }) => {
      const next = shiftPeriod(params, 1);
      const reachesNext = shiftDate(this.today, COMING_UP_DAYS - 1).startsWith(next);
      return forkJoin([
        this.billsService.list(params, false),
        reachesNext ? this.billsService.list(next, false) : of(null),
      ]).pipe(map(([now, later]) => [...now.content, ...(later?.content ?? [])]));
    },
  });

  protected readonly envelopes = rxResource({
    params: this.ask,
    stream: ({ params }) => this.envelopesService.list(params, false),
  });

  protected readonly accounts = rxResource({
    params: this.ask,
    stream: () => this.accountsService.list(false),
  });

  protected readonly goals = rxResource({
    params: this.ask,
    stream: () => this.goalsService.list(false),
  });

  protected readonly debt = rxResource({
    params: this.ask,
    stream: () => this.debtPlanService.get(),
  });

  /** Where this month's spending went: Insights' own report, for this one month. */
  protected readonly spending = rxResource({
    params: this.ask,
    stream: ({ params }) => this.reportsService.spendingByCategory(params, params),
  });

  /**
   * Over by and the tips (money-flow.md, #30, #31): beside What's left, never in its way. A
   * failure, a server a release behind included, leaves them out without a word.
   */
  protected readonly advice = rxResource({
    params: this.ask,
    stream: ({ params }) => this.adviceService.get(params).pipe(catchError(() => of(null))),
  });

  /** The tips this client can say. Home writes nothing, so they are not dismissed here. */
  protected readonly tips = computed(() =>
    this.advice.hasValue() ? knownTips(this.advice.value()?.tips ?? []) : [],
  );

  protected readonly summaryState = computed(() => cardState(this.summary));
  protected readonly spendingState = computed(() => cardState(this.spending));
  protected readonly billsState = computed(() => cardState(this.bills));
  protected readonly envelopesState = computed(() => cardState(this.envelopes));
  protected readonly accountsState = computed(() => cardState(this.accounts));
  protected readonly goalsState = computed(() => cardState(this.goals));
  protected readonly debtState = computed(() => cardState(this.debt));

  protected readonly netWorth = rxResource({
    params: this.ask,
    stream: () => this.assetsService.netWorth(),
  });

  /**
   * Net worth is shown once the household has an asset, and never while unknown: a household that
   * records no assets sees Home as it was, and a failed read does not add a card that says so.
   */
  protected readonly netWorthShown = computed(
    () => this.netWorth.hasValue() && this.netWorth.value().assetCount > 0,
  );

  /**
   * The last year, for the card's sparkline. Asked only when the card shows, and any failure —
   * a server a release behind (404) included — leaves the sparkline out without a word: the card's
   * figures do not depend on it.
   */
  protected readonly history = rxResource({
    params: () => (this.netWorthShown() ? true : undefined),
    stream: () => this.historyService.history('1y'),
  });

  /** A household with no debts has nothing for this card to say, so it is not shown. */
  protected readonly debtShown = computed(
    () => !this.debt.hasValue() || this.debt.value().debtCount > 0,
  );
}

function cardState(resource: ResourceRef<unknown>): CardState {
  if (resource.hasValue()) {
    return 'ready';
  }
  return resource.status() === 'error' ? 'failed' : 'loading';
}
