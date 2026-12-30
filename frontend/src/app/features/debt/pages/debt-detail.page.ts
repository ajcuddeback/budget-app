import { PayACardSheetComponent } from '../../accounts/pages/pay-a-card-sheet.component';
import { CardPaymentNoticeComponent } from '../../accounts/components/card-payment-notice.component';
import { CreditUsageComponent } from '../../../shared/components/credit-usage.component';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { map } from 'rxjs/operators';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, sameAmount, trimAmount } from '../../../core/money';
import { currentPeriod } from '../../../core/period';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import {
  ChartMarker,
  ChartSeries,
  LineChartComponent,
} from '../../../shared/components/line-chart.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { PayLinkComponent } from '../../../shared/components/pay-link.component';
import { HelpToggleComponent } from '../../../shared/components/help-toggle.component';
import { TermsHistoryComponent } from '../../../shared/components/terms-history.component';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Asset } from '../../assets/data/asset.models';
import { debtEquitySaid } from '../../assets/data/asset-text';
import { bankLines } from '../../bank/data/bank-check';
import { AssetsService } from '../../assets/data/assets.service';
import { Bill } from '../../bills/data/bills.models';
import { BillsService } from '../../bills/data/bills.service';
import { ConfirmEstimateComponent } from '../components/confirm-estimate.component';
import { DebtDialogComponent } from '../components/debt-dialog.component';
import { LogPaymentComponent } from '../components/log-payment.component';
import { PlannedExtraDialogComponent } from '../components/planned-extra-dialog.component';
import { PlannedExtrasListComponent } from '../components/planned-extras-list.component';
import { OldStatementComponent } from '../components/old-statement.component';
import { DebtMoreMenuComponent } from '../components/debt-more-menu.component';
import { FollowCardDialogComponent } from '../components/follow-card-dialog.component';
import { canFollowACard, followCandidates, suggestedCard } from '../data/follow-card';
import {
  BalanceFormValue,
  DebtFormValue,
  PaymentFormValue,
  buildConfirmBalance,
  buildDebtPatch,
  buildLogPayment,
  monthBefore,
  monthsBetween,
  patchIsEmpty,
} from '../data/debt-patch';
import {
  Debt,
  DebtDetail,
  DebtPayment,
  PaymentPreview,
  PreviewPaymentRequest,
  Schedule,
  SeriesPoint,
  TermSource,
  UpdateDebtRequest,
  balanceSourceKey,
  debtTypeKey,
  isPaymentPreview,
  projectionReasonKey,
  provenanceKey,
  heldFlat,
  savedReasonKey,
} from '../data/debt.models';
import {
  DebtTermsRow,
  KeptBalance,
  KeptBalancePage,
  PastBalanceRequest,
} from '../data/debt-history.models';
import { debtTermsHistory } from '../data/debt-terms-history';
import { DEBT_TABS, DebtTab, DebtTabService, isDebtTab } from '../data/debt-tab.service';
import { DebtsService } from '../data/debts.service';
import {
  buildCreatePlannedExtra,
  buildUpdatePlannedExtra,
  isPastMonth,
  plannedExtraPatchIsEmpty,
} from '../data/planned-extra';
import { PlannedExtra, PlannedExtraFormValue } from '../data/planned-extra.models';
import { PlannedExtrasService } from '../data/planned-extras.service';
import { PlannedExtraLimitsLoader } from '../data/planned-extra-limits.loader';

/** A translated sentence waiting for its parameters — the template does no logic. */
interface Said {
  readonly key: MessageKey;
  readonly params?: MessageParams;
}

/** One year of the schedule, collapsed under its own totals. */
interface ScheduleYearView {
  readonly year: number;
  readonly summary: Said;
  readonly months: readonly {
    readonly month: string;
    readonly paid: string;
    readonly interest: string;
    readonly principal: string;
    readonly owed: string;
    /** What a planned extra added to the month's payment, or `null` in a month with none. */
    readonly plannedExtra: string | null;
  }[];
}

/**
 * One cell of the solver panel, with **which of the three kinds of figure it is**.
 *
 * `ENTERED` carries no tag — an unmarked cell is the household's own word. `SOLVED` carries
 * `Solved`. `FROM_PLAN` says *from your plan*. A `null` source is a cell with no figure at all,
 * which is not the same as a zero and is never tagged.
 */
interface TermCell {
  readonly id: string;
  readonly label: MessageKey;
  readonly value: string;
  readonly source: TermSource | null;
  /** No figure: a rate that was neither entered nor derivable, or an absent original balance. */
  readonly missing: MessageKey | null;
}

/** One row of the history, with how it got here. */
interface PaymentRow {
  readonly id: string;
  readonly payment: DebtPayment;
  readonly provenance: MessageKey;
  readonly paidFrom: string | null;
  /** The account a recorded payment was taken out of (#88), or null. */
  readonly takenFrom: string | null;
  /** The account a card payment came from, when one logged this payment: it is undone on the card. */
  readonly cardPayment: { readonly account: string } | null;
  /** *"Counts $1,500.00 toward December 2026's planned extra"*, for a linked payment. */
  readonly plannedExtra: Said | null;
}

/**
 * One debt: what its terms are, and what has actually been paid against it.
 *
 * Six behaviours here are the feature's rules rather than UI taste:
 *
 * - **Three labels, not two.** Entered cells carry nothing, derived ones carry `Solved`, and the
 *   payment the plan assigned says *from your plan*. A figure the app worked out must never be
 *   mistaken for one the household asserted — that is what the whole panel exists for, and the
 *   count above it (*"4 entered · 3 solved"*) is computed from the cells rather than written down.
 * - **The balance is never solved.** It is the one number a household can read off a statement,
 *   and it moves through its own endpoint with the date it was true, never through the terms
 *   editor.
 * - **The at-minimum line is the comparison, not the plan**, and is labelled as such. It is the
 *   same figure deliberately kept off the plan page's "Clears" column, and this is where it
 *   belongs.
 * - **An inferred split is never shown as a confirmed one.** Every payment row says how it got
 *   here, and a `STATEMENT_CORRECTION` says so in the household's own words.
 * - **Progress is absent without an original balance**, never rendered as 0%.
 * - **A `VIEWER` sees every figure and has no control at all** — no *Edit terms*, no *Log a
 *   payment*, no *Confirm*.
 */
@Component({
  selector: 'app-debt-detail-page',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    LineChartComponent,
    DebtDialogComponent,
    LogPaymentComponent,
    PlannedExtraDialogComponent,
    PlannedExtrasListComponent,
    ConfirmEstimateComponent,
    OldStatementComponent,
    ConfirmDialogComponent,
    PayLinkComponent,
    HelpToggleComponent,
    TermsHistoryComponent,
    CreditUsageComponent,
    PayACardSheetComponent,
    CardPaymentNoticeComponent,
    DebtMoreMenuComponent,
    FollowCardDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './debt-detail.page.html',
  styleUrl: './debt-detail.page.css',
})
export class DebtDetailPage {
  private readonly debtsService = inject(DebtsService);
  private readonly plannedExtrasService = inject(PlannedExtrasService);
  protected readonly limits = new PlannedExtraLimitsLoader(this.plannedExtrasService);
  private readonly assetsService = inject(AssetsService);
  private readonly accountsService = inject(AccountsService);
  private readonly billsService = inject(BillsService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);
  private readonly remembered = inject(DebtTabService);
  private readonly route = inject(ActivatedRoute);

  /** The route takes the debt's **id**, not a slug: a slug would leak the name into logs. */
  private readonly id = toSignal(
    this.route.paramMap.pipe(map((params) => params.get('id') ?? '')),
    { initialValue: '' },
  );

