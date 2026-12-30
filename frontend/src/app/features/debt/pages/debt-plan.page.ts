import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import {
  addAmounts,
  amountFraction,
  compareAmounts,
  sameAmount,
  trimAmount,
} from '../../../core/money';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import {
  ChartMarker,
  ChartPoint,
  ChartSeries,
  LineChartComponent,
} from '../../../shared/components/line-chart.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { HeroComponent } from '../../../shared/components/hero.component';
import { HelpToggleComponent } from '../../../shared/components/help-toggle.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { CardPaymentNoticeComponent } from '../../accounts/components/card-payment-notice.component';
import { isOpenCard } from '../../accounts/data/card-payment.models';
import { PayACardSheetComponent } from '../../accounts/pages/pay-a-card-sheet.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Bill } from '../../bills/data/bills.models';
import { BillsService } from '../../bills/data/bills.service';
import { currentPeriod } from '../../../core/period';
import { DebtDialogComponent } from '../components/debt-dialog.component';
import {
  DebtChoice,
  PlannedExtraDialogComponent,
} from '../components/planned-extra-dialog.component';
import {
  DebtFormValue,
  buildDebtCreate,
  buildDebtPatch,
  monthsBetween,
  patchIsEmpty,
} from '../data/debt-patch';
import {
  BeforeAfter,
  CurrencyGroup,
  Debt,
  DebtList,
  InterestSaved,
  PayoffStrategy,
  Plan,
  Rung,
  SeriesPoint,
  StrategyProjection,
  TypeGroup,
  balanceSourceKey,
  debtTypeKey,
  excludedNoRateKey,
  projectionReasonKey,
  heldFlat,
  savedReasonKey,
  strategyKey,
} from '../data/debt.models';
import {
  HistoryWords,
  PAID_MONTHS_SHOWN,
  PLAN_HISTORY_RANGES,
  PlanHistory,
  PlanHistoryRange,
  actualSeries,
  hasActualLine,
  milestoneMarkers,
  paidMostRecentFirst,
  projectionPoints,
  todayMarker,
} from '../data/debt-history.models';
import { DebtPlanService } from '../data/debt-plan.service';
import {
  buildCreatePlannedExtra,
  buildUpdatePlannedExtra,
  isPastMonth,
  plannedExtraPatchIsEmpty,
  plannedExtraProgress,
  planTopRungName,
} from '../data/planned-extra';
import { PlannedExtra, PlannedExtraFormValue } from '../data/planned-extra.models';
import { PlannedExtrasService } from '../data/planned-extras.service';
import { PlannedExtraLimitsLoader } from '../data/planned-extra-limits.loader';
import { DebtsService } from '../data/debts.service';
import { DebtMoreMenuComponent } from '../components/debt-more-menu.component';
import { followCandidates } from '../data/follow-card';
import { NgTemplateOutlet } from '@angular/common';

/** A translated sentence waiting for its parameters — the template does no logic (style guide). */
interface Said {
  readonly key: MessageKey;
  readonly params?: MessageParams;
}

/** One debt as both structures render it: a table row on desktop, a ladder card on a phone. */
interface DebtRowView {
  readonly id: string;
  readonly name: string;
  /** Whether this rung has somewhere to go. The first has no up; the last has no down. */
  readonly canMoveUp: boolean;
  readonly canMoveDown: boolean;
  readonly currency: string;
  readonly balance: string;
  readonly naming: Said;
  /** *"Changes from January 2027"* when terms are already scheduled to change; else `null`. */
  readonly nextChange: string | null;
  readonly rung: number | null;
  readonly rate: Said;
  readonly rateSolved: boolean;
  /** The ladder's sentence: *"Clears January 2028"*, *"April 2030 on minimums"*, or why not. */
  readonly clears: Said;
  /**
   * The table's cell, when there is a month: the month alone under the column's own "Clears", and
   * what it assumes on a line beneath. `null` when there is no month and the sentence is the cell.
   */
  readonly clearsCell: { readonly month: string; readonly basis: Said | null } | null;
  /** The plan gave this debt no date, so the row is dated on the debt's own payment. */
  readonly clearsOnOwn: boolean;
  readonly paying: Said;
  /** *"42% paid"*; the full figures are on the detail page. */
  readonly progress: Said | null;
  /** How much of the bar is filled, as a percentage — geometry, never money. */
  readonly progressFill: number;
  readonly balanceNote: Said;
  readonly balanceEstimated: boolean;
  readonly debt: Debt;
  /** *Pay extra* is offered; for a card it opens Pay a card on the debt page (#172). */
  readonly canPayExtra: boolean;
  /** When the plan's money starts rolling onto it, or that it takes none. */
  readonly rollOver?: Said | null;
  /** *"22.9% · $185.00 + $260.00 extra a month"*. */
  readonly meta: Said;
  /** *"42% paid · Gone January 2028"*, or the clears sentence alone. */
  readonly line: Said;
  /** Where the balance comes from, as a chip: an estimate, the bank, or by hand with its date. */
  readonly chip: ChipView;
}

/** A chip's words and tone. One shape, so the shared chip component can take it over whole. */
interface ChipView {
  readonly tone: 'warning' | 'bank' | 'by-hand';
  readonly said: Said;
}

/** One of the plan card's four figures. */
interface FigureView {
  readonly label: MessageKey;
  readonly amount: string;
  readonly currency: string;
  /** Interest saved is ours, never the lender's: it always carries the Estimate chip. */
  readonly estimate: boolean;
}

/** The plan card: the sentence, what is left to go, and the four figures. */
interface PlanCardView {
  /** *"Debt-free by April 2029."*; `null` when the plan does not clear, which says so instead. */
  readonly debtFree: Said | null;
  readonly toGo: Said;
  readonly sooner: Said | null;
  readonly figures: readonly FigureView[];
  readonly otherCurrencies: Said | null;
}

/** The Interest card: three figures, each an estimate, or why there are none. */
interface InterestView {
  readonly currency: string;
  readonly rows: readonly { readonly label: MessageKey; readonly amount: string }[];
  readonly reasons: readonly Said[];
}

/** Interest saved and the two before-and-after charts. */
interface SavedView {
  readonly lines: readonly Said[];
  readonly interest: readonly ChartSeries[];
  readonly balance: readonly ChartSeries[];
}

/** One debt type the household has. */
interface TypeGroupView {
  readonly id: string;
  readonly name: string;
  readonly when: Said;
  readonly owed: Said;
  readonly saved: Said | null;
}

/** One comparison card. */
interface StrategyCardView {
  readonly strategy: PayoffStrategy;
  readonly name: string;
  readonly rationale: MessageKey;
  readonly selected: boolean;
  readonly debtFree: Said;
  readonly firstWin: Said | null;
  readonly totalInterest: string | null;
}

/** One month of *Paid each month*, with what part of it went to a planned extra (#68). */
interface PaidMonthView {
  readonly month: string;
  readonly paid: string;
  /** The parts of payments linked to planned extras that month, or `null` when none or zero. */
  readonly plannedExtra: string | null;
}

/** One line of *Upcoming planned extras*. */
interface UpcomingExtraView {
  readonly id: string;
  /** The full row, for the edit sheet. */
  readonly row: PlannedExtra;
  /** A past month is history: deleted, never changed. */
  readonly editable: boolean;
  readonly monthLabel: string;
  /** `YYYY-MM`, for the period pipe. */
  readonly month: string;
  readonly amount: string;
  readonly currency: string;
  /** *"Let the plan decide (Visa now)"* or the debt's name. */
  readonly name: Said;
  readonly progress: Said;
  /** Where the money goes instead, when the debt it was planned for no longer takes it. */
  readonly rollsOn: Said | null;
  readonly note: string | null;
  /** No rung can take it, so the plan does not count it. */
  readonly notNeeded: boolean;
  /** *"$1,400.00 to Visa"*, or the amount alone when the plan decides and nothing can take it. */
  readonly title: Said;
  /** *"Planned for August · waiting for the payment"*. */
  readonly status: Said;
  /** *"When a $1,400.00 payment reaches Visa, Nightjar Budget asks if it's this one."* */
  readonly asks: Said | null;
  /**
   * The debt *I've paid it* opens in its Pay extra form, which links the payment to that debt's
   * first open planned extra this month (not always this row, when two land on one debt). Only
   * this month's unpaid rows with a debt to go to.
   */
  readonly payDebtId: string | null;
  /** The debt it goes to, or `''` while the plan decides and nothing can take it. */
  readonly goesTo: string;
}

/** One month of *Show as a table*: still owed on the plan, and on minimums only. */
interface TableRowView {
  readonly month: string;
  /** `null` where the line has ended: a month neither line reached is never filled in here. */
  readonly plan: string | null;
  readonly baseline: string | null;
}

/** What *Balance to zero* says about the past: its note, its range switch and what was paid. */
interface HistoryView {
  /** A sentence under the chart: where the line starts, or why there is none yet. */
  readonly note: Said | null;
  /** The range switch is offered once there is a line to range over. */
  readonly ranges: boolean;
  /** Passed months, most recent first, capped unless the household asked for all of them. */
  readonly paid: readonly PaidMonthView[];
  readonly paidTotal: number;
  readonly paidCapped: boolean;
}

