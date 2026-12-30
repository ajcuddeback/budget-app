import {
  ChangeDetectionStrategy,
  Component,
  ResourceRef,
  computed,
  effect,
  inject,
  untracked,
} from '@angular/core';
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
import { BankService } from '../../bank/data/bank.service';
import { BankQuestionsStore } from '../../bank/data/bank-questions.store';
import { bankListed } from '../../bank/data/bank.models';
import { BillMatchesStore } from '../../bills/data/bill-matches.store';
import { BillsService } from '../../bills/data/bills.service';
import { IncomeService } from '../../bills/data/income.service';
import { PeriodSummaryService } from '../../bills/data/summary.service';
import { CheckInPromptComponent } from '../../check-in/components/check-in-prompt.component';
import { DebtPlanService } from '../../debt/data/debt-plan.service';
import { EnvelopePage } from '../../envelopes/data/envelope.models';
import { EnvelopesService } from '../../envelopes/data/envelopes.service';
import { GoalsService } from '../../goals/data/goals.service';
import { ReportsService } from '../../insights/data/reports.service';
import { HandledFooterComponent } from '../../needs-you/components/handled-footer.component';
import { NeedsYouListComponent } from '../../needs-you/components/needs-you-list.component';
import { NeedsYouStore } from '../../needs-you/data/needs-you.store';
import { WhatsNewNoticeComponent } from '../../whats-new/components/whats-new-notice.component';
import { AdviceService } from '../../advice/data/advice.service';
import { knownTips } from '../../advice/data/advice.models';
import { MoneyTipsComponent } from '../../advice/components/money-tips.component';
import { OverByComponent } from '../../advice/components/over-by.component';
import { AccountsCardComponent } from '../components/accounts-card.component';
import { COMING_UP_DAYS, ComingUpCardComponent } from '../components/coming-up-card.component';
import { EnvelopesCardComponent } from '../components/envelopes-card.component';
import { GoalsDebtCardComponent } from '../components/goals-debt-card.component';
import { HeroComponent } from '../../../shared/components/hero.component';
import { HomeHeroComponent } from '../components/hero.component';
import { CardState, HomeCardComponent } from '../components/home-card.component';
import { MatchedLineComponent } from '../components/matched-line.component';
import { SpendingCardComponent } from '../../../shared/components/spending-card.component';
import { HomeWelcomeComponent, SetupSteps, stepsDone } from '../components/welcome.component';
import { firstName } from '../data/hero';

/** Home's *Needs you* shows the first three; the page lists the rest. */
const NEEDS_YOU_ON_HOME = 3;

/**
 * Home (`docs/features/dashboard.md`, *Redesign (A)*): how the month is going, and what needs you.
 *
 * **Each card reads one existing endpoint**, the one its own page reads, in parallel, and loads,
 * fails and retries on its own. No card adds up another's figures. The month is the device's own.
 * Home writes only through *Needs you*'s answers (ADR-0085), which call the same endpoints as that
 * page; after one lands, the hero and Coming up read again. A `VIEWER` sees no answer.
 */