  /** The `tab` query parameter as written in the URL — possibly absent, possibly nonsense. */
  private readonly tabParam = toSignal(
    this.route.queryParamMap.pipe(map((params) => params.get('tab'))),
    { initialValue: null },
  );

  /**
   * `payExtra` as the URL carries it: the plan page's *Pay extra* link (#68, `1`), or a row's *I've
   * paid it* (#186, the planned extra's id); null when absent.
   */
  private readonly payExtraAsked = toSignal(
    this.route.queryParamMap.pipe(map((params) => params.get('payExtra'))),
    { initialValue: null },
  );

  /**
   * `follow` as the URL carries it: a card's row on Accounts asking this debt to follow that card
   * (`?follow=<accountId>`), or `done` after a follow landed here. Null when absent.
   */
  private readonly followAsked = toSignal(
    this.route.queryParamMap.pipe(map((params) => params.get('follow'))),
    { initialValue: null },
  );

  /**
   * The planned extra a row's *I've paid it* names (`?payExtra=<id>`, #186), so the payment counts
   * toward that row and not the month's first. `?payExtra=1` names none.
   */
  protected readonly pickedExtraId = signal<string | null>(null);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  protected readonly detail = signal<DebtDetail | null>(null);
  private readonly securedAsset = signal<Asset | null>(null);

  /** "Home equity $142,000.00 · value $410,000.00, owed $268,000.00, updated Nov 2026". */
  protected readonly equity = computed(() => {
    const asset = this.securedAsset();
    return asset === null
      ? null
      : debtEquitySaid(asset, {
          money: (amount, currency) => this.i18n.formatMoney(amount, currency),
          month: (period) => this.i18n.formatMonth(period),
          date: (iso) => this.i18n.formatDate(iso),
          duration: (seconds) => this.i18n.duration(seconds),
        });
  });
  private readonly payments = signal<readonly DebtPayment[]>([]);
  private readonly paymentTotal = signal(0);
  private readonly siblings = signal<readonly Debt[]>([]);
  /** Every debt, the archived ones included: what Follow the linked card checks a card against. */
  private readonly everyDebt = signal<readonly Debt[]>([]);
  protected readonly accounts = signal<readonly Account[]>([]);
  protected readonly bills = signal<readonly Bill[]>([]);

  protected readonly editing = signal(false);
  protected readonly logging = signal(false);
  /** The log-payment sheet is *Pay extra on {name}* (#68). */
  protected readonly payingExtra = signal(false);

  /**
   * This debt's own planned extras, past ones too, or `null` from a server that predates them or a
   * refused read — in which case the card is not drawn (ADR-0057).
   */
  private readonly extrasOwn = signal<readonly PlannedExtra[] | null>(null);
  /** This month's and later ones that a payment to this debt could count toward. */
  protected readonly extrasOpen = signal<readonly PlannedExtra[]>([]);
  /** The add or change sheet: `row` is `null` when adding. */
  protected readonly extraDialog = signal<{ readonly row: PlannedExtra | null } | null>(null);
  protected readonly removingExtra = signal<PlannedExtra | null>(null);
  /** A refused delete, said beside the list. */
  protected readonly extrasError = signal<ApiError | null>(null);
  protected readonly currentMonth = computed(() => this.today().slice(0, 7));

  /** This month and later first, soonest first; then the months that have passed, latest first. */
  protected readonly plannedExtraRows = computed<readonly PlannedExtra[] | null>(() => {
    const rows = this.extrasOwn();
    if (rows === null) {
      return null;
    }
    const now = this.currentMonth();
    const ahead = rows.filter((row) => !isPastMonth(row.month, now));
    const past = rows.filter((row) => isPastMonth(row.month, now)).reverse();
    return [...ahead, ...past];
  });
  protected readonly confirming = signal(false);
  /** The *Add an old statement* sheet, and the old statement waiting to be confirmed removed. */
  protected readonly addingStatement = signal(false);
  protected readonly removingStatement = signal<KeptBalance | null>(null);
  /** The kept balances, or `null` from a server that predates them or a refused read. */
  private readonly kept = signal<KeptBalancePage | null>(null);
  /** A refused remove, shown beside the list: the confirm sheet has no room for a sentence. */
  protected readonly keptError = signal<ApiError | null>(null);
  /**
   * The rows this debt's terms have had, oldest first, or `null` from a server that predates them
   * or a refused read — in which case the *Changes over time* card is not drawn (ADR-0056).
   */
  private readonly termsRows = signal<readonly DebtTermsRow[] | null>(null);
  /** The row waiting on *Remove this change?*, and a refusal said beside the list. */
  protected readonly removingTerms = signal<string | null>(null);
  protected readonly termsError = signal<ApiError | null>(null);
  protected readonly preview = signal<PaymentPreview | null>(null);
  protected readonly previewUnavailable = signal(false);

  /**
   * Which preview request is the current one.
   *
   * Typing produces a stream of questions and the answers can arrive in any order. Without this,
   * a slow answer about `44` lands after a quick one about `445` and the sheet shows the split for
   * an amount the field no longer holds — a figure that is true of nothing on screen.
   */
  private previewRequest = 0;

  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly notice = signal<Said | null>(null);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly debt = computed(() => this.detail()?.debt ?? null);

  /** Kept balances, newest first, as the server sent them. Empty before they arrive. */
  protected readonly keptBalances = computed<readonly KeptBalance[]>(
    () => this.kept()?.content ?? [],
  );

  /** Newest first, each row saying only what changed; `null` when the server keeps no history. */
  protected readonly termsHistory = computed(() => {
    const rows = this.termsRows();
    return rows === null ? null : debtTermsHistory(rows, this.i18n);
  });

  /** *"January 2027"*: the month of the next change already scheduled; `null` for none. */
  protected readonly nextChange = computed(() => {
    const month = this.debt()?.nextTermsChange;
    return month ? this.i18n.formatMonth(month) : null;
  });

  /** A paid-off debt's terms are left as they are: the server refuses with `debt-paid-off`. */
  protected readonly paidOff = computed(() => this.debt()?.paidOffAt != null);

  /**
   * A paid-off debt takes no more money: there is nothing to pay extra on. A card the plan reads
   * from its account is paid with Pay a card, which Pay extra opens for it (#172).
   */
  protected readonly canPayExtra = computed(() => this.canWrite() && !this.paidOff());

  /** The card Pay a card is open for, from Pay extra on a card's debt (#172); else `null`. */
  protected readonly payingCard = signal<string | null>(null);
  /** What the last card payment did, as Pay a card says it. */
  protected readonly cardNotice = signal<readonly string[]>([]);

  protected readonly canRemoveTerms = computed(() => this.canWrite() && !this.paidOff());

  /** The section exists once the server has answered; a release behind has none to show. */
  protected readonly hasKept = computed(() => this.kept() !== null);

  protected readonly moreKept = computed(() => {
    const page = this.kept();
    return page !== null && page.totalElements > page.content.length;
  });

  /** An old statement is added to a debt with an anchor of its own: a card's ledger has none. */
  protected readonly canAddStatement = computed(() => this.canWrite() && !this.fromCard());

  /** What the remove sheet says it will take out. */
  protected readonly removeBody = computed<Said | null>(() => {
    const target = this.removingStatement();
    const debt = this.debt();
    return target === null || debt === null
      ? null
      : said('debt.balances.removeBody', {
          amount: this.i18n.formatMoney(target.balance, debt.currency),
          date: this.i18n.formatDate(target.date),
        });
  });

  /** The kind's own words: an old statement, or any other kept balance. */
  protected kindKey(balance: KeptBalance): MessageKey {
    return balance.source === 'PAST_STATEMENT'
      ? 'debt.balances.PAST_STATEMENT'
      : 'debt.balances.other';
  }