/** Everything one currency's section draws. */
interface GroupView {
  readonly currency: string;
  readonly planCurrency: boolean;
  readonly headline: Said;
  readonly assumption: string;
  readonly series: readonly ChartSeries[];
  readonly unavailable: string;
  readonly marker: ChartMarker | null;
  readonly cards: readonly StrategyCardView[];
  /** What the order in force costs, when it is not one of the two cards below. */
  readonly selected: Said | null;
  readonly comparison: Said | null;
  /** *"18 months sooner and $2,769.40 less interest than minimums alone"*, when there is one. */
  readonly extraSaves: Said | null;
  readonly rows: readonly DebtRowView[];
  /** Whether any row is dated on its own payment, which the list then has to explain. */
  readonly ownDates: boolean;
  /** A vertical mark at each rung's payoff month, labelled with its name (or its group's). */
  readonly markers: readonly ChartMarker[];
  /** What names the list under the chart: payoffs alone, or Today and milestones with them. */
  readonly markersLabel: MessageKey;
  /** The plan's own history, for the plan's currency when the server has it; else `null`. */
  readonly history: HistoryView | null;
  /** Avalanche and snowball clear on the same month. */
  readonly snowballSame: boolean;
  /** From when the plan no longer needs part of its money. */
  readonly returned: Said | null;
  readonly saved: SavedView | null;
  /** *Show as a table*: the plan's line month by month, with minimums only beside it. */
  readonly table: readonly TableRowView[];
  readonly tableBaseline: boolean;
}

/**
 * The what-if's step, in the household's base currency.
 *
 * A round figure in whatever the household's money is, the way the designs put it — not a
 * converted one, and never read back from the server. It is added to the plan's extra by
 * `core/money.ts`'s exact `bigint` arithmetic and handed to a `GET` that **writes nothing**; every
 * figure the sentence then states comes back from the server.
 */
const WHAT_IF_STEP = '50';

/**
 * Debt plan — in what order do I attack these, and when am I free?
 *
 * Six behaviours here are the feature's rules rather than UI taste, and each would otherwise
 * render as a lie:
 *
 * - **Both strategies are always drawn**, whichever is selected. The comparison is a product
 *   requirement — *"compute both, show both, let the household choose"* — not a view of the
 *   selection.
 * - **`extra` can be negative** (ADR-0036): a debt owing less than its own minimum clears in month
 *   one, and `minimum + extra` is what was really allocated. The row says *"all that is left to
 *   clear it"* rather than putting a minus sign beside the word "extra".
 * - **A rate that is neither entered nor derivable says so.** `aprDerivable: false` with a null
 *   `apr` never prints 0% — a figure nobody can check is worse than an admission.
 * - **A stale balance asks for a statement.** Past twelve estimated months the screen stops
 *   extrapolating and says what it needs.
 * - **The empty state renders no chart, no $0 and no debt-free date.** A household with no debt
 *   being told it is debt-free *this month* reads as a bug, not a congratulation.
 * - **A `VIEWER` sees every figure and has no control at all** — not disabled-looking, absent.
 *
 * Nothing here does arithmetic on money except the what-if's `+50`, which is `core/money.ts`'s
 * exact `bigint` path and goes to a projection that stores nothing, and the width of a progress
 * bar, which is a ratio drawn and never stated. Every figure on screen is a string the server
 * computed (ADR-0006).
 */