@Component({
  selector: 'app-home-page',
  imports: [
    AccountsCardComponent,
    CheckInPromptComponent,
    ComingUpCardComponent,
    EnvelopesCardComponent,
    GoalsDebtCardComponent,
    HandledFooterComponent,
    HeroComponent,
    HomeCardComponent,
    HomeHeroComponent,
    HomeWelcomeComponent,
    MatchedLineComponent,
    MoneyTipsComponent,
    NeedsYouListComponent,
    NoHouseholdComponent,
    OverByComponent,
    RouterLink,
    SpendingCardComponent,
    TranslatePipe,
    WhatsNewNoticeComponent,
  ],
  providers: [NeedsYouStore, BankQuestionsStore, BillMatchesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './home.page.html',
  styleUrl: './home.page.css',
})
export class HomePage {
  private readonly i18n = inject(I18nService);
  private readonly auth = inject(AuthService);
  private readonly summaryService = inject(PeriodSummaryService);
  private readonly billsService = inject(BillsService);
  private readonly incomeService = inject(IncomeService);
  private readonly envelopesService = inject(EnvelopesService);
  private readonly accountsService = inject(AccountsService);
  private readonly goalsService = inject(GoalsService);
  private readonly debtPlanService = inject(DebtPlanService);
  private readonly assetsService = inject(AssetsService);
  private readonly historyService = inject(NetWorthHistoryService);
  private readonly reportsService = inject(ReportsService);
  private readonly adviceService = inject(AdviceService);
  private readonly bankService = inject(BankService);
  protected readonly needsYou = inject(NeedsYouStore);

  protected readonly now = new Date();
  protected readonly today = currentDate(this.now);
  private readonly period = this.today.slice(0, 7);

  protected readonly household = computed(() => this.auth.membership() !== null);
  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly name = computed(() => firstName(this.auth.user()?.displayName ?? ''));
  /** Every read waits on a household: with none, nothing is asked and the invitation shows. */
  private readonly ask = computed(() => (this.household() ? this.period : undefined));

  protected readonly monthName = computed(() =>
    this.i18n.formatMonthName(Number(this.period.slice(5))),
  );
  protected readonly lastMonthName = computed(() =>
    this.i18n.formatMonth(shiftPeriod(this.period, -1)),
  );
  protected readonly limit = NEEDS_YOU_ON_HOME;

  protected readonly summary = rxResource({
    params: this.ask,
    stream: ({ params }) => this.summaryService.get(params),
  });

  /** This month's bills, and next month's too when the two weeks ahead reach into it. */
  protected readonly bills = rxResource({
    params: this.ask,
    stream: ({ params }) =>
      forkJoin([
        this.billsService.list(params, false),
        this.reachesNext(params) ? this.billsService.list(shiftPeriod(params, 1), false) : of(null),
      ]).pipe(map(([now, later]) => [...now.content, ...(later?.content ?? [])])),
  });

  /** Paychecks to come in the same window. A failure leaves Coming up with its bills only. */
  protected readonly income = rxResource({
    params: this.ask,
    stream: ({ params }) =>
      forkJoin([
        this.incomeService.list(params, false),
        this.reachesNext(params)
          ? this.incomeService.list(shiftPeriod(params, 1), false)
          : of(null),
      ]).pipe(
        map(([now, later]) => [...now.content, ...(later?.content ?? [])]),
        catchError(() => of([])),
      ),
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

  protected readonly tips = computed(() =>
    this.advice.hasValue() ? knownTips(this.advice.value()?.tips ?? []) : [],
  );

  /** Net worth is shown once the household has an asset; a failed read shows nothing. */
  protected readonly netWorth = rxResource({
    params: this.ask,
    stream: () => this.assetsService.netWorth().pipe(catchError(() => of(null))),
  });
  protected readonly worth = computed(() => {
    const worth = this.netWorth.hasValue() ? this.netWorth.value() : null;
    return worth && worth.assetCount > 0 ? worth : null;
  });

  /**
   * Net worth over time, for the line under the figure: asked only once there is a figure to show.
   * A server without the endpoint (404) or any failure leaves the line out, never the card.
   */
  protected readonly netWorthHistory = rxResource({
    params: computed(() => (this.worth() ? this.period : undefined)),
    stream: () => this.historyService.history('all').pipe(catchError(() => of(null))),
  });
  protected readonly history = computed(() =>
    this.netWorthHistory.hasValue() ? this.netWorthHistory.value() : null,
  );

  /** Whether first run offers **Link a bank**: the menus' own rule. */
  protected readonly bankStatus = rxResource({
    params: this.ask,
    stream: () => this.bankService.status().pipe(catchError(() => of(null))),
  });
  protected readonly banksListed = computed(() => {
    const status = this.bankStatus.hasValue() ? this.bankStatus.value() : null;
    return status !== null && bankListed(status);
  });

  protected readonly summaryState = computed(() => cardState(this.summary));
  protected readonly spendingState = computed(() => cardState(this.spending));
  protected readonly billsState = computed(() => cardState(this.bills));
  protected readonly envelopesState = computed(() => cardState(this.envelopes));
  protected readonly accountsState = computed(() => cardState(this.accounts));
  protected readonly goalsState = computed(() => cardState(this.goals));
  protected readonly debtState = computed(() => cardState(this.debt));

  /** No open account yet: the welcome replaces the cards. */
  protected readonly firstRun = computed(
    () => this.accounts.hasValue() && this.accounts.value().content.every((one) => one.archived),
  );

  protected readonly steps = computed<SetupSteps>(() => ({
    accounts: !this.firstRun() && this.accounts.hasValue(),
    plan:
      (this.bills.hasValue() && this.bills.value().length > 0) ||
      (this.income.hasValue() && this.income.value().length > 0),
    envelopes:
      this.envelopes.hasValue() && this.envelopes.value().content.some((one) => !one.archived),
  }));

  /** "Set-up: 1 of 3 done" while the first step is done and another is not. */
  protected readonly setup = computed(() => {
    const steps = this.steps();
    const done = stepsDone(steps);
    if (!steps.accounts || done === 3 || !this.canWrite()) {
      return null;
    }
    return steps.plan ? { done, to: '/budget' } : { done, to: '/bills' };
  });

  protected readonly needsYouShown = computed(
    () => this.needsYou.count() > 0 || this.needsYou.banksInUse() || this.needsYou.saying(),
  );

  constructor() {
    void this.auth.ensureLoaded().then(() => {
      if (this.household()) {
        void this.needsYou.load();
      }
    });
    // An answer moved money or settled a bill: Home says what is true now.
    let first = true;
    effect(() => {
      this.needsYou.answered();
      if (first) {
        first = false;
        return;
      }
      untracked(() => {
        this.summary.reload();
        this.bills.reload();
        this.accounts.reload();
        this.envelopes.reload();
        this.spending.reload();
      });
    });
  }

  protected envelopeCount(page: EnvelopePage): number {
    return this.openCount(page.content);
  }

  protected openCount(rows: readonly { archived: boolean }[]): number {
    return rows.filter((one) => !one.archived).length;
  }

  private reachesNext(period: string): boolean {
    return shiftDate(this.today, COMING_UP_DAYS - 1).startsWith(shiftPeriod(period, 1));
  }
}

function cardState(resource: ResourceRef<unknown>): CardState {
  if (resource.hasValue()) {
    return 'ready';
  }
  return resource.status() === 'error' ? 'failed' : 'loading';
}