  /** The schedule, or null from a server that predates it or a refused read. */
  protected readonly schedule = signal<Schedule | null>(null);

  /** The bill-split question's three answers, as typed. */
  protected readonly splitEscrow = signal('');
  protected readonly splitInsurance = signal('');
  protected readonly splitFees = signal('');

  /** *"£6,180.00 owed · Gone by May 2052"* — the header's summary, in the debt's own terms. */
  protected readonly summary = computed<Said | null>(() => {
    const debt = this.debt();
    if (!debt) {
      return null;
    }
    const amount = this.i18n.formatMoney(debt.balance, debt.currency);
    if (debt.payoffMonth) {
      return said('debt.detail.summary', {
        amount,
        month: this.i18n.formatMonth(debt.payoffMonth),
      });
    }
    return debt.projectionReason === 'never-clears'
      ? said('debt.detail.summaryNever', { amount, reason: this.i18n.t('debt.term.neverClears') })
      : said('debt.detail.summaryOwed', { amount });
  });

  /** The Schedule tab exists only when there is something to put in it. */
  private readonly hasSchedule = computed(
    () => this.saved().length > 0 || this.scheduleNote() !== null,
  );

  protected readonly tabs = computed<readonly { id: DebtTab; label: MessageKey }[]>(() =>
    DEBT_TABS.filter((tab) => tab !== 'schedule' || this.hasSchedule()).map((id) => ({
      id,
      label: `debt.detail.tabs.${id}` as MessageKey,
    })),
  );

  /** URL first, then the tab last chosen this session, else Overview; hidden or unknown too. */
  protected readonly tab = computed<DebtTab>(() => {
    const param = this.tabParam();
    const wanted = isDebtTab(param) ? param : this.remembered.last();
    return wanted !== null && this.tabs().some((one) => one.id === wanted) ? wanted : 'overview';
  });

  protected async selectTab(tab: DebtTab): Promise<void> {
    this.remembered.last.set(tab);
    await this.router.navigate([], {
      queryParams: { tab },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
    // The shell moves focus to <main> after every navigation (so a screen reader lands on the new
    // page). A tab change is not a new page: put focus back where the person is working.
    document.getElementById(`debt-tab-${tab}`)?.focus({ preventScroll: true });
  }

  /** WAI-ARIA tabs: arrows wrap, Home/End jump, and moving focus activates. */
  protected onTabKey(event: KeyboardEvent): void {
    const ids = this.tabs().map((one) => one.id);
    const at = ids.indexOf(this.tab());
    let to: number;
    switch (event.key) {
      case 'ArrowRight':
        to = (at + 1) % ids.length;
        break;
      case 'ArrowLeft':
        to = (at - 1 + ids.length) % ids.length;
        break;
      case 'Home':
        to = 0;
        break;
      case 'End':
        to = ids.length - 1;
        break;
      default:
        return;
    }
    event.preventDefault();
    void this.selectTab(ids[to]);
  }

  /** *"Gone by May 2052 on its own payment · April 2035 in your plan (roll-over from Dec 2030)"*. */
  protected readonly bothDates = computed<Said | null>(() => {
    const debt = this.debt();
    if (!debt?.planPayoffMonth || !debt.payoffMonth || debt.planPayoffMonth === debt.payoffMonth) {
      return null;
    }
    const params = {
      own: this.i18n.formatMonth(debt.payoffMonth),
      plan: this.i18n.formatMonth(debt.planPayoffMonth),
    };
    return debt.rollOver
      ? {
          key: 'debt.bothDatesRollOver',
          params: { ...params, from: this.i18n.formatMonth(debt.rollOver.fromMonth) },
        }
      : { key: 'debt.bothDates', params };
  });

  /** What one payment of the linked bill is made of, worded (ADR-0047). The server's figures. */
  protected readonly split = computed<readonly Said[]>(() => {
    const debt = this.debt();
    const bill = debt?.billPayment;
    if (!debt || !bill || bill.needsConfirming) {
      return [];
    }
    const money = (amount: string) => this.i18n.formatMoney(amount, debt.currency);
    const lines: Said[] = [];
    if (bill.partsExceedBill) {
      lines.push({ key: 'debt.split.exceeds', params: { bill: money(bill.billAmount) } });
    } else {
      lines.push({
        key: 'debt.split.line',
        params: {
          bill: money(bill.billAmount),
          toward: money(bill.towardTheLoan),
          extra: money(bill.extraPerPayment),
        },
      });
    }
    if (!bill.partsExceedBill && bill.schedule === 'MONTHLY') {
      lines.push({
        key: 'debt.split.extraLine',
        params: { fromBill: money(bill.extraPerPayment), own: money(debt.extraPerMonth ?? '0') },
      });
    }
    const parts = [
      ['debt.split.escrow', bill.escrow],
      ['debt.split.insurance', bill.insurance],
      ['debt.split.fees', bill.fees],
    ] as const;
    const named = parts
      .filter(([, amount]) => !/^0(\.0+)?$/.test(amount))
      .map(([key, amount]) => this.i18n.t(key, { amount: money(amount) }));
    if (named.length > 0) {
      lines.push({ key: 'debt.split.parts', params: { parts: named.join(', ') } });
    }
    lines.push({ key: `debt.split.cadence.${bill.schedule}` as MessageKey });
    return lines;
  });

  /** *"Your $2,100.00 bill is $753.32 more than the $1,346.68 minimum. What is the rest?"* */
  protected readonly splitQuestion = computed<Said | null>(() => {
    const debt = this.debt();
    const bill = debt?.billPayment;
    if (!debt || !bill?.needsConfirming) {
      return null;
    }
    const money = (amount: string) => this.i18n.formatMoney(amount, debt.currency);
    return {
      key: 'debt.split.ask',
      params: {
        bill: money(bill.billAmount),
        unexplained: money(bill.unexplained),
        minimum: money(bill.minimumPerPayment),
      },
    };
  });

  /** The minimum against the formula for the original terms; never replaces it. */
  protected readonly origination = computed<Said | null>(() => {
    const debt = this.debt();
    const check = debt?.originationCheck;
    if (!debt || !check) {
      return null;
    }
    const money = (amount: string) => this.i18n.formatMoney(amount, debt.currency);
    const params = {
      original: money(check.originalBalance),
      term: check.termMonths,
      rate: trimAmount(check.apr),
      formula: money(check.formulaPayment),
      minimum: money(check.minimumPayment),
    };
    return check.agrees
      ? { key: 'debt.origination.agrees', params }
      : { key: 'debt.origination.differs', params };
  });

  /** Interest saved against the debt at its own minimum, with the subtraction shown. */
  protected readonly saved = computed<readonly Said[]>(() => {
    const debt = this.debt();
    const saved = this.detail()?.interestSaved;
    if (!debt || !saved) {
      return [];
    }
    if (saved.reason !== null || saved.saved === null) {
      return [{ key: savedReasonKey(saved.reason) }];
    }
    const money = (amount: string | null) => this.i18n.formatMoney(amount ?? '0', debt.currency);
    const months = saved.monthsSooner ?? 0;
    const lines: Said[] = [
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
      {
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
      },
      { key: 'debt.saved.estimate' },
    ];
    return lines;
  });

  /** Cumulative interest, each at its own minimum against the plan. */
  protected readonly savedChart = computed<readonly ChartSeries[]>(() => {
    const debt = this.debt();
    const lines = this.detail()?.beforeAfter;
    if (!debt || !lines) {
      return [];
    }
    return [
      this.lineFrom(
        'saved-plan',
        'debt.saved.linePlan',
        heldFlat(lines.planInterest, lines.baselineInterest),
        'selected',
        debt,
      ),
      this.lineFrom(
        'saved-base',
        'debt.saved.lineBaseline',
        lines.baselineInterest,
        'baseline',
        debt,
      ),
    ];
  });

  protected readonly scheduleNote = computed<Said | null>(() => {
    const schedule = this.schedule();
    const debt = this.debt();
    if (!schedule || !debt) {
      return null;
    }
    if (schedule.years.length === 0) {
      return {
        key: 'debt.schedule.none',
        params: { reason: this.i18n.t(projectionReasonKey(schedule.reason ?? '')) },
      };
    }
    return { key: schedule.source === 'PLAN' ? 'debt.schedule.notePlan' : 'debt.schedule.noteOwn' };
  });

  protected readonly scheduleTotal = computed<Said | null>(() => {
    const schedule = this.schedule();
    const debt = this.debt();
    if (!schedule?.totalInterest || !schedule.payoffMonth || !debt) {
      return null;
    }
    return {
      key: 'debt.schedule.total',
      params: {
        interest: this.i18n.formatMoney(schedule.totalInterest, debt.currency),
        month: this.i18n.formatMonth(schedule.payoffMonth),
      },
    };
  });

  protected readonly scheduleYears = computed<readonly ScheduleYearView[]>(() => {
    const schedule = this.schedule();
    const debt = this.debt();
    if (!schedule || !debt) {
      return [];
    }
    const money = (amount: string) => this.i18n.formatMoney(amount, debt.currency);
    return schedule.years.map((year) => ({
      year: year.year,
      summary: {
        key: 'debt.schedule.year',
        params: {
          year: year.year,
          paid: money(year.paid),
          interest: money(year.interest),
          closing: money(year.closingBalance),
        },
      },
      months: year.months.map((row) => ({
        month: this.i18n.formatMonth(row.month),
        paid: money(row.paid),
        interest: money(row.interest),
        principal: money(row.principal),
        owed: money(row.closingBalance),
        plannedExtra:
          row.plannedExtra && !sameAmount(row.plannedExtra, '0') ? money(row.plannedExtra) : null,
      })),
    }));
  });

  /** The schedule has a column for planned extras only when one of its months carries one. */
  protected readonly schedulePlannedExtras = computed(
    () =>
      this.schedule()?.years.some((year) =>
        year.months.some((row) => !!row.plannedExtra && !sameAmount(row.plannedExtra, '0')),
      ) ?? false,
  );

  private lineFrom(
    id: string,
    nameKey: MessageKey,
    points: readonly SeriesPoint[],
    role: ChartSeries['role'],
    debt: Debt,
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
      id,
      name,
      role,
      points: plotted,
      said:
        first && last
          ? this.i18n.t('debt.chart.said', {
              name,
              from: this.i18n.formatMoney(first.amount, debt.currency),
              fromMonth: first.label,
              to: this.i18n.formatMoney(last.amount, debt.currency),
              toMonth: last.label,
            })
          : name,
    };
  }

  /** Answers the split question: the parts given, and whatever is left counted as extra. */
  protected async saveSplit(): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    const patch: UpdateDebtRequest = { version: debt.version, billSplitConfirmed: true };
    const parts = [
      ['escrowPerPayment', this.splitEscrow().trim()],
      ['insurancePerPayment', this.splitInsurance().trim()],
      ['feesPerPayment', this.splitFees().trim()],
    ] as const;
    for (const [field, value] of parts) {
      if (value !== '') {
        patch[field] = value;
      }
    }
    await this.run(() => firstValueFrom(this.debtsService.update(debt.id, patch)), {
      key: 'debt.updated',
    });
  }