@Component({
  selector: 'app-debt-plan-page',
  imports: [
    RouterLink,
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    PeriodPipe,
    ErrorAlertComponent,
    FieldErrorComponent,
    NoHouseholdComponent,
    LineChartComponent,
    HelpToggleComponent,
    ChipComponent,
    HeroComponent,
    DebtDialogComponent,
    PlannedExtraDialogComponent,
    ConfirmDialogComponent,
    PayACardSheetComponent,
    CardPaymentNoticeComponent,
    DebtMoreMenuComponent,
    NgTemplateOutlet,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './debt-plan.page.html',
  styleUrl: './debt-plan.page.css',
})
export class DebtPlanPage {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly debtsService = inject(DebtsService);
  private readonly plans = inject(DebtPlanService);
  private readonly plannedExtraService = inject(PlannedExtrasService);
  protected readonly limits = new PlannedExtraLimitsLoader(this.plannedExtraService);
  private readonly accountsService = inject(AccountsService);
  private readonly billsService = inject(BillsService);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  private readonly plan = signal<Plan | null>(null);
  protected readonly debts = signal<DebtList | null>(null);
  private readonly whatIf = signal<Plan | null>(null);

  /**
   * The plan's actual history (#73). `null` before it arrives and for good when the server cannot
   * answer — a release behind (404) or any failure — and then the chart is exactly what it was.
   */
  private readonly history = signal<PlanHistory | null>(null);
  protected readonly ranges = PLAN_HISTORY_RANGES;
  protected readonly range = signal<PlanHistoryRange>('all');
  private readonly paidAll = signal(false);
  /** Which history request is the current one: a slow answer to an old range must not win. */
  private historyRequest = 0;
  protected readonly accounts = signal<readonly Account[]>([]);
  protected readonly bills = signal<readonly Bill[]>([]);

  protected readonly dialog = signal<{ debt: Debt | null } | null>(null);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);

  /** The planned extra being added (`row: null`, *Plan one*) or changed, or `null`. */
  protected readonly extraDialog = signal<{ readonly row: PlannedExtra | null } | null>(null);
  /** **Pay a card** is open: the same sheet Transactions opens (#66). */
  protected readonly payingCards = signal(false);
  /** What the last card payment did, in the sheet's own sentences. */
  protected readonly cardNotice = signal<readonly string[]>([]);
  /** *Show as a table* under Balance to zero. */
  protected readonly chartTable = signal(false);
  protected readonly removingExtra = signal<PlannedExtra | null>(null);
  protected readonly thisMonth = currentPeriod();
  protected readonly debtChoices = computed<readonly DebtChoice[]>(() =>
    (this.debts()?.debts ?? []).map((debt) => ({ id: debt.id, name: debt.name })),
  );
  protected readonly planTarget = computed(() => planTopRungName(this.plan()));

  protected readonly savingStrategy = signal(false);
  protected readonly savingAmount = signal(false);
  protected readonly editingAmount = signal(false);

  /**
   * The monthly amount the plan spends — **the one figure every date on this page derives from**.
   *
   * It had nowhere to be entered: the header strip reported it and nothing set it, so a household
   * could read a debt-free date computed from a number they had never been asked for. It is a
   * plain amount beside the figure it changes, and a `PUT` with the plan's version, so two members
   * editing it collide rather than one silently winning.
   *
   * Unsigned `type="text"` with `inputmode="decimal"`, never `type="number"` (ADR-0006).
   */
  readonly amountForm = this.fb.group({
    extraAmount: ['', [Validators.required, Validators.pattern(/^\d{1,15}(\.\d{1,4})?$/)]],
  });

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  /**
   * Nothing recorded yet.
   *
   * Read from the debts the household has, not from the plan's `debtCount`: a debt that is paid
   * off or archived is not ranked, and a household that has cleared everything has not gone back
   * to never having had a debt.
   */
  protected readonly empty = computed(() => (this.debts()?.debts.length ?? 0) === 0);

  /** Pay a card needs an open card to pay. */
  protected readonly hasOpenCard = computed(() =>
    this.accounts().some((account) => isOpenCard(account)),
  );

  /**
   * The plan card, for the plan currency's group and the selected order. Every figure is the
   * server's: the sentence's month, what is owed, how much sooner, and the four amounts.
   */
  protected readonly planCard = computed<PlanCardView | null>(() => {
    const plan = this.plan();
    const group = this.planGroup();
    if (!plan || !group) {
      return null;
    }
    const month = group.selected.debtFreeMonth;
    const owed = this.money(group.owed, group.currency);
    const count = group.selected.rungs.length;
    const sooner = group.interestSaved?.monthsSooner ?? null;
    const saved = group.interestSaved?.saved ?? null;
    const others = plan.currencies.length - 1;
    const toGo: Said =
      count === 1
        ? { key: 'debt.plan.toGoOne', params: { owed } }
        : { key: 'debt.plan.toGoMany', params: { owed, count } };
    const figures: Omit<FigureView, 'currency'>[] = [
      { label: 'debt.plan.eachMonth', amount: plan.monthlyAmount, estimate: false },
      { label: 'debt.plan.minimums', amount: plan.minimums, estimate: false },
      { label: 'debt.plan.yourExtra', amount: plan.extraAmount, estimate: false },
      ...(saved === null
        ? []
        : [{ label: 'debt.plan.interestSaved' as const, amount: saved, estimate: true }]),
    ];
    return {
      debtFree:
        month === null
          ? null
          : { key: 'debt.plan.debtFree', params: { month: this.i18n.formatMonth(month) } },
      toGo,
      sooner:
        sooner === null || sooner <= 0
          ? null
          : sooner === 1
            ? { key: 'debt.plan.soonerOne' }
            : { key: 'debt.plan.soonerMany', params: { count: sooner } },
      figures: figures.map((figure) => ({ ...figure, currency: plan.currency })),
      otherCurrencies:
        !plan.mixedCurrency || others < 1
          ? null
          : others === 1
            ? { key: 'debt.plan.otherCurrencyOne' }
            : { key: 'debt.plan.otherCurrencyMany', params: { count: others } },
    };
  });

  /** The Interest card: minimums only, the plan, and what it saves. Each figure an estimate. */
  protected readonly interest = computed<InterestView | null>(() => {
    const group = this.planGroup();
    const saved = group?.interestSaved ?? null;
    if (!group || saved === null) {
      return null;
    }
    const excluded = excludedNoRateKey(saved);
    if (saved.reason !== null || saved.saved === null) {
      return {
        currency: group.currency,
        rows: [],
        reasons: [{ key: savedReasonKey(saved.reason) }, ...(excluded ? [excluded] : [])],
      };
    }
    return {
      currency: group.currency,
      rows: [
        { label: 'debt.interest.baseline', amount: saved.baselineInterest ?? '0' },
        { label: 'debt.interest.plan', amount: saved.planInterest ?? '0' },
        { label: 'debt.interest.saved', amount: saved.saved },
      ],
      reasons: excluded ? [excluded] : [],
    };
  });

  /** Every planned extra for this month and later, in every currency, soonest first. */
  protected readonly extras = computed<readonly UpcomingExtraView[]>(() =>
    (this.plan()?.plannedExtras ?? []).map((extra) => this.upcomingExtraOf(extra)),
  );

  /** *"$260.00 every month"*, the plan's own extra, or that there is none yet. */
  protected readonly monthlyExtra = computed<Said | null>(() => {
    const plan = this.plan();
    if (!plan) {
      return null;
    }
    return compareAmounts(plan.extraAmount, '0') === 0
      ? { key: 'debt.extras.noMonthly' }
      : {
          key: 'debt.extras.monthly',
          params: { amount: this.money(plan.extraAmount, plan.currency) },
        };
  });

  protected readonly strategies = computed(() =>
    (['AVALANCHE', 'SNOWBALL', 'CUSTOM'] as const).map((strategy) => ({
      strategy,
      name: this.i18n.t(strategyKey(strategy)),
      selected: this.plan()?.strategy === strategy,
    })),
  );

  protected readonly selectedStrategyName = computed(() => {
    const plan = this.plan();
    return plan ? this.i18n.t(strategyKey(plan.strategy)) : '';
  });

  /**
   * How the list says which order it is in.
   *
   * Its own sentence for `CUSTOM`, because the template that works for the named strategies —
   * *"{strategy} order."* — produces *"Your own order order."* for this one. Seen in a snapshot,
   * not in a test.
   */
  protected readonly orderSaid = computed<Said>(() =>
    this.plan()?.strategy === 'CUSTOM'
      ? { key: 'debt.orderCustom' }
      : { key: 'debt.order', params: { strategy: this.selectedStrategyName() } },
  );

  protected readonly tableCaption = computed<Said>(() =>
    this.plan()?.strategy === 'CUSTOM'
      ? { key: 'debt.tableCaptionCustom' }
      : { key: 'debt.tableCaption', params: { strategy: this.selectedStrategyName() } },
  );

  /** *"$645/mo committed · $560 of it strategic"* — the two terms the API defines. */
  protected readonly header = computed<Said | null>(() => {
    const plan = this.plan();
    const group = this.planGroup();
    if (!plan || !group) {
      return null;
    }
    return {
      key: 'debt.header',
      params: {
        committed: this.money(plan.monthlyAmount, plan.currency),
        strategic: this.money(group.surplus, group.currency),
      },
    };
  });

  /**
   * *"Extra $100 · plus $185 freed from Visa"* — what the strategic part is made of, once a payoff
   * has left a minimum in the plan. Absent until one has, when the header already says it all.
   */
  protected readonly freedLine = computed<Said | null>(() => {
    const plan = this.plan();
    if (!plan || plan.freedFrom.length === 0) {
      return null;
    }
    const params = {
      extra: this.money(plan.extraAmount, plan.currency),
      freed: this.money(plan.freedAmount, plan.currency),
    };
    return plan.freedFrom.length === 1
      ? { key: 'debt.freed.one', params: { ...params, name: plan.freedFrom[0].name } }
      : { key: 'debt.freed.many', params: { ...params, count: plan.freedFrom.length } };
  });

  protected readonly mixedCurrency = computed(() => this.plan()?.mixedCurrency === true);

  /**
   * The comparison's own action — *"Use avalanche"*.
   *
   * Offered only when it is not already the selection, and only to somebody who may write: a
   * control that is always on screen and always refused teaches people to ignore refusals.
   */
  protected readonly offerAvalanche = computed(
    () => this.canWrite() && this.plan() !== null && this.plan()?.strategy !== 'AVALANCHE',
  );

  /**
   * *"Minimums · each counted once in Bills &amp; Income (the car payment is its bill row) —
   * $645"*.
   *
   * **The total of the minimums**, which is what "counted once" is a claim about: all of them are
   * committed, and the rule is that none is committed *twice*. The smaller figure — the part not
   * already carried by a bill row — is the one Bills &amp; Income subtracts, and it is shown
   * there, beside the three terms it belongs with, because the split depends on the month and this
   * page names none.
   */
  protected readonly footer = computed<Said | null>(() => {
    const debts = this.debts();
    if (!debts) {
      return null;
    }
    return {
      key: 'debt.footer',
      params: { minimums: this.money(debts.debtMinimums, debts.currency) },
    };
  });

  /** One section per currency, the household's own first (ADR-0022). */
  protected readonly groups = computed<readonly GroupView[]>(() => {
    const plan = this.plan();
    const debts = this.debts();
    if (!plan || !debts) {
      return [];
    }
    return plan.currencies.map((group) => this.viewOf(plan, group, debts));
  });

  /**
   * One line per debt type, soonest cleared first, as the server sorted them. Shown only
   * where there are two or more types: one group is the plan itself.
   */
  protected readonly typeGroups = computed<readonly TypeGroupView[]>(() => {
    const groups = this.plan()?.groups ?? [];
    return groups.length > 1 ? groups.map((group) => this.typeGroupOf(group)) : [];
  });

  private typeGroupOf(group: TypeGroup): TypeGroupView {
    const when: Said =
      group.paidOffMonth !== null
        ? {
            key: 'debt.groups.paidOff',
            params: { month: this.i18n.formatMonth(group.paidOffMonth) },
          }
        : group.debtFreeMonth !== null
          ? {
              key: 'debt.groups.debtFree',
              params: { month: this.i18n.formatMonth(group.debtFreeMonth) },
            }
          : { key: 'debt.groups.never' };
    const owed = this.money(group.owed, group.currency);
    const saved = group.interestSaved;
    return {
      id: `${group.type}-${group.currency}`,
      name: this.i18n.t(debtTypeKey(group.type)),
      when,
      owed:
        group.debtCount === 1
          ? { key: 'debt.groups.owedOne', params: { owed } }
          : { key: 'debt.groups.owedMany', params: { owed, count: group.debtCount } },
      saved: this.groupSaved(saved ?? null, group.currency),
    };
  }

  /**
   * A type's saving in one line: the figure, saying when it leaves out a debt with no rate, or
   * the ask for a rate where that is all the type has.
   */
  private groupSaved(saved: InterestSaved | null, currency: string): Said | null {
    if (saved?.reason === 'rate-unknown') {
      return { key: 'debt.saved.reason.rate-unknown' };
    }
    if (!saved || saved.reason !== null || saved.saved === null) {
      return null;
    }
    const params = { saved: this.money(saved.saved, currency) };
    const excluded = saved.excludedNoRate ?? 0;
    return excluded === 0
      ? { key: 'debt.saved.groupLine', params }
      : excluded === 1
        ? { key: 'debt.saved.groupLineExcludesOne', params }
        : { key: 'debt.saved.groupLineExcludesMany', params: { ...params, count: excluded } };
  }

  // ----------------------------------------------------------- remove from plan, put back

  /** Every debt, the archived ones included. */
  private readonly everyDebt = signal<readonly Debt[]>([]);

  /** Removed from the plan (archived): behind *Show N archived*, each with **Put back**. */
  protected readonly archived = computed(() => this.everyDebt().filter((debt) => debt.archived));
  protected readonly showArchived = signal(false);
  protected readonly removing = signal<Debt | null>(null);
  protected readonly archiveBusy = signal(false);

  /** Whether a row's More offers Follow the linked card (ADR-0092): a card it may follow exists. */
  protected canFollow(debt: Debt): boolean {
    return followCandidates(debt, this.accounts(), this.everyDebt()).length > 0;
  }

  /** Follow the linked card opens on the debt's own page, where the two balances are shown. */
  protected openFollow(debt: Debt): void {
    void this.router.navigate(['/debt-plan', debt.id], { queryParams: { follow: 'ask' } });
  }

  protected openRemove(debt: Debt): void {
    this.actionError.set(null);
    this.removing.set(debt);
  }

  protected closeRemove(): void {
    this.removing.set(null);
  }

  protected async remove(): Promise<void> {
    const debt = this.removing();
    if (!debt) {
      return;
    }
    await this.archiveWrite(
      () => firstValueFrom(this.debtsService.archive(debt.id)),
      'debt.archive.removed',
    );
  }

  protected async putBack(debt: Debt): Promise<void> {
    await this.archiveWrite(
      () => firstValueFrom(this.debtsService.unarchive(debt.id)),
      'debt.archive.putBackDone',
    );
  }

  private async archiveWrite(request: () => Promise<unknown>, done: MessageKey): Promise<void> {
    if (this.archiveBusy()) {
      return;
    }
    this.archiveBusy.set(true);
    this.actionError.set(null);
    this.notice.set(null);
    try {
      await request();
      this.removing.set(null);
      this.notice.set(done);
      await this.reload();
    } catch (thrown) {
      this.removing.set(null);
      this.actionError.set(asApiError(thrown));
    } finally {
      this.archiveBusy.set(false);
    }
  }

  /** Debts outside every ladder — settled, or at zero. Listed, never silently dropped. */
  protected readonly unranked = computed<readonly DebtRowView[]>(() => {
    const debts = this.debts();
    if (!debts) {
      return [];
    }
    return debts.debts
      .filter((debt) => debt.rung === null)
      .map((debt) => this.rowOf(debt, null, null));
  });

  /** *"Adding $50/mo would make you debt-free in March 2029 — 3 months sooner."* */
  protected readonly whatIfSaid = computed<Said | null>(() => {
    const plan = this.plan();
    const alternative = this.whatIf();
    if (!plan || !alternative) {
      return null;
    }
    const now = this.planGroupOf(plan)?.selected.debtFreeMonth ?? null;
    const then = this.planGroupOf(alternative)?.selected.debtFreeMonth ?? null;
    const sooner = monthsBetween(then, now);
    if (then === null || sooner === null) {
      return null;
    }
    const params = {
      step: this.money(WHAT_IF_STEP, plan.currency),
      month: this.i18n.formatMonth(then),
      months: sooner,
    };
    if (sooner <= 0) {
      // True and worth saying: past a certain point the ladder is bounded by the smallest debt's
      // own arithmetic, and claiming "0 months sooner" as a win would be a sales pitch.
      return { key: 'debt.whatIf.noChange', params };
    }
    return { key: sooner === 1 ? 'debt.whatIf.oneMonth' : 'debt.whatIf.months', params };
  });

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
    try {
      await this.read();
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

  /**
   * The plan, the debts, and the two lists the dialog offers as links.
   *
   * Both of the first two, not one: the plan carries the order, the allocation and both
   * projections, and the debts list carries the balance's provenance, the progress and the
   * counted-once totals. A page that derived either from the other would eventually disagree with
   * the server about one of them.
   */
  private async read(): Promise<void> {
    const [plan, debts, accounts, bills, every] = await Promise.all([
      firstValueFrom(this.plans.get()),
      firstValueFrom(this.debtsService.list()),
      firstValueFrom(this.accountsService.list()),
      firstValueFrom(this.billsService.list(currentPeriod(), false)),
      // The archived ones, for Show archived and Put back. Never a reason to fail the page.
      firstValueFrom(this.debtsService.list(true)).catch((): DebtList | null => null),
    ]);
    this.plan.set(plan);
    this.debts.set(debts);
    this.everyDebt.set(every?.debts ?? debts.debts);
    this.accounts.set(accounts.content);
    this.bills.set(bills.content);
    await Promise.all([this.readWhatIf(plan), this.readHistory()]);
  }

  /**
   * The plan's history, as its own request.
   *
   * Separate and failure-tolerant, like the what-if: a server a release behind answers 404, and a
   * failure of any kind leaves the chart as it was. Never a reason to fail the page.
   */
  private async readHistory(): Promise<void> {
    const request = ++this.historyRequest;
    try {
      const answer = await firstValueFrom(this.plans.history(this.range()));
      if (request === this.historyRequest) {
        this.history.set(answer);
      }
    } catch {
      if (request === this.historyRequest) {
        this.history.set(null);
      }
    }
  }

  protected rangeName(range: PlanHistoryRange): MessageKey {
    return range === '1y' ? 'debt.history.range.oneYear' : 'debt.history.range.all';
  }

  protected chooseRange(range: PlanHistoryRange): void {
    if (range !== this.range()) {
      this.range.set(range);
      void this.readHistory();
    }
  }

  protected showAllPaid(all: boolean): void {
    this.paidAll.set(all);
  }

  protected readonly paidExpanded = this.paidAll.asReadonly();

  /**
   * The what-if, as its own request.
   *
   * Separate and failure-tolerant: it is a sentence under the ladder, and a plan nobody can read
   * because the hypothetical failed is a worse page than a plan without the hypothetical.
   */
  private async readWhatIf(plan: Plan): Promise<void> {
    this.whatIf.set(null);
    const group = this.planGroupOf(plan);
    if (!group || plan.debtCount === 0) {
      return;
    }
    // Exact bigint addition of two decimal strings (core/money.ts). The result is a query
    // parameter on a read-only projection, never a figure sent to be stored as truth.
    const more = addAmounts([plan.extraAmount, WHAT_IF_STEP]);
    if (more === null) {
      return;
    }
    try {
      this.whatIf.set(await firstValueFrom(this.plans.projection({ extraAmount: more })));
    } catch {
      this.whatIf.set(null);
    }
  }

  private async reload(): Promise<void> {
    try {
      await this.read();
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    }
  }

  // ------------------------------------------------------------------------------ the strategy

  /**
   * Choosing a strategy, which is a **write**: it changes every projection the household acts on.
   *
   * The server refuses a `VIEWER` and the screen offers them no control, which is two layers
   * rather than one.
   */
  protected async choose(strategy: PayoffStrategy): Promise<void> {
    const plan = this.plan();
    if (!plan || plan.strategy === strategy || this.savingStrategy()) {
      return;
    }
    if (strategy === 'CUSTOM') {
      // Your own order starts from the order on screen. Without sending it, switching would leave
      // every debt unplaced, the ladder would fall back to the avalanche ordering, and the first
      // move would happen against an order nobody had seen.
      await this.saveOrder(plan.version, this.rankedIds(), () =>
        this.notice.set('debt.strategySaved'),
      );
      return;
    }
    this.savingStrategy.set(true);
    this.actionError.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(this.plans.update({ version: plan.version, strategy }));
      this.notice.set('debt.strategySaved');
      await this.reload();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.savingStrategy.set(false);
    }
  }

  // --------------------------------------------------------------------------------- the debts

  /** Opens the extra for editing, filled with what the plan currently says. */
  protected editAmount(): void {
    const plan = this.plan();
    if (!plan) {
      return;
    }
    this.amountForm.reset({ extraAmount: trimAmount(plan.extraAmount) }, { emitEvent: false });
    this.actionError.set(null);
    this.notice.set(null);
    this.editingAmount.set(true);
  }

  protected cancelAmount(): void {
    this.editingAmount.set(false);
  }

  /**
   * Saves the extra. The minimums are always planned on top of nothing: the server adds them.
   *
   * The figure is a string from the first keystroke to the request body (ADR-0006) — nothing here
   * parses it, and every date that comes back is the server's.
   */
  protected async saveAmount(): Promise<void> {
    const plan = this.plan();
    if (!plan || this.savingAmount()) {
      return;
    }
    if (this.amountForm.invalid) {
      this.amountForm.markAllAsTouched();
      return;
    }
    const extraAmount = this.amountForm.getRawValue().extraAmount.trim();
    if (sameAmount(extraAmount, plan.extraAmount)) {
      this.editingAmount.set(false);
      return;
    }
    this.savingAmount.set(true);
    this.actionError.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(this.plans.update({ version: plan.version, extraAmount }));
      this.editingAmount.set(false);
      this.notice.set('debt.extraAmountSaved');
      await this.reload();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.savingAmount.set(false);
    }
  }

  /**
   * Whether the household is arranging its own order, which is when the moves appear.
   *
   * Only under `CUSTOM`: under avalanche or snowball the order is the strategy's, and offering to
   * move a rung that the next read would put back is a control that does nothing.
   */
  protected readonly arranging = computed(
    () => this.canWrite() && this.plan()?.strategy === 'CUSTOM',
  );

  /** What was just moved and where it landed, for the live region. */
  protected readonly announcement = signal('');

  /**
   * Every ranked debt, rung 1 first, across every currency.
   *
   * **The whole order, not one group's.** `PUT /api/debt-plan` reads `customOrder` as the
   * complete instruction and clears the position of any debt the list leaves out, so sending one
   * currency's ladder would silently unplace the other's.
   */
  private rankedIds(): string[] {
    return this.groups().flatMap((group) => group.rows.map((row) => row.id));
  }

  /**
   * Moves a rung one place, and asks the server for the plan that follows.
   *
   * The new order is applied by the server and read back, never spliced into the plan here: every
   * date, every allocation and the debt-free month depend on the order, and only the server
   * computes them. A local reorder would show the new positions beside the old dates.
   */
  protected async move(currency: string, id: string, by: -1 | 1): Promise<void> {
    const plan = this.plan();
    if (!plan || !this.arranging() || this.savingStrategy()) {
      return;
    }
    const group = this.groups().find((one) => one.currency === currency);
    const within = group?.rows.map((row) => row.id) ?? [];
    const at = within.indexOf(id);
    const to = at + by;
    if (at === -1 || to < 0 || to >= within.length) {
      return;
    }
    const moved = [...within];
    [moved[at], moved[to]] = [moved[to], moved[at]];
    // Rebuilt across every group, with this group's ladder replaced by the moved one.
    const order = this.groups().flatMap((one) =>
      one.currency === currency ? moved : one.rows.map((row) => row.id),
    );

    const name = group?.rows[at]?.name ?? '';
    await this.saveOrder(plan.version, order, () =>
      this.announcement.set(this.i18n.t('debt.movedTo', { name, rung: to + 1, of: within.length })),
    );
  }

  /**
   * One `PUT` carrying the strategy, the whole order and the version.
   *
   * `409 stale-version` is reported and the page re-read, exactly as the strategy buttons do: two
   * members arranging the same ladder collide rather than one silently winning.
   */
  private async saveOrder(version: number, order: string[], said: () => void): Promise<void> {
    this.savingStrategy.set(true);
    this.actionError.set(null);
    this.notice.set(null);
    this.announcement.set('');
    try {
      await firstValueFrom(this.plans.update({ version, strategy: 'CUSTOM', customOrder: order }));
      await this.reload();
      said();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      await this.reload();
    } finally {
      this.savingStrategy.set(false);
    }
  }

  protected openAdd(): void {
    this.dialogError.set(null);
    this.notice.set(null);
    this.dialog.set({ debt: null });
  }

  protected openEdit(debt: Debt): void {
    this.dialogError.set(null);
    this.notice.set(null);
    this.dialog.set({ debt });
  }

  /** *Plan one*: the planned-extra sheet with no row, for any debt or for the plan to place. */
  protected openPlanOne(): void {
    this.dialogError.set(null);
    this.actionError.set(null);
    this.notice.set(null);
    this.extraDialog.set({ row: null });
  }

  protected openPayCards(): void {
    this.cardNotice.set([]);
    this.payingCards.set(true);
  }

  protected closePayCards(): void {
    this.payingCards.set(false);
  }

  /** The card and its source moved, and so did the plan: read it all again. */
  protected async cardsPaid(lines: readonly string[]): Promise<void> {
    this.payingCards.set(false);
    this.cardNotice.set(lines);
    await this.reload();
  }

  protected toggleChartTable(): void {
    this.chartTable.update((open) => !open);
  }

  protected openEditExtra(row: PlannedExtra): void {
    this.dialogError.set(null);
    this.actionError.set(null);
    this.notice.set(null);
    this.extraDialog.set({ row });
  }

  protected askRemoveExtra(row: PlannedExtra): void {
    this.actionError.set(null);
    this.notice.set(null);
    this.removingExtra.set(row);
  }

  protected closeExtraDialogs(): void {
    this.extraDialog.set(null);
    this.removingExtra.set(null);
    this.dialogBusy.set(false);
    this.dialogError.set(null);
  }

  /**
   * Adds a planned extra (*Plan one*) or saves a change to one; a refusal is said in the sheet, in
   * the server's reasons.
   */
  protected async submitExtra(form: PlannedExtraFormValue): Promise<void> {
    const target = this.extraDialog();
    if (!target || this.dialogBusy()) {
      return;
    }
    const row = target.row;
    if (row === null) {
      this.dialogBusy.set(true);
      this.dialogError.set(null);
      try {
        await firstValueFrom(this.plannedExtraService.create(buildCreatePlannedExtra(form)));
        this.closeExtraDialogs();
        this.notice.set('plannedExtra.added');
        await this.reload();
      } catch (thrown) {
        this.dialogError.set(asApiError(thrown));
      } finally {
        this.dialogBusy.set(false);
      }
      return;
    }
    const patch = buildUpdatePlannedExtra(row, form);
    if (plannedExtraPatchIsEmpty(patch)) {
      this.closeExtraDialogs();
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(this.plannedExtraService.update(row.id, patch));
      this.closeExtraDialogs();
      this.notice.set('plannedExtra.saved');
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /** Deletes the confirmed row. Payments linked to it stay, unlinked. */
  protected async removeExtra(): Promise<void> {
    const row = this.removingExtra();
    if (!row || this.dialogBusy()) {
      return;
    }
    this.dialogBusy.set(true);
    try {
      await firstValueFrom(this.plannedExtraService.remove(row.id));
      this.closeExtraDialogs();
      this.notice.set('plannedExtra.removed');
      await this.reload();
    } catch (thrown) {
      this.closeExtraDialogs();
      this.actionError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected closeDialog(): void {
    this.dialog.set(null);
    this.dialogBusy.set(false);
    this.dialogError.set(null);
  }

  protected async submit(form: DebtFormValue): Promise<void> {
    const target = this.dialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target.debt === null) {
        await firstValueFrom(this.debtsService.create(buildDebtCreate(form)));
        this.notice.set('debt.created');
      } else {
        const patch = buildDebtPatch(target.debt, form);
        if (patchIsEmpty(patch)) {
          this.closeDialog();
          return;
        }
        await firstValueFrom(this.debtsService.update(target.debt.id, patch));
        this.notice.set(
          // Naming the release is the interaction: "change a solved field and it becomes yours",
          // and its mirror — hand one back and the screen says it is solved from now on.
          patch.apr === null ? 'debt.rateReleased' : 'debt.updated',
        );
      }
      this.dialog.set(null);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  // ------------------------------------------------------------------------------ what to show

  private planGroup(): CurrencyGroup | null {
    const plan = this.plan();
    return plan ? this.planGroupOf(plan) : null;
  }

  private planGroupOf(plan: Plan): CurrencyGroup | null {
    return plan.currencies.find((group) => group.planCurrency) ?? plan.currencies[0] ?? null;
  }

  /**
   * One currency's section.
   *
   * The rows are the **debts** in rung order, each joined to its rung for the allocation figures —
   * not the rungs joined to debts. The debts list is what carries the balance's provenance, the
   * progress and the staleness, and a row assembled the other way round would have to invent those
   * for a debt the plan ranked and the list did not return.
   */
  private viewOf(plan: Plan, group: CurrencyGroup, debts: DebtList): GroupView {
    const rungs = new Map(group.selected.rungs.map((rung) => [rung.debtId, rung]));
    const rows = debts.debts
      .filter((debt) => debt.currency === group.currency && debt.rung !== null)
      .sort((left, right) => (left.rung ?? 0) - (right.rung ?? 0))
      .map((debt, at, all) => ({
        ...this.rowOf(debt, rungs.get(debt.id) ?? null, group.selected.reason, {
          at,
          of: all.length,
        }),
        rollOver: this.rollOverOf(rungs.get(debt.id) ?? null, group.currency),
      }));
    const live = this.historyFor(group.currency);
    const today = this.todayOf(live);
    const drawn = hasActualLine(live);
    // The projections start at today once the Actual line is drawn before it; without one they are
    // placed by month, as they always were.
    const projections = this.seriesOf(plan, group, drawn ? today : null);
    const words = this.wordsFor(group.currency);
    const actual = drawn ? actualSeries(live, words) : null;
    const series = actual ? [actual, ...projections] : projections;
    const payoffs = this.payoffMarkersOf(plan, group);
    // Said under the headline, so it compares snowball with the plan in force, not with avalanche.
    const planMonth = group.selected.debtFreeMonth;
    return {
      currency: group.currency,
      planCurrency: group.planCurrency,
      headline: this.headlineOf(group),
      assumption: this.assumptionOf(group),
      series,
      // A ladder with no projection has no series. Saying why beats an axis around an empty box.
      unavailable: projections.some((line) => line.points.length >= 2)
        ? ''
        : this.i18n.t('debt.chart.noLine', {
            reason: this.i18n.t(projectionReasonKey(group.selected.reason ?? '')),
          }),
      marker: this.markerOf(group.selected),
      cards: this.cardsOf(plan, group),
      selected: this.selectedSaid(plan, group),
      comparison: this.comparisonOf(group),
      extraSaves: this.extraSavesOf(group),
      rows,
      ownDates: rows.some((row) => row.clearsOnOwn),
      markers: live
        ? [
            ...(drawn ? milestoneMarkers(live.milestones, words) : []),
            todayMarker(today, words),
            ...payoffs,
          ]
        : payoffs,
      markersLabel: live ? 'debt.history.markers' : 'debt.chart.payoffMarkers',
      history: live ? this.historyViewOf(live) : null,
      snowballSame:
        plan.strategy !== 'SNOWBALL' &&
        planMonth !== null &&
        planMonth === group.snowball.debtFreeMonth,
      returned: group.selected.returned
        ? {
            key: 'debt.returned',
            params: {
              month: this.i18n.formatMonth(group.selected.returned.fromMonth),
              amount: this.money(group.selected.returned.amount, group.currency),
            },
          }
        : null,
      saved: this.savedOf(group.interestSaved ?? null, group.beforeAfter ?? null, group.currency),
      ...this.tableOf(group),
    };
  }

  /** The two projections as rows, matched by month. Read from the server's series as they are. */
  private tableOf(group: CurrencyGroup): Pick<GroupView, 'table' | 'tableBaseline'> {
    const plan = new Map(group.selected.series.map((point) => [point.month, point.balance]));
    const baseline = new Map(
      (group.minimumsOnly?.series ?? []).map((point) => [point.month, point.balance]),
    );
    const months = [...new Set([...plan.keys(), ...baseline.keys()])].sort();
    return {
      table: months.map((month) => ({
        month,
        plan: plan.get(month) ?? null,
        baseline: baseline.get(month) ?? null,
      })),
      tableBaseline: group.minimumsOnly !== null,
    };
  }

  /** One planned extra, worded. The server's `target` is read, never worked out here. */
  private upcomingExtraOf(extra: PlannedExtra): UpcomingExtraView {
    const money = (amount: string) => this.money(amount, extra.currency);
    const progress = plannedExtraProgress(extra);
    const target = extra.target;
    const name: Said =
      extra.debtId !== null
        ? { key: 'plannedExtra.forDebt', params: { name: extra.debtName ?? '' } }
        : target?.debtId
          ? extra.month > currentPeriod()
            ? {
                key: 'plannedExtra.letThePlanDecideIn',
                params: { name: target.name ?? '', month: this.i18n.formatMonth(extra.month) },
              }
            : { key: 'plannedExtra.letThePlanDecideNow', params: { name: target.name ?? '' } }
          : { key: 'plannedExtra.letThePlanDecide' };
    return {
      id: extra.id,
      row: extra,
      editable: !isPastMonth(extra.month, currentPeriod()),
      monthLabel: this.i18n.formatMonth(extra.month),
      month: extra.month,
      amount: extra.amount,
      currency: extra.currency,
      name,
      progress:
        progress === 'paid'
          ? { key: 'plannedExtra.paid' }
          : progress === 'unpaid'
            ? { key: 'plannedExtra.unpaid' }
            : {
                key: 'plannedExtra.partlyPaid',
                params: { paid: money(extra.paid), amount: money(extra.amount) },
              },
      // A debt's row for a debt that has cleared rolls on to the plan's top rung.
      rollsOn:
        extra.debtId !== null && target?.reason === 'paid-off' && target.name
          ? {
              key: 'plannedExtra.rollsOn',
              params: { name: extra.debtName ?? '', target: target.name },
            }
          : null,
      note: extra.note,
      notNeeded: extra.notNeeded === true,
      ...this.extraWordsOf(extra, progress),
    };
  }

  /** The row's title, its status line, the note about the bank, and where *I've paid it* goes. */
  private extraWordsOf(
    extra: PlannedExtra,
    progress: ReturnType<typeof plannedExtraProgress>,
  ): Pick<UpcomingExtraView, 'title' | 'status' | 'asks' | 'payDebtId' | 'goesTo'> {
    const amount = this.money(extra.amount, extra.currency);
    const month = this.i18n.formatMonth(extra.month);
    const goesTo = extra.debtId !== null ? extra.debtName : (extra.target?.name ?? null);
    const debtId = extra.debtId ?? extra.target?.debtId ?? null;
    const waiting = progress !== 'paid' && extra.notNeeded !== true;
    return {
      title: goesTo
        ? { key: 'debt.extras.to', params: { amount, name: goesTo } }
        : { key: 'plannedExtra.forDebt', params: { name: amount } },
      status:
        progress === 'paid'
          ? { key: 'debt.extras.paid', params: { month } }
          : progress === 'unpaid'
            ? { key: 'debt.extras.waiting', params: { month } }
            : {
                key: 'debt.extras.partly',
                params: { month, paid: this.money(extra.paid, extra.currency), amount },
              },
      asks:
        waiting && goesTo
          ? {
              key: 'debt.extras.note',
              params: { amount: this.money(extra.remaining, extra.currency), name: goesTo },
            }
          : null,
      payDebtId: waiting && debtId !== null && extra.month === currentPeriod() ? debtId : null,
      goesTo: goesTo ?? '',
    };
  }

  /** The history, only for the currency it is about and only once the server has answered. */
  private historyFor(currency: string): PlanHistory | null {
    const history = this.history();
    return history !== null && history.currency === currency ? history : null;
  }

  /**
   * Today as `YYYY-MM-DD`: the server's own (the last point of the history, which is live), else
   * the viewer's calendar. A date is a calendar question, not money.
   */
  private todayOf(history: PlanHistory | null): string {
    const last = history?.points[history.points.length - 1];
    if (last) {
      return last.day;
    }
    const now = new Date();
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
  }

  private wordsFor(currency: string): HistoryWords {
    return {
      t: (key, params) => this.i18n.t(key, params),
      money: (amount) => this.money(amount, currency),
      date: (day) => this.i18n.formatDate(day),
    };
  }

  private historyViewOf(history: PlanHistory): HistoryView {
    const all = paidMostRecentFirst(history.paidByMonth);
    const capped = all.length > PAID_MONTHS_SHOWN;
    let note: Said | null = null;
    if (history.startsOn === null) {
      note = { key: 'debt.history.noHistory' };
    } else if (history.startsWith) {
      const date = this.i18n.formatDate(history.startsOn);
      note =
        history.startsWith.part === 'DEBT' && history.startsWith.name
          ? { key: 'debt.history.startsDebt', params: { date, name: history.startsWith.name } }
          : { key: 'debt.history.startsPlan', params: { date } };
    }
    return {
      note,
      ranges: history.startsOn !== null,
      paid: (this.paidAll() ? all : all.slice(0, PAID_MONTHS_SHOWN)).map((row) => ({
        month: row.month,
        paid: row.paid,
        // Absent from a server a release behind, and zero where nothing was linked: neither says
        // anything, so neither is shown.
        plannedExtra:
          row.plannedExtra && !sameAmount(row.plannedExtra, '0') ? row.plannedExtra : null,
      })),
      paidTotal: all.length,
      paidCapped: capped,
    };
  }

  /**
   * A mark at each rung's payoff month — the same month as the rung's *Clears* — labelled with its
   * name, or with its type group's where it is the last of a group of several to clear.
   */
  private payoffMarkersOf(plan: Plan, group: CurrencyGroup): ChartMarker[] {
    const types = new Map(
      (plan.groups ?? [])
        .filter((type) => type.currency === group.currency)
        .map((type) => [type.type, type]),
    );
    return group.selected.rungs
      .filter((rung) => rung.payoffMonth !== null)
      .map((rung) => {
        const month = rung.payoffMonth as string;
        const type = rung.type ? types.get(rung.type) : undefined;
        const name =
          type && type.debtCount > 1 && type.debtFreeMonth === month
            ? this.i18n.t('debt.groups.named', { type: this.i18n.t(debtTypeKey(type.type)) })
            : rung.name;
        return {
          month,
          label: this.i18n.t('debt.chart.payoffMarker', {
            name,
            month: this.i18n.formatMonth(month),
          }),
        };
      });
  }

  /** *"$787.00 once Visa is gone"*: what the rung pays from the month the one above clears. */
  private rollOverOf(rung: Rung | null, currency: string): Said | null {
    if (rung?.noRollOver) {
      return { key: 'debt.rollOver.skips' };
    }
    const roll = rung?.rollOver;
    if (!roll) {
      return null;
    }
    return {
      key: 'debt.rollOver.once',
      params: { amount: this.money(roll.amount, currency), after: roll.afterName },
    };
  }

  /**
   * Interest saved against each debt at its own minimum, with the subtraction shown, and the two
   * before-and-after charts. Every figure is the server's; nothing is subtracted here.
   */
  private savedOf(
    saved: InterestSaved | null,
    lines: BeforeAfter | null,
    currency: string,
  ): SavedView | null {
    if (saved === null) {
      return null;
    }
    const excluded = excludedNoRateKey(saved);
    if (saved.reason !== null || saved.saved === null) {
      return {
        lines: [{ key: savedReasonKey(saved.reason) }, ...(excluded ? [excluded] : [])],
        interest: [],
        balance: [],
      };
    }
    const money = (amount: string | null) => this.money(amount ?? '0', currency);
    const months = saved.monthsSooner ?? 0;
    const sum: Said = {
      key:
        months > 1
          ? 'debt.saved.months'
          : months === 1
            ? 'debt.saved.oneMonth'
            : 'debt.saved.sameMonth',
      params: {
        baseline: money(saved.baselineInterest),
        plan: money(saved.planInterest),
        saved: money(saved.saved),
        months,
      },
    };
    return {
      lines: [
        {
          key: 'debt.saved.baseline',
          params: {
            interest: money(saved.baselineInterest),
            month: this.i18n.formatMonth(saved.baselinePayoffMonth ?? ''),
          },
        },
        {
          key: 'debt.saved.plan',
          params: {
            interest: money(saved.planInterest),
            month: this.i18n.formatMonth(saved.planPayoffMonth ?? ''),
          },
        },
        sum,
        ...(excluded ? [excluded] : []),
        { key: 'debt.saved.estimate' },
      ],
      interest: lines
        ? [
            this.pairLine(
              'interest-plan',
              'debt.saved.linePlan',
              heldFlat(lines.planInterest, lines.baselineInterest),
              'selected',
              currency,
            ),
            this.pairLine(
              'interest-base',
              'debt.saved.lineBaseline',
              lines.baselineInterest,
              'baseline',
              currency,
            ),
          ]
        : [],
      balance: lines
        ? [
            this.pairLine(
              'balance-plan',
              'debt.saved.linePlan',
              lines.planBalance,
              'selected',
              currency,
            ),
            this.pairLine(
              'balance-base',
              'debt.saved.lineBaseline',
              lines.baselineBalance,
              'baseline',
              currency,
            ),
          ]
        : [],
    };
  }

  private pairLine(
    id: string,
    nameKey: MessageKey,
    points: readonly SeriesPoint[],
    role: ChartSeries['role'],
    currency: string,
  ): ChartSeries {
    const name = this.i18n.t(nameKey);
    const plotted = points.map((point) => ({
      month: point.month,
      label: this.i18n.formatMonth(point.month),
      amount: point.balance,
    }));
    const first = plotted[0];
    const last = plotted[plotted.length - 1];
    return {
      id: `${currency}-${id}`,
      name,
      role,
      points: plotted,
      said:
        first && last
          ? this.i18n.t('debt.chart.said', {
              name,
              from: this.money(first.amount, currency),
              fromMonth: first.label,
              to: this.money(last.amount, currency),
              toMonth: last.label,
            })
          : name,
    };
  }

  /** *"$26,480 → $0 · debt-free June 2029 on the current plan"*. */
  private headlineOf(group: CurrencyGroup): Said {
    const owed = this.money(group.owed, group.currency);
    const month = group.selected.debtFreeMonth;
    if (month === null) {
      return {
        key: 'debt.headline.noDate',
        params: {
          owed,
          reason: this.i18n.t(projectionReasonKey(group.selected.reason ?? '')),
        },
      };
    }
    return { key: 'debt.headline', params: { owed, month: this.i18n.formatMonth(month) } };
  }

  /**
   * *"Both lines assume $560/mo"*, plus the stride when the line was thinned.
   *
   * The stride is said out loud rather than assumed away: a client that took one point per month
   * would mislabel the axis of exactly the long plan the server's cap exists for.
   */
  private assumptionOf(group: CurrencyGroup): string {
    const assumes = group.minimumsOnly
      ? this.i18n.t('debt.chart.assumesWithExtra', {
          amount: this.money(group.monthlyAmount, group.currency),
          minimums: this.money(group.minimums, group.currency),
          extra: this.money(group.surplus, group.currency),
        })
      : this.i18n.t('debt.chart.assumes', {
          amount: this.money(group.monthlyAmount, group.currency),
        });
    const stride = Math.max(group.selected.seriesMonthStride, group.avalanche.seriesMonthStride);
    return stride > 1
      ? `${assumes} ${this.i18n.t('debt.chart.stride', { months: stride })}`
      : assumes;
  }

  /**
   * The lines: the plan in force, and the same order with no extra. The other orders are
   * compared in words under *More about this plan*, where both are always shown.
   */
  private seriesOf(plan: Plan, group: CurrencyGroup, today: string | null): readonly ChartSeries[] {
    const lines: ChartSeries[] = [
      this.lineOf(group, group.selected, 'selected', plan.strategy, today),
    ];
    // The same order with no extra, which is what the extra is measured against. The server
    // projects it; nothing here works out what minimums alone would do.
    if (group.minimumsOnly) {
      lines.push(this.lineOf(group, group.minimumsOnly, 'baseline', plan.strategy, today));
    }
    return lines;
  }

  private lineOf(
    group: CurrencyGroup,
    projection: StrategyProjection,
    role: ChartSeries['role'],
    strategy: PayoffStrategy,
    today: string | null,
  ): ChartSeries {
    const name = this.i18n.t(
      role === 'baseline' ? 'debt.chart.legend.minimums' : 'debt.chart.legend.plan',
    );
    const label = (month: string) => this.i18n.formatMonth(month);
    const points: ChartPoint[] =
      today === null
        ? projection.series.map((point) => ({
            month: point.month,
            label: label(point.month),
            amount: point.balance,
          }))
        : projectionPoints(projection.series, today, label);
    const first = points[0];
    const last = points[points.length - 1];
    const said =
      first && last
        ? this.i18n.t('debt.chart.said', {
            name,
            from: this.money(first.amount, group.currency),
            fromMonth: first.label,
            to: this.money(last.amount, group.currency),
            toMonth: last.label,
          })
        : this.i18n.t('debt.chart.saidNothing', {
            name,
            reason: this.i18n.t(projectionReasonKey(projection.reason ?? '')),
          });
    return { id: `${group.currency}-${role}-${strategy}`, name, said, points, role };
  }

  /** What the extra buys against minimums alone — the server's two figures, said. */
  private extraSavesOf(group: CurrencyGroup): Said | null {
    const months = group.monthsSavedByExtra;
    const saved = group.interestSavedByExtra;
    if (months === null || saved === null) {
      return null;
    }
    const interest = this.money(saved, group.currency);
    if (months > 1) {
      return { key: 'debt.extraSaves.months', params: { months, interest } };
    }
    return months === 1
      ? { key: 'debt.extraSaves.oneMonth', params: { interest } }
      : { key: 'debt.extraSaves.sameMonth', params: { interest } };
  }

  private markerOf(projection: StrategyProjection): ChartMarker | null {
    const month = projection.debtFreeMonth;
    return month === null
      ? null
      : {
          month,
          label: this.i18n.t('debt.chart.marker', { month: this.i18n.formatMonth(month) }),
        };
  }

  private cardsOf(plan: Plan, group: CurrencyGroup): readonly StrategyCardView[] {
    return [
      this.cardOf(plan, group.avalanche, 'AVALANCHE', 'debt.rationale.AVALANCHE'),
      this.cardOf(plan, group.snowball, 'SNOWBALL', 'debt.rationale.SNOWBALL'),
    ];
  }

  private cardOf(
    plan: Plan,
    projection: StrategyProjection,
    strategy: PayoffStrategy,
    rationale: MessageKey,
  ): StrategyCardView {
    const month = projection.debtFreeMonth;
    const win = projection.firstWinMonth;
    return {
      strategy,
      name: this.i18n.t(strategyKey(strategy)),
      rationale,
      selected: plan.strategy === strategy,
      debtFree:
        month === null
          ? {
              key: 'debt.card.noDate',
              params: { reason: this.i18n.t(projectionReasonKey(projection.reason ?? '')) },
            }
          : { key: 'debt.card.debtFree', params: { month: this.i18n.formatMonth(month) } },
      firstWin:
        win === null
          ? null
          : { key: 'debt.card.firstWin', params: { month: this.i18n.formatMonth(win) } },
      totalInterest: projection.totalInterest,
    };
  }

  /**
   * What the order in force actually costs, **when it is the household's own**.
   *
   * The two cards are always avalanche and snowball, whichever strategy is selected — that is the
   * product requirement. Under `CUSTOM` neither of them is the plan, so without this the page
   * shows two totals the household is not paying and never names the one they are: rearranging
   * the designs' own ladder moves the interest from $2,880.41 to $4,568.81 and both cards carry
   * on reading as before.
   *
   * Omitted for `AVALANCHE` and `SNOWBALL`, where the matching card already says it.
   */
  private selectedSaid(plan: Plan, group: CurrencyGroup): Said | null {
    if (plan.strategy !== 'CUSTOM') {
      return null;
    }
    const month = group.selected.debtFreeMonth;
    const interest = group.selected.totalInterest;
    if (month === null || interest === null) {
      return {
        key: 'debt.yourOrder.noDate',
        params: { reason: this.i18n.t(projectionReasonKey(group.selected.reason ?? '')) },
      };
    }
    return {
      key: 'debt.yourOrder',
      params: {
        month: this.i18n.formatMonth(month),
        amount: this.money(interest, group.currency),
      },
    };
  }

  /**
   * The sentence that compares them — *"either is a good answer"*.
   *
   * It states which costs less interest and which clears the first debt sooner, and it **invents
   * no difference figure**: computing "$780 less" in the browser would be arithmetic on money, and
   * both totals are already on the cards for anybody who wants to subtract them. The ordering is
   * exact (`core/money.ts` compares `bigint` minor units) rather than a parse.
   */
  private comparisonOf(group: CurrencyGroup): Said | null {
    const avalanche = group.avalanche;
    const snowball = group.snowball;
    if (avalanche.totalInterest === null || snowball.totalInterest === null) {
      return null;
    }
    const cheaper = compareAmounts(avalanche.totalInterest, snowball.totalInterest);
    const sooner = monthsBetween(snowball.firstWinMonth, avalanche.firstWinMonth);
    if (cheaper === null) {
      return null;
    }
    if (cheaper === 0 && (sooner === null || sooner === 0)) {
      return { key: 'debt.comparison.same' };
    }
    const params: MessageParams = {
      cheaper: this.i18n.t(strategyKey(cheaper <= 0 ? 'AVALANCHE' : 'SNOWBALL')),
      sooner: this.i18n.t(strategyKey('SNOWBALL')),
      months: sooner === null ? 0 : Math.abs(sooner),
    };
    if (sooner === null || sooner <= 0) {
      return { key: 'debt.comparison.cheaperOnly', params };
    }
    return { key: 'debt.comparison.both', params };
  }

  /**
   * One debt as the plan sees it.
   *
   * **`rung` is where the dates come from, not `debt`.** `DebtResponse.payoffMonth` is this debt's
   * projection *on its own minimum, alone* — the comparison line, not the plan — and on this
   * household's fixtures it reads 2034 for a student loan the plan clears in 2029. Putting that in
   * a column headed "Clears", on a page headlined "debt-free April 2029", tells somebody their
   * plan does something it does not do. The at-minimum date is a real figure and belongs on the
   * detail page's chart, under a label that says what it is — and here only when the plan has
   * **no** date for the debt, labelled *"on minimums"*, because then there is no plan for it to
   * contradict and *"No date yet"* tells the household nothing.
   */
  private rowOf(
    debt: Debt,
    rung: Rung | null,
    planReason: string | null,
    place: { readonly at: number; readonly of: number } = { at: 0, of: 1 },
  ): DebtRowView {
    const clears: Pick<DebtRowView, 'clears' | 'clearsCell'> = rung
      ? // The plan's own answer for this debt, with the plan's reason when there is no date.
        {
          clears: this.clearsOf(rung.payoffMonth, planReason ?? debt.projectionReason),
          clearsCell:
            rung.payoffMonth === null
              ? null
              : { month: this.i18n.formatMonth(rung.payoffMonth), basis: null },
        }
      : this.ownClearsOf(debt);
    const rate = this.rateOf(debt.apr, debt.aprDerivable);
    const paying: Said = rung
      ? this.payingOf(rung.minimum, rung.extra, rung.monthlyAmount, debt.currency, rung.rung)
      : {
          key: 'debt.paying.none',
          params: { amount: this.money(debt.minimumPayment, debt.currency) },
        };
    const progress = this.progressOf(debt);
    return {
      id: debt.id,
      name: debt.name,
      canMoveUp: place.at > 0,
      canMoveDown: place.at < place.of - 1,
      currency: debt.currency,
      balance: debt.balance,
      naming: debt.servicer
        ? {
            key: 'debt.naming',
            params: { type: this.i18n.t(debtTypeKey(debt.type)), servicer: debt.servicer },
          }
        : { key: debtTypeKey(debt.type) },
      nextChange: debt.nextTermsChange
        ? this.i18n.t('terms.debt.changesFrom', {
            month: this.i18n.formatMonth(debt.nextTermsChange),
          })
        : null,
      rung: debt.rung,
      rate,
      // Only beside a rate there actually is. "Rate not available — Solved" is a contradiction:
      // the tag means "this figure was worked out", and there is no figure.
      rateSolved: debt.aprSource === 'SOLVED' && debt.apr !== null,
      ...clears,
      clearsOnOwn: rung === null,
      paying,
      progress,
      meta: {
        key: 'debt.rung.meta',
        params: {
          rate: this.i18n.t(rate.key, rate.params),
          paying: this.i18n.t(paying.key, paying.params),
        },
      },
      line: progress
        ? {
            key: 'debt.rung.line',
            params: {
              progress: this.i18n.t(progress.key, progress.params),
              clears: this.i18n.t(clears.clears.key, clears.clears.params),
            },
          }
        : clears.clears,
      chip: this.chipOf(debt),
      progressFill: this.progressFillOf(debt),
      balanceNote: this.balanceNoteOf(debt),
      balanceEstimated: debt.balanceSource === 'ESTIMATED' || debt.balanceStale,
      debt,
      // A card's Pay extra opens Pay a card on the debt page (#172).
      canPayExtra: true,
    };
  }

  /**
   * Where the balance comes from, in a chip: *Estimate* for a figure rolled forward or past its
   * cap, *Bank* for one the bank or a card's ledger keeps, else *By hand* with the day it was true.
   */
  private chipOf(debt: Debt): ChipView {
    if (debt.balanceSource === 'ESTIMATED' || debt.balanceStale) {
      return { tone: 'warning', said: { key: 'debt.chip.estimate' } };
    }
    if (
      debt.balanceSource === 'LINKED_STATEMENT' ||
      debt.balanceFromAccount === true ||
      (debt.bankCheck ?? null) !== null
    ) {
      return { tone: 'bank', said: { key: 'debt.chip.bank' } };
    }
    return {
      tone: 'by-hand',
      said: { key: 'debt.chip.byHand', params: { date: this.i18n.formatDate(debt.balanceAsOf) } },
    };
  }

  /** A rate that was neither entered nor derived says so. **It never prints 0%.** */
  private rateOf(apr: string | null, derivable: boolean): Said {
    if (apr !== null) {
      return { key: 'debt.rate.value', params: { rate: this.i18n.formatRate(apr) } };
    }
    return { key: derivable ? 'debt.rate.notEntered' : 'debt.rate.unavailable' };
  }

  /**
   * When a debt clears, or **why it does not** — which is a fact about the terms, not an error.
   *
   * `never-clears` is the common real case: a card's real minimum is a percentage of the balance,
   * so a household entering last month's flat figure hits it legitimately. The cell says so in a
   * few words; the detail page says it in the arithmetic's own terms.
   */
  private clearsOf(payoffMonth: string | null, reason: string | null): Said {
    if (payoffMonth !== null) {
      return { key: 'debt.clears.on', params: { month: this.i18n.formatMonth(payoffMonth) } };
    }
    return reason === 'never-clears'
      ? { key: 'debt.clears.never' }
      : { key: 'debt.clears.unknown' };
  }

  /**
   * When a debt the plan has not dated clears **on its own payment** — the server's
   * `DebtResponse.payoffMonth`, never a figure worked out here.
   *
   * Without a plan the server pays each debt its minimum, so that is what the date is called. A
   * payment the household entered is named with its amount instead: calling it "on minimums"
   * would describe a payment they are not making. With no payment at all, a `payoffMonth` is the
   * one the household entered and nothing projected, so it is not offered as a projection.
   */
  private ownClearsOf(debt: Debt): Pick<DebtRowView, 'clears' | 'clearsCell'> {
    const month = debt.payoffMonth;
    if (debt.projectionReason === 'never-clears') {
      return { clears: { key: 'debt.clears.never' }, clearsCell: null };
    }
    if (month === null || debt.payment === null) {
      return { clears: { key: 'debt.clears.unknown' }, clearsCell: null };
    }
    const said = this.i18n.formatMonth(month);
    if (sameAmount(debt.payment, debt.minimumPayment)) {
      return {
        clears: { key: 'debt.clears.onMinimums', params: { month: said } },
        clearsCell: { month: said, basis: { key: 'debt.clears.basisMinimums' } },
      };
    }
    const amount = this.money(debt.payment, debt.currency);
    return {
      clears: { key: 'debt.clears.atPayment', params: { month: said, amount } },
      clearsCell: { month: said, basis: { key: 'debt.clears.basisPayment', params: { amount } } },
    };
  }

  /**
   * What a rung is paying, in the allocation rule's own words.
   *
   * **`extra` is negative** for a debt that owes less than its own minimum and clears in month one
   * (ADR-0036). `minimum + extra` is still exactly what the plan allocates, so the figure is true
   * — but "extra &minus;$65" is not a sentence anybody can act on, so that case gets its own.
   */
  private payingOf(
    minimum: string,
    extra: string,
    allocated: string,
    currency: string,
    rung: number,
  ): Said {
    const sign = compareAmounts(extra, '0');
    if (sign !== null && sign < 0) {
      return {
        key: 'debt.paying.clearsIt',
        params: { amount: this.money(allocated, currency) },
      };
    }
    if (sign === 0) {
      return {
        key: rung === 1 ? 'debt.paying.minimumOnly' : 'debt.paying.minimumUntil',
        params: { amount: this.money(minimum, currency) },
      };
    }
    return {
      key: 'debt.paying.minimumPlusExtra',
      params: {
        minimum: this.money(minimum, currency),
        extra: this.money(extra, currency),
      },
    };
  }

  /**
   * *"42% paid"* — **absent** when there is no original balance. The amounts behind it are on the
   * detail page; in a list row they made the cell three times the width of the figure it explains.
   */
  private progressOf(debt: Debt): Said | null {
    if (debt.progressPercent === null || debt.originalBalance === null) {
      return null;
    }
    return {
      key: 'debt.progressShort',
      params: { percent: this.i18n.formatRate(debt.progressPercent) },
    };
  }

  /**
   * The bar beside it: the one place on this page an amount becomes a `number`, as a ratio
   * computed in exact `bigint` minor units (`core/money.ts#amountFraction`). Clamped to the bar;
   * the percentage beside it is the server's figure either way.
   */
  private progressFillOf(debt: Debt): number {
    if (debt.paidOffSoFar === null || debt.originalBalance === null) {
      return 0;
    }
    const fraction = amountFraction(debt.paidOffSoFar, debt.originalBalance);
    return fraction === null || fraction <= 0 ? 0 : Math.min(fraction, 1) * 100;
  }

  /**
   * What kind of figure the balance is. **No two sources render identically.**
   *
   * A stale estimate is its own answer: past twelve months with no confirmation the screen asks
   * for a statement figure rather than showing a year of extrapolation as though it were known.
   */
  private balanceNoteOf(debt: Debt): Said {
    if (debt.balanceStale) {
      return {
        key: 'debt.balance.stale',
        params: { date: this.i18n.formatDate(debt.anchorDate) },
      };
    }
    if (debt.balanceSource === 'ESTIMATED') {
      return { key: 'debt.balance.estimated', params: { months: debt.estimatedMonths } };
    }
    return {
      key: balanceSourceKey(debt.balanceSource),
      params: { date: this.i18n.formatDate(debt.balanceAsOf) },
    };
  }

  /** A figure formatted for the viewer, from the string the server sent (ADR-0006). */
  private money(amount: string | null, currency: string): string {
    return this.i18n.formatMoney(amount, currency);
  }
}