  /** The card this debt reads its balance from, which is where it is paid; else `null`. */
  protected readonly fromCard = computed(() => {
    const debt = this.debt();
    return debt?.balanceFromAccount ? debt.accountId : null;
  });

  /** Where a card payment that logged a payment here is undone: the card this debt is held at. */
  protected readonly cardPageLink = computed(() => {
    const accountId = this.debt()?.accountId;
    return accountId ? ['/accounts', accountId, 'card'] : null;
  });

  /** Today as `YYYY-MM-DD`, in the viewer's own calendar — a date is a calendar question. */
  protected readonly today = computed(() => {
    const now = new Date();
    return `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
  });

  protected readonly naming = computed<Said | null>(() => {
    const debt = this.debt();
    if (!debt) {
      return null;
    }
    return debt.servicer
      ? {
          key: 'debt.naming',
          params: { type: this.i18n.t(debtTypeKey(debt.type)), servicer: debt.servicer },
        }
      : { key: debtTypeKey(debt.type) };
  });

  /**
   * The household's debts in rung order — the switcher on desktop, the stepper on a phone.
   *
   * Narrowed to a non-null rung here rather than in the template: a debt outside the ladder has
   * no position to step through, and the switcher is about position.
   */
  protected readonly ladder = computed<readonly { id: string; name: string; rung: number }[]>(() =>
    this.siblings()
      .filter((debt): debt is Debt & { rung: number } => debt.rung !== null)
      .sort((left, right) => left.rung - right.rung)
      .map((debt) => ({ id: debt.id, name: debt.name, rung: debt.rung })),
  );

  private readonly position = computed(() =>
    this.ladder().findIndex((debt) => debt.id === this.id()),
  );

  protected readonly previous = computed(() => {
    const at = this.position();
    return at > 0 ? this.ladder()[at - 1] : null;
  });

  protected readonly next = computed(() => {
    const at = this.position();
    return at !== -1 && at < this.ladder().length - 1 ? this.ladder()[at + 1] : null;
  });

  // -------------------------------------------------------------------------- 1. loan terms

  /**
   * The solver panel.
   *
   * Seven cells (the payoff month lives in the header and Overview, not here), and the count above
   * them is derived from these rather than written down, so a hard-coded count would eventually
   * describe a different panel. An entered horizon is still counted, through `monthsLeft`.
   */
  protected readonly terms = computed<readonly TermCell[]>(() => {
    const debt = this.debt();
    if (!debt) {
      return [];
    }
    const money = (amount: string | null): string => this.i18n.formatMoney(amount, debt.currency);
    const cells: TermCell[] = [
      {
        id: 'originalBalance',
        label: 'debt.term.originalBalance',
        value: money(debt.originalBalance),
        // Entered, and simply absent when nobody gave one — never a zero, and never solved.
        source: debt.originalBalance === null ? null : 'ENTERED',
        missing: debt.originalBalance === null ? 'debt.term.noOriginal' : null,
      },
      {
        id: 'balance',
        label: 'debt.term.balance',
        value: money(debt.balance),
        // Never solved, ever. An app that derived what you owe from a rate and a payment schedule
        // would have replaced a fact with an inference and put it in the headline position.
        source: 'ENTERED',
        missing: null,
      },
      {
        id: 'apr',
        label: 'debt.term.apr',
        value: debt.apr === null ? '' : `${this.i18n.formatRate(debt.apr)}%`,
        // A rate that was neither entered nor derivable carries no tag: `Solved` means "this was
        // worked out", and there is nothing here to have been worked out.
        source: debt.apr === null ? null : debt.aprSource,
        missing: debt.apr === null ? 'debt.rate.unavailable' : null,
      },
      {
        id: 'minimumPayment',
        label: 'debt.term.minimum',
        value: money(debt.minimumPayment),
        // Always entered. It never takes part in this debt's own projection — it is the floor the
        // plan allocates, and the second input to the at-minimum comparison line.
        source: 'ENTERED',
        missing: null,
      },
      {
        id: 'payment',
        label: 'debt.term.payment',
        value: money(debt.payment),
        source: debt.payment === null ? null : debt.paymentSource,
        missing: debt.payment === null ? 'debt.term.noPayment' : null,
      },
      {
        id: 'monthsLeft',
        label: 'debt.term.monthsLeft',
        value: debt.monthsLeft === null ? '' : String(debt.monthsLeft),
        source: debt.monthsLeft === null ? null : debt.horizonSource,
        missing: debt.monthsLeft === null ? this.noHorizonKey(debt) : null,
      },
      {
        id: 'totalInterestLeft',
        label: 'debt.term.totalInterest',
        value: money(debt.totalInterestLeft),
        // Always derived: it is a sum over the projection and no column holds it.
        source: debt.totalInterestLeft === null ? null : 'SOLVED',
        // Its own words: "Never, at this payment" answers *when*, and this cell asks *how much*.
        missing: debt.totalInterestLeft === null ? this.noTotalKey(debt) : null,
      },
    ];
    return cells;
  });

  /** *"4 entered · 3 solved"*, counted from the panel rather than asserted. */
  protected readonly termCount = computed<Said>(() => {
    const cells = this.terms();
    return {
      key: 'debt.terms.count',
      params: {
        entered: cells.filter((cell) => cell.source === 'ENTERED').length,
        solved: cells.filter((cell) => cell.source === 'SOLVED').length,
      },
    };
  });

  /**
   * A loan the bank keeps, under Balance now: the day of the bank's figure and, apart, when
   * Nightjar Budget last reached the bank, a line each (#174, bank-connections.md rule 33b). Empty
   * for any other debt, and from a server a release behind, which then says "Updated from your
   * bank".
   */
  protected readonly bankCheckLines = computed<readonly Said[]>(() => {
    const debt = this.debt();
    if (debt?.balanceSource !== 'LINKED_STATEMENT' || !debt.bankCheck) {
      return [];
    }
    return bankLines(
      debt.balanceAsOf,
      debt.bankCheck,
      {
        date: (iso) => this.i18n.formatDate(iso),
        time: (iso) => this.i18n.formatTime(iso),
      },
      new Date(),
    );
  });

  /** Where the balance came from, named. **No two sources read the same.** */
  /** An estimated or stale balance is a safety disclosure: a short phrase, and ⓘ for the rest. */
  protected readonly balanceHasHelp = computed(() => {
    const debt = this.debt();
    return !!debt && (debt.balanceStale || debt.balanceSource === 'ESTIMATED');
  });

  protected readonly balanceLine = computed<Said | null>(() => {
    const debt = this.debt();
    if (!debt) {
      return null;
    }
    const anchor = this.i18n.formatMoney(debt.anchorBalance, debt.currency);
    const date = this.i18n.formatDate(debt.anchorDate);
    if (debt.balanceStale) {
      return said('debt.balance.staleLine', { amount: anchor, date });
    }
    if (debt.balanceSource === 'ESTIMATED') {
      return said('debt.balance.estimatedLine', {
        months: debt.estimatedMonths,
        amount: anchor,
        date,
      });
    }
    if (debt.balanceSource === 'LINKED_STATEMENT') {
      // Kept by a loan at the bank (#165): one line, nothing the household confirmed.
      return said('debt.balanceSource.LINKED_STATEMENT', {
        date: this.i18n.formatDate(debt.balanceAsOf),
      });
    }
    return said('debt.balance.confirmedLine', {
      source: this.i18n.t(balanceSourceKey(debt.balanceSource), {
        date: this.i18n.formatDate(debt.balanceAsOf),
      }),
      amount: anchor,
      date,
    });
  });

  /** The short word beside the headline figure. **No two sources read the same.** */
  protected readonly balanceSourceLabel = computed<MessageKey>(() => {
    const debt = this.debt();
    if (!debt) {
      return 'debt.balance.owedNow';
    }
    if (debt.balanceStale) {
      return 'debt.balance.staleLabel';
    }
    return debt.balanceSource === 'ESTIMATED'
      ? 'debt.balance.estimatedLabel'
      : 'debt.balance.owedNow';
  });

  protected readonly estimated = computed(() => {
    const debt = this.debt();
    return debt !== null && (debt.balanceSource === 'ESTIMATED' || debt.balanceStale);
  });

  // ------------------------------------------------------------------------- 2. balance now

  /** *"$4,470 paid off · 42% of $10,650"* — **absent** without an original balance. */
  protected readonly progress = computed<Said | null>(() => {
    const debt = this.debt();
    if (
      !debt ||
      debt.progressPercent === null ||
      debt.paidOffSoFar === null ||
      debt.originalBalance === null
    ) {
      return null;
    }
    return {
      key: 'debt.progress',
      params: {
        paid: this.i18n.formatMoney(debt.paidOffSoFar, debt.currency),
        percent: this.i18n.formatRate(debt.progressPercent),
        original: this.i18n.formatMoney(debt.originalBalance, debt.currency),
      },
    };
  });

  // --------------------------------------------------------------------- 3. balance over time

  /**
   * Two lines: what this debt is actually paying, and **the comparison** at its minimum.
   *
   * The at-minimum line is named as a comparison rather than left to be inferred — it is a
   * projection of a payment the household is not making, and the same figure deliberately kept
   * out of the plan page's "Clears" column. It is also **kinder than reality**: a real card
   * minimum falls as the balance falls, which stretches the payoff well beyond a flat figure.
   */
  protected readonly chart = computed<readonly ChartSeries[]>(() => {
    const detail = this.detail();
    const debt = this.debt();
    if (!detail || !debt) {
      return [];
    }
    const pace = this.lineOf(detail.pace, debt, 'debt.chart.pace', 'pace', 'selected');
    // The planned-extras line is its own answer, so it is drawn whether or not the minimum line is.
    const planned = detail.inYourPlan ?? [];
    const inYourPlan =
      planned.length > 0
        ? [
            {
              ...this.lineOf(planned, debt, 'debt.chart.inYourPlan', 'in-your-plan', 'compared'),
              tone: 'accent-2' as const,
            },
          ]
        : [];
    if (detail.atMinimumIsTheSameLine) {
      // Paying the minimum IS the plan here, so there is one line and one story.
      return [pace, ...inYourPlan];
    }
    return [
      pace,
      this.lineOf(detail.atMinimum, debt, 'debt.chart.atMinimum', 'at-minimum', 'compared'),
      ...inYourPlan,
    ];
  });

  /** Whether the planned-extras line is on screen — the note about it is pointless otherwise. */
  protected readonly inYourPlanDrawn = computed(() =>
    this.chart().some((line) => line.id === 'in-your-plan' && line.points.length >= 2),
  );

  protected readonly inYourPlanNote = computed(() => {
    const debt = this.debt();
    if (!debt) {
      return '';
    }
    return this.i18n.t('debt.chart.inYourPlanNote', {
      amount: this.i18n.formatMoney(debt.payment ?? debt.minimumPayment, debt.currency),
    });
  });

  /**
   * Why there is no line, when there is none.
   *
   * A debt whose payment does not cover its interest has no projection and therefore no series —
   * a fact about the terms, not a fault in them. The card says so where the picture would be.
   */
  protected readonly chartUnavailable = computed(() => {
    const debt = this.debt();
    if (!debt || this.chart().some((line) => line.points.length >= 2)) {
      return '';
    }
    return this.i18n.t('debt.chart.noLine', {
      reason: this.i18n.t(projectionReasonKey(debt.projectionReason ?? '')),
    });
  });

  /** Whether the comparison line is on screen — the note about it is pointless otherwise. */
  protected readonly comparisonDrawn = computed(
    () =>
      this.chart().filter((line) => line.id !== 'in-your-plan' && line.points.length >= 2).length >
      1,
  );

  protected readonly chartMarker = computed<ChartMarker | null>(() => {
    const debt = this.debt();
    if (!debt?.payoffMonth) {
      return null;
    }
    return {
      month: debt.payoffMonth,
      label: this.i18n.t('debt.chart.clearsMarker', {
        month: this.i18n.formatMonth(debt.payoffMonth),
      }),
    };
  });

  protected readonly chartAssumption = computed(() => {
    const detail = this.detail();
    const debt = this.debt();
    if (!detail || !debt) {
      return '';
    }
    const assumes = this.i18n.t('debt.chart.detailAssumes', {
      amount: this.i18n.formatMoney(debt.payment ?? debt.minimumPayment, debt.currency),
    });
    return detail.seriesMonthStride > 1
      ? `${assumes} ${this.i18n.t('debt.chart.stride', { months: detail.seriesMonthStride })}`
      : assumes;
  });

  /**
   * *"Paying $260 extra is buying you 38 months"* — the sentence that makes the chart mean
   * something.
   *
   * **Months only.** The designs also name a money saving, which is the difference between two
   * interest totals; the API carries the total for the plan's payment and not for the minimum,
   * and subtracting two figures in the browser is arithmetic on money whichever two they are.
   */
  protected readonly chartSaid = computed<Said | null>(() => {
    const detail = this.detail();
    const debt = this.debt();
    if (!detail || !debt || detail.atMinimumIsTheSameLine) {
      return null;
    }
    const extra = debt.planExtra;
    // The debt's own `payoffMonth` is authoritative for the line it is paying; the comparison has
    // no such field, so it is read off the series the same way — and the two agree, which is what
    // makes the reading sound rather than assumed.
    const paceEnd = debt.payoffMonth ?? clearedMonth(detail.pace);
    const minimumEnd = clearedMonth(detail.atMinimum);
    const sooner = monthsBetween(paceEnd, minimumEnd);
    if (extra === null || sooner === null || sooner <= 0) {
      return null;
    }
    const positive = compareAmounts(extra, '0');
    if (positive === null || positive <= 0) {
      return null;
    }
    return {
      key: 'debt.chart.buying',
      params: {
        extra: this.i18n.formatMoney(extra, debt.currency),
        months: sooner,
        soon: this.i18n.formatMonth(paceEnd ?? ''),
        late: this.i18n.formatMonth(minimumEnd ?? ''),
      },
    };
  });

  // ------------------------------------------------------------------- 4. payment history

  protected readonly rows = computed<readonly PaymentRow[]>(() => {
    const names = new Map(this.accounts().map((account) => [account.id, account.name]));
    return this.payments().map((payment) => ({
      id: payment.id,
      payment,
      provenance: provenanceKey(payment.provenance),
      paidFrom:
        payment.paidFromAccountId === null ? null : (names.get(payment.paidFromAccountId) ?? null),
      takenFrom:
        payment.recordedTransaction === true && payment.paidFromAccountId !== null
          ? (names.get(payment.paidFromAccountId) ?? null)
          : null,
      cardPayment: payment.fromCardPayment
        ? { account: payment.fromCardPayment.fromAccountName ?? '' }
        : null,
      plannedExtra:
        payment.plannedExtraId && payment.plannedExtraPart
          ? said('debt.history.plannedExtra', {
              part: this.i18n.formatMoney(payment.plannedExtraPart, payment.currency),
              month: this.i18n.formatMonth(payment.paidDate.slice(0, 7)),
            })
          : null,
    }));
  });

  /** *"6 you logged · 1 statement correction"*, counted from the rows. */
  protected readonly provenanceCount = computed<Said>(() => ({
    key: 'debt.history.counts',
    params: {
      logged: this.payments().filter((one) => one.provenance === 'USER_LOGGED').length,
      corrections: this.payments().filter((one) => one.provenance === 'STATEMENT_CORRECTION')
        .length,
    },
  }));

  /** True when the history runs past one page: the rest is a page away, not missing. */
  protected readonly morePages = computed(() => this.paymentTotal() > this.payments().length);

  protected readonly paymentCountSaid = computed<Said>(() => ({
    key: 'debt.history.showAll',
    params: { count: this.payments().length },
  }));

  constructor() {
    // The rung switcher and the stepper move between debts on the SAME route, so the component is
    // reused and only the parameter changes. Reading it in the constructor alone left the page
    // showing the debt somebody had just navigated away from — the URL said one thing and the
    // heading another. The read is untracked so this reacts to the id and to nothing else.
    effect(() => {
      const id = this.id();
      if (id !== '') {
        untracked(() => void this.load(id));
      }
    });
  }

  protected async load(id = this.id()): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    this.resetDialogs();
    this.notice.set(null);
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.noHousehold.set(true);
      this.loading.set(false);
      return;
    }
    try {
      await this.read(id);
      this.noHousehold.set(false);
      this.openPayExtraFromLink();
      this.openFollowFromLink();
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
   * *Pay extra* on the plan page arrives here as `?payExtra`: the same form, opened once the debt
   * is read. The parameter is dropped so a reload does not open it again.
   */
  private openPayExtraFromLink(): void {
    const asked = this.payExtraAsked();
    if (asked === null) {
      return;
    }
    if (this.canPayExtra()) {
      this.openPayExtra(asked === '1' ? null : asked);
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { payExtra: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private async read(id: string): Promise<void> {
    const [detail, payments, debts, accounts, bills] = await Promise.all([
      firstValueFrom(this.debtsService.get(id)),
      firstValueFrom(this.debtsService.payments(id)),
      firstValueFrom(this.debtsService.list(true)),
      firstValueFrom(this.accountsService.list()),
      firstValueFrom(this.billsService.list(currentPeriod(), false)),
    ]);
    this.detail.set(detail);
    // The optional reads, side by side rather than one after another: each is its own request and
    // never a reason to fail the page, since a server a release behind has none of them (404).
    // Read in turn, they kept the Payments tab's planned extras waiting behind four round trips,
    // long enough under load for a check of its rows to give up (planned-extras.spec.ts).
    const month = this.currentMonth();
    const [schedule, securedAsset, kept, termsRows, extrasOwn, extrasOpen] = await Promise.all([
      firstValueFrom(this.debtsService.schedule(id)).catch((): Schedule | null => null),
      // The asset this debt secures, for the equity line.
      firstValueFrom(this.assetsService.securing(id))
        .then((page) => page.content[0] ?? null)
        .catch((): Asset | null => null),
      firstValueFrom(this.debtsService.keptBalances(id)).catch((): KeptBalancePage | null => null),
      firstValueFrom(this.debtsService.termsHistory(id)).catch((): DebtTermsRow[] | null => null),
      firstValueFrom(this.plannedExtrasService.list({ debtId: id })).then(
        (page) => page.content,
        (): PlannedExtra[] | null => null,
      ),
      firstValueFrom(this.plannedExtrasService.list({ from: month })).then(
        (page) => page.content,
        (): PlannedExtra[] => [],
      ),
    ]);
    this.schedule.set(schedule);
    this.securedAsset.set(securedAsset);
    this.kept.set(kept);
    this.termsRows.set(termsRows);
    this.extrasOwn.set(extrasOwn);
    this.extrasOpen.set(extrasOpen);
    this.payments.set(payments.content);
    this.paymentTotal.set(payments.totalElements);
    this.siblings.set(debts.debts.filter((debt) => !debt.archived));
    this.everyDebt.set(debts.debts);
    this.accounts.set(accounts.content);
    this.bills.set(bills.content);
  }

  private async reload(): Promise<void> {
    try {
      await this.read(this.id());
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    }
  }

  // ------------------------------------------------- remove from plan, follow the linked card

  /** The Remove from plan confirm is open. */
  protected readonly removing = signal(false);
  /** The Follow the linked card dialog is open. */
  protected readonly following = signal(false);
  /** The card a link from Accounts asked for, preselected in the dialog. */
  private readonly followAccountId = signal<string | null>(null);
  /** A refused archive, unarchive or follow, shown on the page: the confirm has closed. */
  protected readonly archiveError = signal<ApiError | null>(null);

  /** The cards this hand-kept card debt may follow (ADR-0092); empty for any other debt. */
  protected readonly followCards = computed(() => {
    const debt = this.debt();
    return debt ? followCandidates(debt, this.accounts(), this.everyDebt()) : [];
  });

  /** The one that looks like the same card, to suggest. */
  protected readonly followSuggested = computed(() => {
    const debt = this.debt();
    return debt ? suggestedCard(debt, this.followCards()) : null;
  });

  /** The offer under the heading: only when one card looks like this debt. */
  protected readonly followOffer = computed<Said | null>(() => {
    const debt = this.debt();
    const card = this.followSuggested();
    if (!debt || !card || !this.canWrite() || !canFollowACard(debt)) {
      return null;
    }
    return said(card.bank ? 'debt.follow.offerBank' : 'debt.follow.offerHand', {
      card: card.name,
    });
  });

  /** The card-backed debt that took this archived one over, when it is in the household. */
  protected readonly replacedBy = computed(() => {
    const id = this.id();
    return this.everyDebt().find((debt) => debt.replacesDebtId === id)?.id ?? null;
  });

  protected openRemove(): void {
    this.resetDialogs();
    this.archiveError.set(null);
    this.removing.set(true);
  }

  protected openFollow(accountId: string | null = null): void {
    this.resetDialogs();
    this.archiveError.set(null);
    this.followAccountId.set(accountId);
    this.following.set(true);
  }

  /** The dialog's starting card: the one Accounts named, else the look-alike. */
  protected readonly followStart = computed(() => {
    const asked = this.followAccountId();
    if (asked && this.followCards().some((card) => card.id === asked)) {
      return asked;
    }
    return this.followSuggested()?.id ?? null;
  });

  protected async remove(): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    await this.archiveWrite(() => firstValueFrom(this.debtsService.archive(debt.id)), {
      key: 'debt.archive.removed',
    });
  }

  protected async putBack(): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    await this.archiveWrite(() => firstValueFrom(this.debtsService.unarchive(debt.id)), {
      key: 'debt.archive.putBackDone',
    });
  }

  /** Follows the card, then opens the card-backed debt that took this one over. */
  protected async follow(accountId: string): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const followed = await firstValueFrom(
        this.debtsService.followCard(debt.id, { accountId, version: debt.version }),
      );
      this.resetDialogs();
      await this.router.navigate(['/debt-plan', followed.debt.id], {
        queryParams: { follow: 'done' },
      });
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  private async archiveWrite(request: () => Promise<unknown>, done: Said): Promise<void> {
    this.dialogBusy.set(true);
    this.archiveError.set(null);
    try {
      await request();
      this.resetDialogs();
      this.notice.set(done);
      await this.reload();
    } catch (thrown) {
      this.resetDialogs();
      this.archiveError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /**
   * `?follow=<accountId>` from a card's row on Accounts opens the dialog on that card; `?follow=done`
   * says the follow landed. Either way the parameter is dropped, so a reload does neither again.
   */
  private openFollowFromLink(): void {
    const asked = this.followAsked();
    if (asked === null) {
      return;
    }
    if (asked === 'done') {
      this.notice.set({ key: 'debt.follow.done' });
    } else if (this.followCards().length > 0) {
      this.openFollow(asked);
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { follow: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  // ---------------------------------------------------------------------------- the actions

  protected openEdit(): void {
    this.resetDialogs();
    this.editing.set(true);
  }

  protected openLog(): void {
    this.resetDialogs();
    this.logging.set(true);
  }

  /**
   * *Pay extra on {name}*: the same sheet, framed as money on top of the plan. For a card the plan
   * reads from its account it is *Pay a card* for that card, with the month's planned extra counted
   * (#172): the card's money is a transfer into it, never a debt payment.
   */
  /** @param picked the planned extra a plan row's *I've paid it* named; the page's own names none */
  protected openPayExtra(picked: string | null = null): void {
    this.resetDialogs();
    this.pickedExtraId.set(picked);
    const card = this.fromCard();
    if (card !== null) {
      this.payingCard.set(card);
      return;
    }
    this.payingExtra.set(true);
    this.logging.set(true);
  }

  /** Pay a card saved: say what it did, and read the debt again (its balance is the card's). */
  protected async cardPaid(lines: readonly string[]): Promise<void> {
    this.payingCard.set(null);
    this.cardNotice.set(lines);
    await this.reload();
  }

  protected openAddExtra(): void {
    this.resetDialogs();
    this.extrasError.set(null);
    this.extraDialog.set({ row: null });
  }

  protected openEditExtra(row: PlannedExtra): void {
    this.resetDialogs();
    this.extrasError.set(null);
    this.extraDialog.set({ row });
  }

  protected askRemoveExtra(row: PlannedExtra): void {
    this.resetDialogs();
    this.extrasError.set(null);
    this.removingExtra.set(row);
  }

  /** Adds or changes a planned extra. A refusal is said in the sheet, in the server's reasons. */
  protected async submitExtra(form: PlannedExtraFormValue): Promise<void> {
    const debt = this.debt();
    const target = this.extraDialog();
    if (!debt || !target) {
      return;
    }
    const row = target.row;
    if (row === null) {
      await this.run(
        () =>
          firstValueFrom(
            this.plannedExtrasService.create(buildCreatePlannedExtra({ ...form, debtId: debt.id })),
          ),
        { key: 'plannedExtra.added' },
      );
      return;
    }
    const patch = buildUpdatePlannedExtra(row, { ...form, debtId: row.debtId ?? debt.id });
    if (plannedExtraPatchIsEmpty(patch)) {
      this.closeDialogs();
      return;
    }
    await this.run(() => firstValueFrom(this.plannedExtrasService.update(row.id, patch)), {
      key: 'plannedExtra.saved',
    });
  }

  /** Deletes the row the household confirmed. Payments linked to it stay, unlinked. */
  protected async removeExtra(): Promise<void> {
    const target = this.removingExtra();
    if (!target || this.dialogBusy()) {
      return;
    }
    this.dialogBusy.set(true);
    this.extrasError.set(null);
    try {
      await firstValueFrom(this.plannedExtrasService.remove(target.id));
      this.resetDialogs();
      this.notice.set({ key: 'plannedExtra.removed' });
      await this.reload();
    } catch (thrown) {
      this.removingExtra.set(null);
      this.extrasError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected openStatement(): void {
    this.resetDialogs();
    this.addingStatement.set(true);
  }

  protected askRemoveStatement(balance: KeptBalance): void {
    this.resetDialogs();
    this.keptError.set(null);
    this.removingStatement.set(balance);
  }

  protected askRemoveTerms(termsId: string): void {
    this.resetDialogs();
    this.termsError.set(null);
    this.removingTerms.set(termsId);
  }

  /** Removes the change the household confirmed. A refusal is said beside the list. */
  protected async removeTerms(): Promise<void> {
    const debt = this.debt();
    const target = this.removingTerms();
    if (!debt || !target || this.dialogBusy()) {
      return;
    }
    this.dialogBusy.set(true);
    this.termsError.set(null);
    try {
      await firstValueFrom(this.debtsService.removeTerms(debt.id, target));
      this.resetDialogs();
      this.notice.set({ key: 'terms.removed' });
      await this.reload();
    } catch (thrown) {
      this.removingTerms.set(null);
      this.termsError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected async submitStatement(request: PastBalanceRequest): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    await this.run(() => firstValueFrom(this.debtsService.addPastBalance(debt.id, request)), {
      key: 'debt.balances.added',
      params: { date: this.i18n.formatDate(request.date) },
    });
  }

  /**
   * Removes the kept balance the household confirmed: an old statement, or a replaced one such as
   * a mistyped date (#74). A refusal is said beside the list.
   */
  protected async removeStatement(): Promise<void> {
    const debt = this.debt();
    const target = this.removingStatement();
    if (!debt || !target || this.dialogBusy()) {
      return;
    }
    this.dialogBusy.set(true);
    this.keptError.set(null);
    try {
      await firstValueFrom(this.debtsService.removePastBalance(debt.id, target.id));
      this.resetDialogs();
      this.notice.set({
        key:
          target.source === 'PAST_STATEMENT'
            ? 'debt.balances.removed'
            : 'debt.balances.removedOther',
      });
      await this.reload();
    } catch (thrown) {
      this.removingStatement.set(null);
      this.keptError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected openConfirm(): void {
    this.resetDialogs();
    this.confirming.set(true);
  }

  protected closeDialogs(): void {
    this.resetDialogs();
  }

  /** *"Log a payment instead"* — one sheet hands over to the other without closing the page. */
  protected logInstead(): void {
    this.resetDialogs();
    this.logging.set(true);
  }

  protected async submitTerms(form: DebtFormValue): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    const patch = buildDebtPatch(debt, form);
    if (patchIsEmpty(patch)) {
      this.closeDialogs();
      return;
    }
    await this.run(
      () => firstValueFrom(this.debtsService.update(debt.id, patch)),
      // Naming the released field is the interaction: hand one back and the screen says it is
      // solved from now on.
      patch.apr === null ? { key: 'debt.rateReleased' } : { key: 'debt.updated' },
    );
  }

  /**
   * Asks what an amount would record.
   *
   * **A convenience, never a gate.** If it fails or is refused the sheet says the split will come
   * once the payment is recorded and goes on accepting it; nothing here computes a split, not
   * even as a fallback, because having two implementations of the interest formula is the thing
   * this request exists to avoid.
   */
  protected async askPreview(asked: PreviewPaymentRequest): Promise<void> {
    const debt = this.debt();
    const request = ++this.previewRequest;
    if (!debt || asked.amount === '') {
      this.preview.set(null);
      this.previewUnavailable.set(false);
      return;
    }
    try {
      const answer: unknown = await firstValueFrom(
        this.debtsService.previewPayment(debt.id, asked),
      );
      if (request !== this.previewRequest) {
        return;
      }
      // `unknown` plus a guard: this goes on screen beside the word "interest", and a body that
      // is merely shaped like JSON would render as a split with blanks in it.
      if (isPaymentPreview(answer)) {
        this.preview.set(answer);
        this.previewUnavailable.set(false);
      } else {
        this.preview.set(null);
        this.previewUnavailable.set(true);
      }
    } catch {
      if (request !== this.previewRequest) {
        return;
      }
      this.preview.set(null);
      this.previewUnavailable.set(true);
    }
  }

  protected async submitPayment(form: PaymentFormValue): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      // The split comes back from the server, computed under the rate in force on the day. It is
      // reported here rather than predicted in the sheet, because a second implementation of
      // `balance × apr ÷ 1200` in the browser is the one place the two could disagree.
      const logged = await firstValueFrom(
        this.debtsService.logPayment(debt.id, buildLogPayment(form)),
      );
      this.resetDialogs();
      this.notice.set({
        key: 'debt.payment.recorded',
        params: {
          interest: this.i18n.formatMoney(logged.interest, logged.currency),
          principal: this.i18n.formatMoney(logged.principal, logged.currency),
          balance: this.i18n.formatMoney(logged.balanceAfter, logged.currency),
        },
      });
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected async submitBalance(form: BalanceFormValue): Promise<void> {
    const debt = this.debt();
    if (!debt) {
      return;
    }
    await this.run(
      () => firstValueFrom(this.debtsService.confirmBalance(debt.id, buildConfirmBalance(form))),
      { key: 'debt.balanceConfirmed' },
    );
  }

  /**
   * One write, with its failure kept beside the sheet that caused it.
   *
   * A refused write must not empty the screen: the page is reloaded only on success, and on
   * failure the sheet stays open with an explanation in it.
   */
  private async run(request: () => Promise<unknown>, said: Said): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await request();
      this.resetDialogs();
      this.notice.set(said);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  private resetDialogs(): void {
    this.following.set(false);
    this.removing.set(false);
    this.payingCard.set(null);
    this.cardNotice.set([]);
    this.editing.set(false);
    this.logging.set(false);
    this.payingExtra.set(false);
    this.extraDialog.set(null);
    this.removingExtra.set(null);
    this.confirming.set(false);
    this.addingStatement.set(false);
    this.removingStatement.set(null);
    this.removingTerms.set(null);
    this.dialogBusy.set(false);
    this.dialogError.set(null);
    // A preview belongs to the sheet that asked for it. Leaving it behind would show the next
    // sheet a split for an amount nobody has typed yet.
    this.previewRequest += 1;
    this.preview.set(null);
    this.previewUnavailable.set(false);
  }

  // ------------------------------------------------------------------------- what to show

  private lineOf(
    points: readonly SeriesPoint[],
    debt: Debt,
    name: MessageKey,
    id: string,
    role: 'selected' | 'compared',
  ): ChartSeries {
    const label = this.i18n.t(name);
    const mapped = points.map((point) => ({
      month: point.month,
      label: this.i18n.formatMonth(point.month),
      amount: point.balance,
    }));
    const first = mapped[0];
    const last = mapped[mapped.length - 1];
    const said =
      first && last
        ? this.i18n.t('debt.chart.said', {
            name: label,
            from: this.i18n.formatMoney(first.amount, debt.currency),
            fromMonth: first.label,
            to: this.i18n.formatMoney(last.amount, debt.currency),
            toMonth: last.label,
          })
        : this.i18n.t('debt.chart.saidNothing', {
            name: label,
            reason: this.i18n.t(projectionReasonKey(debt.projectionReason ?? '')),
          });
    return { id, name: label, said, points: mapped, role };
  }

  /** Why there is no horizon: `never-clears` is a fact about the terms, not a fault in them. */
  private noHorizonKey(debt: Debt): MessageKey {
    return debt.projectionReason === 'never-clears' ? 'debt.term.neverClears' : 'debt.term.noValue';
  }

  /** The same fact, answering "how much" rather than "when". */
  private noTotalKey(debt: Debt): MessageKey {
    return debt.projectionReason === 'never-clears'
      ? 'debt.term.noInterestTotal'
      : 'debt.term.noValue';
  }
}

/** A sentence and its parameters, typed once so a branch cannot widen the shape. */
function said(key: MessageKey, params?: MessageParams): Said {
  return { key, params };
}

/**
 * The month a line reaches zero in.
 *
 * A point is what is still owed at the **start** of that month, so the first point at zero is the
 * month after it cleared: the month before that is the answer. For a debt's own pace this
 * reproduces `payoffMonth` exactly.
 */
function clearedMonth(points: readonly SeriesPoint[]): string | null {
  const zero = points.find((point) => compareAmounts(point.balance, '0') === 0);
  return zero === undefined ? null : monthBefore(zero.month);
}
