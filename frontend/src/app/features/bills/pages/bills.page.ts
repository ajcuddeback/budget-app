import { PaysCard, debtBoxDebt, debtPaysCard } from '../../../core/debt-box';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  signal,
  effect,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { pageAction } from '../../../core/shell/page-action';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { amountFraction, compareAmounts, sameAmount, trimAmount } from '../../../core/money';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { LastAccountService } from '../../../core/last-account.service';
import { currentPeriod, isPeriod, shiftDate, shiftPeriod } from '../../../core/period';
import { ChipComponent } from '../../../shared/components/chip.component';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { InboxAction, InboxItemComponent } from '../../../shared/components/inbox-item.component';
import { MonthSwitcherComponent } from '../../../shared/components/month-switcher.component';
import { PayLinkComponent } from '../../../shared/components/pay-link.component';
import { HelpToggleComponent } from '../../../shared/components/help-toggle.component';
import { TermsHistoryRow } from '../../../shared/terms-history';
import { AccountsService } from '../../accounts/data/accounts.service';
import { PlanLinkService } from '../../transactions/data/plan-link.service';
import {
  TransactionCandidate,
  RecordedCandidates,
  suggestedRow,
} from '../../transactions/data/plan-link.models';
import { Account } from '../../accounts/data/account.models';
import { Debt } from '../../debt/data/debt.models';
import { DebtsService } from '../../debt/data/debts.service';
import { DebtPlanService } from '../../debt/data/debt-plan.service';
import { PlannedExtrasService } from '../../debt/data/planned-extras.service';
import { PlannedExtraLimitsLoader } from '../../debt/data/planned-extra-limits.loader';
import {
  buildCreatePlannedExtra,
  buildUpdatePlannedExtra,
  planTopRungName,
  plannedExtraPatchIsEmpty,
} from '../../debt/data/planned-extra';
import { PlannedExtra, PlannedExtraFormValue } from '../../debt/data/planned-extra.models';
import {
  DebtChoice,
  PlannedExtraDialogComponent,
} from '../../debt/components/planned-extra-dialog.component';
import { CheckInService } from '../../check-in/data/check-in.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { Category } from '../../categories/data/category.models';
import { BillDialogComponent } from '../components/bill-dialog.component';
import { BillHistoryDialogComponent } from '../components/bill-history-dialog.component';
import { overspendCausedShortfall } from '../data/shortfall';
import { CommittedPartsComponent } from '../components/committed-parts.component';
import { IncomeDialogComponent } from '../components/income-dialog.component';
import {
  PaycheckDialogComponent,
  PaycheckSubmission,
  receiveRequest,
} from '../components/paycheck-dialog.component';
import { MarkPaidDialogComponent, RecordedOffer } from '../components/mark-paid-dialog.component';
import { SetAsideDialogComponent } from '../components/set-aside-dialog.component';
import { TransactionsService } from '../../transactions/data/transactions.service';
import { Transaction } from '../../transactions/data/transaction.models';
import { CardPaymentNoticeComponent } from '../../accounts/components/card-payment-notice.component';
import { PayACardSheetComponent } from '../../accounts/pages/pay-a-card-sheet.component';
import { UseTransactionComponent } from '../components/use-transaction.component';
import { RecordPaymentComponent } from '../components/record-payment.component';
import { RetireIncomeComponent } from '../components/retire-income.component';
import { PaycheckPlanComponent } from '../components/paycheck-plan.component';
import {
  BillFormValue,
  IncomeFormValue,
  OccurrenceFormValue,
  buildBillCreate,
  buildBillPatch,
  buildIncomeCreate,
  buildIncomePatch,
  buildLinkRecord,
  buildMarkPaidRecord,
  buildPaidRecord,
  markPaidAccount,
  patchIsEmpty,
} from '../data/bill-patch';
import {
  AccountBills,
  Bill,
  BillSuggestion,
  BillOccurrence,
  BillTermsRow,
  IncomeSource,
  Paycheck,
  PeriodSummary,
  SaveUp,
  SetAsideRequest,
  isNegative,
  occurrenceStatusKey,
  sourceOfTruthKey,
  statusSourceKey,
  cadenceKey,
  draftFrom,
} from '../data/bills.models';
import { billTermsHistory } from '../data/bill-terms';
import { BillsService } from '../data/bills.service';
import { StatementNameDraft, StatementNamesService } from '../data/statement-names';
import { IncomeService } from '../data/income.service';
import { scheduleSaid } from '../data/schedule-text';
import { Schedule, scheduleKindKey } from '../data/schedule.models';
import {
  BillRow,
  PaycheckRow,
  billCounts,
  daysLate,
  isZeroAmount,
  nearDay,
  noSetDateBills,
  notDueDatedBills,
  paidOn,
  paidRows,
  paycheckCounts,
  paycheckRows,
  skippedRows,
  stillToPay,
  asksAbout,
} from '../data/bills-month';
import { BillMatchesStore } from '../data/bill-matches.store';
import { BillAnswer, BillQuestionListComponent } from '../components/bill-question-list.component';
import { BillAnswerNoticeComponent } from '../components/answer-notice.component';
import { PeriodSummaryService } from '../data/summary.service';
import { BankService } from '../../bank/data/bank.service';
import { AdviceService } from '../../advice/data/advice.service';
import { MoneyAdvice, knownTips } from '../../advice/data/advice.models';
import { OverByComponent } from '../../advice/components/over-by.component';
import { MoneyTipsComponent } from '../../advice/components/money-tips.component';

interface BillTarget {
  bill: Bill | null;
  /** #98: the steady charge this new bill was started from, linked to it once saved. */
  suggestion?: BillSuggestion;
}

interface IncomeTarget {
  source: IncomeSource | null;
}

/** Which paycheck the "received" sheet is about. */
interface PaycheckTarget {
  source: IncomeSource;
  paycheck: Paycheck;
}

/** Which occurrence the payment sheet is about. A `null` occurrence is an irregular bill's new one. */
interface UseTarget {
  bill: Bill;
  occurrence: BillOccurrence;
}

interface PaymentTarget {
  bill: Bill;
  occurrence: BillOccurrence | null;
}

/** A paid row's move back from savings (#212): recorded, or the bank's transfer linked (N8). */
interface MoveOffer {
  amount: string;
  account: string;
  /** The bank's transfer the server would link; `null` records the move. */
  link: string | null;
  label: MessageKey;
}

type PendingAction =
  | { kind: 'retireBill' | 'deleteBill'; bill: Bill }
  | { kind: 'forget'; bill: Bill; occurrence: BillOccurrence }
  | { kind: 'removeTerms'; bill: Bill; termsId: string }
  | { kind: 'deleteIncome'; source: IncomeSource };

/** A bill row as drawn: its one meta fact and its date block, worked out once. */
interface RowView extends BillRow {
  readonly key: string;
  readonly meta: string;
  readonly day: string;
  readonly month: string;
  /** The date the block shows: due, or paid for a paid row. */
  readonly date: string;
}

interface PaycheckView extends PaycheckRow {
  readonly key: string;
  readonly meta: string;
}

/** Paid shows the latest three until Show all (`bills-and-income.md`, *Redesign (A)*). */
const PAID_SHOWN = 3;
/** Looks like a bill shows at most three, with See all opening Needs you. */
const SUGGESTIONS_SHOWN = 3;

/**
 * Bills & Income — the predictable half of a household's money.
 *
 * Laid out as the warm redesign's *Bills & income* tab (`bills-and-income.md`, *Redesign (A)*):
 * three figure tiles, then **Still to pay** and **Paid** beside **Coming in**, then the bills not due
 * this month. What's left and the cards that explain it sit below, under one quiet heading, until
 * Budget's *Still free* card carries them. Each row shows one meta fact and its one action; every
 * correction and every bill-level control is one *More* disclosure away. The rules below hold:
 *
 * - **The page leads with what's left, and that figure goes negative.** It is rendered negative,
 *   never clamped: "you are £180 short this month" is the information somebody needs, and the
 *   three terms beneath it are what makes a plan counted twice visible instead of hidden.
 * - **Bills count whether or not they are paid** (`summary.bills`). Subtracting only the unpaid
 *   ones would make what's left *rise* every time somebody ticked a bill off. The outstanding
 *   figure is reported alongside so the page can say "£340 of £1,200 still to pay" without
 *   leading with it.
 * - **A bill has 0..n occurrences this month**, each its own row with its own one-tap Mark paid,
 *   addressed by its due date (ADR-0032). A bill with none is still listed — a weekly bill falls
 *   four or five times, an irregular one never falls, and a yearly one falls in one month.
 * - **"Forget" is offered only on a recorded occurrence, and is not the same as marking it due.**
 *   Marking due is an assertion; forgetting is the absence of one, and the confirmation says so.
 * - **Nothing here does arithmetic on money.** Every figure comes from the server as a string and
 *   goes to `Intl` as one (ADR-0006); the server computes and the client displays.
 * - **Owed is a balance, so it is not part of the subtraction.** It gets its own block and its own
 *   words; what `left` actually loses is `debtMinimumsNotInBills`, which is shown as the fourth
 *   term beside the other three (`debt-plan.md`, decision 2). The count on that card spans every
 *   currency while its two totals are the base currency only, and the card says so — a count and a
 *   total that look like they describe the same debts and do not is worse than either alone.
 */
@Component({
  selector: 'app-bills-page',
  imports: [
    NgTemplateOutlet,
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    HelpToggleComponent,
    ConfirmDialogComponent,
    BillDialogComponent,
    BillHistoryDialogComponent,
    CommittedPartsComponent,
    PlannedExtraDialogComponent,
    IncomeDialogComponent,
    PaycheckDialogComponent,
    RecordPaymentComponent,
    MarkPaidDialogComponent,
    SetAsideDialogComponent,
    PayACardSheetComponent,
    CardPaymentNoticeComponent,
    UseTransactionComponent,
    RetireIncomeComponent,
    PaycheckPlanComponent,
    PayLinkComponent,
    MonthSwitcherComponent,
    ChipComponent,
    InboxItemComponent,
    BillQuestionListComponent,
    BillAnswerNoticeComponent,
    OverByComponent,
    MoneyTipsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [BillMatchesStore],
  templateUrl: './bills.page.html',
  styleUrl: './bills.page.css',
})
export class BillsPage {
  private readonly bills = inject(BillsService);
  private readonly statementNames = inject(StatementNamesService);
  private readonly bankService = inject(BankService);
  private readonly planLinks = inject(PlanLinkService);
  private readonly transactions = inject(TransactionsService);
  private readonly income = inject(IncomeService);
  private readonly summaries = inject(PeriodSummaryService);
  private readonly adviceService = inject(AdviceService);
  private readonly categoriesService = inject(CategoriesService);
  private readonly accountsService = inject(AccountsService);
  private readonly debtsService = inject(DebtsService);
  private readonly debtPlan = inject(DebtPlanService);
  private readonly plannedExtras = inject(PlannedExtrasService);
  protected readonly limits = new PlannedExtraLimitsLoader(this.plannedExtras);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);
  private readonly checkIns = inject(CheckInService);
  private readonly lastAccount = inject(LastAccountService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);
  /** Each read of the month fails on its own, and says so in its own section. */
  protected readonly billsError = signal<ApiError | null>(null);
  protected readonly incomeError = signal<ApiError | null>(null);
  protected readonly summaryError = signal<ApiError | null>(null);

  /** The month to open on: `?period=2026-08` from a transaction's bill chip, else this one. */
  protected readonly period = signal(
    ((asked) => (asked && isPeriod(asked) ? asked : currentPeriod()))(
      inject(ActivatedRoute).snapshot.queryParamMap.get('period'),
    ),
  );

  /** `?suggest={payeeId}:{accountId}` from Needs you's *Add as a bill*: its form opens, filled in. */
  private askedSuggestion = inject(ActivatedRoute).snapshot.queryParamMap.get('suggest');

  private readonly allBills = signal<readonly Bill[]>([]);
  /** Whether this server offers "Save up for it" (#212). An older server never says so. */
  protected readonly saveUpOffered = signal(false);
  private readonly allIncome = signal<readonly IncomeSource[]>([]);
  protected readonly summary = signal<PeriodSummary | null>(null);
  /**
   * Over by and the tips (money-flow.md, #30 and #31), or `null` when they could not be read: the
   * page never depends on them.
   */
  protected readonly advice = signal<MoneyAdvice | null>(null);
  protected readonly tips = computed(() => knownTips(this.advice()?.tips ?? []));
  protected readonly billTotals = signal<{
    total: string;
    outstanding: string;
    overdue: string;
  } | null>(null);
  protected readonly incomeTotal = signal<string | null>(null);
  protected readonly categories = signal<readonly Category[]>([]);
  protected readonly accounts = signal<readonly Account[]>([]);
  protected readonly debts = signal<readonly Debt[]>([]);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  /**
   * An ended bill with nothing in this month has left the list (#85): it is listed under Ended
   * bills, where its end date can be moved or removed. A month it still falls in keeps it here.
   */
  protected readonly activeBills = computed(() =>
    this.allBills().filter((bill) => bill.active && !BillsPage.endedAndGone(bill)),
  );
  protected readonly endedBills = computed(() =>
    this.allBills().filter((bill) => bill.active && BillsPage.endedAndGone(bill)),
  );
  protected readonly retiredBills = computed(() => this.allBills().filter((bill) => !bill.active));
  protected readonly activeIncome = computed(() =>
    this.allIncome().filter((source) => source.active),
  );
  protected readonly retiredIncome = computed(() =>
    this.allIncome().filter((source) => !source.active),
  );

  protected readonly currency = computed(
    () => this.summary()?.currency ?? this.auth.membership()?.baseCurrency ?? '',
  );
  /** The month, named for the viewer's locale — "August 2026", never "2026-08". */
  protected readonly periodName = computed(() => this.i18n.formatMonth(this.period()));

  protected readonly statusKey = occurrenceStatusKey;
  protected readonly truthKey = sourceOfTruthKey;
  protected readonly sourceKey = statusSourceKey;

  protected readonly billDialog = signal<BillTarget | null>(null);
  /** A bill whose amount history a `VIEWER` is reading (ADR-0056). */
  protected readonly historyDialog = signal<Bill | null>(null);
  /**
   * The open bill's amount history, oldest first, or `null` when there is none to show: not read
   * yet, or a server a release behind answered `404`. The section is simply not drawn then.
   */
  private readonly billTerms = signal<readonly BillTermsRow[] | null>(null);
  /** Newest first, each row saying only what changed against the one before it. */
  protected readonly billTermsRows = computed<readonly TermsHistoryRow[] | null>(() => {
    const rows = this.billTerms();
    return rows === null ? null : billTermsHistory(rows, this.i18n);
  });
  /** *"Changes from Jan 1, 2027"* for a bill with a change already scheduled; else `null`. */
  protected nextChange(bill: Bill): string | null {
    return bill.nextTermsChange
      ? this.i18n.t('terms.bill.changesFrom', { date: this.i18n.formatDate(bill.nextTermsChange) })
      : null;
  }
  protected readonly incomeDialog = signal<IncomeTarget | null>(null);
  protected readonly paymentDialog = signal<PaymentTarget | null>(null);
  protected readonly paycheckDialog = signal<PaycheckTarget | null>(null);
  protected readonly retireDialog = signal<IncomeSource | null>(null);
  /** *Change the planned amount* of one paycheck, opened from its More. */
  protected readonly planDialog = signal<PaycheckTarget | null>(null);
  /**
   * The *Add a planned extra debt payment* sheet (#68, ADR-0057), with the name *Let the plan
   * decide* would go to now. `null` when closed.
   */
  protected readonly extraDialog = signal<{
    readonly planTarget: string | null;
    /** The row being changed, or `null` when adding. */
    readonly row: PlannedExtra | null;
  } | null>(null);
  /** The earliest month a planned extra can be set for: this one. */
  protected readonly thisMonth = currentPeriod();
  /** The planned extra the household is asked to confirm deleting, by id. */
  protected readonly removingExtra = signal<string | null>(null);

  /** The debts a planned extra can be for. */
  protected readonly debtChoices = computed<readonly DebtChoice[]>(() =>
    this.debts().map((debt) => ({ id: debt.id, name: debt.name })),
  );

  /**
   * A planned extra is for this month or a later one, and a member writes it. Absent from a server
   * a release behind, which sends no `plannedExtras` on the breakdown.
   */
  protected readonly canPlanExtra = computed(() => {
    const planned = this.summary()?.breakdown?.debtPayments.plannedExtras;
    return this.canWrite() && planned !== undefined && this.period() >= currentPeriod();
  });

  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);

  /** The row a request is in flight for, so only its own buttons go quiet. */
  protected readonly busyId = signal<string | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly actionErrorSubject = signal<string | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);

  // ------------------------------------------------------------------ looks like a bill (#98)

  /** Steady charges with no bill, worked out by the server. Empty from an older server. */
  protected readonly suggestions = signal<readonly BillSuggestion[]>([]);
  protected readonly cadenceKey = cadenceKey;
  protected readonly suggestionBusy = signal(false);
  protected readonly suggestionError = signal<ApiError | null>(null);
  /** The payee just answered "Not a bill", for its Undo. */
  protected readonly dismissed = signal<BillSuggestion | null>(null);
  /** The suggestion whose "Already have it" picker is open, and the bill chosen in it. */
  protected readonly linking = signal<BillSuggestion | null>(null);
  protected readonly linkBillId = signal('');
  protected readonly pending = signal<PendingAction | null>(null);

  /** Today as `YYYY-MM-DD`, in the viewer's own calendar — a date is a calendar question. */
  /**
   * What "Paid from" may name: open accounts in the household's currency, which is every bill's.
   * An account in another currency would be refused (ADR-0022), so it is not offered.
   */
  protected readonly payableAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived && account.currency === this.currency()),
  );
  protected readonly lastPaidFrom = computed(() =>
    this.lastAccount.pick('bill-payment', this.payableAccounts()),
  );

  /** The debt Mark paid's box records against, when the server says it applies (L6). */
  protected readonly debtBoxDebt = debtBoxDebt;
  /** The card a bill's debt is paid through (#176, G3): Mark paid offers Pay a card for it. */
  protected paysCard(bill: Bill): PaysCard | null {
    // Only where the server says the debt box does not apply (`debtPrompt` false), as for a debt
    // held at a card; a server a release behind says nothing, and Paid from shows as before.
    return debtBoxDebt(bill) === null ? debtPaysCard(bill, this.debts(), this.accounts()) : null;
  }
  /** The card Pay a card is open on, from a bill's Mark paid. */
  protected readonly payingCard = signal<string | null>(null);
  /** What the last Pay a card said, shown at the top until the next action. */
  protected readonly cardNotice = signal<readonly string[]>([]);

  protected readonly today = computed(() => {
    const now = new Date();
    return `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
  });

  protected readonly confirmText = computed(() => {
    const action = this.pending();
    if (!action) {
      return null;
    }
    switch (action.kind) {
      case 'retireBill':
        return {
          heading: this.i18n.t('bills.retireHeading', { name: action.bill.name }),
          message: this.i18n.t('bills.retireMessage'),
          action: this.i18n.t('bills.retire'),
          tone: 'ordinary' as const,
        };
      case 'deleteBill':
        return {
          heading: this.i18n.t('bills.deleteHeading', { name: action.bill.name }),
          // Says what goes and what stays. The transactions are the thing somebody is afraid of.
          message: this.i18n.t('bills.deleteMessage'),
          action: this.i18n.t('common.delete'),
          tone: 'destructive' as const,
        };
      case 'forget': {
        // Forgetting is the absence of an assertion, not an assertion that it is due. A payment
        // that recorded its transaction takes it with it, and the person is told first.
        const forgets =
          action.occurrence.recordedTransaction && action.occurrence.paidFromAccountName
            ? this.i18n.t('bills.forgetRecordedMessage', {
                account: action.occurrence.paidFromAccountName,
              })
            : this.i18n.t('bills.forgetMessage');
        // So does a debt payment logged with it (#113).
        const debt = action.bill.debtName;
        return {
          heading: this.i18n.t('bills.forgetHeading'),
          message: debt ? `${forgets} ${this.i18n.t('bills.forgetDebtNote', { debt })}` : forgets,
          action: this.i18n.t('bills.forget'),
          tone: 'destructive' as const,
        };
      }
      case 'removeTerms':
        return {
          heading: this.i18n.t('terms.bill.removeTitle'),
          message: this.i18n.t('terms.bill.removeBody'),
          action: this.i18n.t('terms.remove'),
          tone: 'destructive' as const,
        };
      case 'deleteIncome':
        return {
          heading: this.i18n.t('bills.income.deleteHeading', { name: action.source.name }),
          message: this.i18n.t('bills.income.deleteMessage'),
          action: this.i18n.t('common.delete'),
          tone: 'destructive' as const,
        };
    }
  });

  /** "Add a bill" from the jump bar. */
  private readonly asked = pageAction();

  constructor() {
    void this.load();
    effect(() => {
      if (this.asked() !== 'bill' || this.loading()) {
        return;
      }
      untracked(() => {
        this.asked.set(null);
        if (this.canWrite()) {
          this.openAddBill();
        }
      });
    });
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
    // Its own read: a failure, or an older server without it, leaves only these questions out.
    void this.billMatches.load();
    try {
      const [categories, accounts, debts] = await Promise.all([
        firstValueFrom(this.categoriesService.list()),
        firstValueFrom(this.accountsService.list()),
        // Only for "This bill pays off a debt": the page reads without it.
        firstValueFrom(this.debtsService.list()).catch(() => null),
      ]);
      this.categories.set(categories.content);
      this.accounts.set(accounts.content);
      this.debts.set(debts?.debts ?? []);
      await this.readPeriod();
      this.noHousehold.set(false);
      void this.loadSuggestions();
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
   * Reads one month: its bills, its income and the summary.
   *
   * The headline comes from the summary endpoint rather than from these three responses added up,
   * so the figure the page leads with cannot disagree with the blocks beneath it.
   */
  private async readPeriod(): Promise<void> {
    const period = this.period();
    const [bills, income, summary] = await Promise.allSettled([
      firstValueFrom(this.bills.list(period)),
      firstValueFrom(this.income.list(period)),
      firstValueFrom(this.summaries.get(period)),
    ]);
    // Not a member any more: the whole page says so, as before, rather than three sections.
    for (const result of [bills, income, summary]) {
      if (result.status === 'rejected' && asApiError(result.reason).status === 403) {
        throw result.reason;
      }
    }
    // A section that could not be read is emptied, never left showing another month's rows.
    if (bills.status === 'fulfilled') {
      this.billsError.set(null);
      this.allBills.set(bills.value.content);
      this.saveUpOffered.set(bills.value.saveUpOffered === true);
      this.byAccount.set(bills.value.byAccount ?? []);
      this.billTotals.set({
        total: bills.value.total,
        outstanding: bills.value.outstanding,
        overdue: bills.value.overdue,
      });
    } else {
      this.billsError.set(asApiError(bills.reason));
      this.allBills.set([]);
      this.byAccount.set([]);
      this.billTotals.set(null);
    }
    if (!this.byAccount().some((group) => group.accountId === this.accountFilter())) {
      this.accountFilter.set('');
    }
    if (income.status === 'fulfilled') {
      this.incomeError.set(null);
      this.allIncome.set(income.value.content);
      this.incomeTotal.set(income.value.total);
    } else {
      this.incomeError.set(asApiError(income.reason));
      this.allIncome.set([]);
      this.incomeTotal.set(null);
    }
    if (summary.status === 'fulfilled') {
      this.summaryError.set(null);
      this.summary.set(summary.value);
    } else {
      this.summaryError.set(asApiError(summary.reason));
      this.summary.set(null);
    }
    // Not awaited: figures beside the headline, never in its way.
    void this.readAdvice(period);
  }

  /** Over by and the tips. A failure leaves them out; an answer for another month is dropped. */
  private async readAdvice(period: string): Promise<void> {
    let advice: MoneyAdvice | null;
    try {
      advice = await firstValueFrom(this.adviceService.get(period));
    } catch {
      advice = null;
    }
    if (this.period() === period) {
      this.advice.set(advice);
    }
  }

  /** Re-reads the month after a write, leaving the categories and accounts already in hand. */
  private async reload(): Promise<void> {
    try {
      await this.readPeriod();
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    }
  }

  /** A section's Try again: the month is read again, and each section shows what came back. */
  protected async retrySections(): Promise<void> {
    await this.reload();
  }

  // ------------------------------------------------------------------------------- the period

  /** The month switcher's answer: `YYYY-MM`, one step from the month on screen. */
  protected async goToPeriod(period: string): Promise<void> {
    this.period.set(period);
    this.advice.set(null);
    this.resetDialogState();
    await this.reload();
  }

  // --------------------------------------------------------------------------- planned extras

  /**
   * Opens the sheet for the month on screen. The name *Let the plan decide* goes to is read from
   * the plan; it is a convenience, so a plan that cannot be read just leaves the name off.
   */
  protected async openAddExtra(): Promise<void> {
    this.resetDialogState();
    const plan = await firstValueFrom(this.debtPlan.get()).catch(() => null);
    this.extraDialog.set({ planTarget: planTopRungName(plan), row: null });
  }

  /**
   * Edit on a planned extra's row. The breakdown carries only what its line shows, so the full row
   * (month, paid, version) is read from the list for this month; a *Let the plan decide* row has no
   * debt to ask by, which is why it is read by month and found by id.
   */
  protected async openEditExtra(id: string): Promise<void> {
    this.resetDialogState();
    this.busyId.set(id);
    try {
      const [page, plan] = await Promise.all([
        firstValueFrom(this.plannedExtras.list({ month: this.period() })),
        firstValueFrom(this.debtPlan.get()).catch(() => null),
      ]);
      const row = page.content.find((one) => one.id === id) ?? null;
      if (row === null) {
        // Deleted from another screen meanwhile: the month is re-read and the row is gone.
        await this.reload();
        return;
      }
      this.extraDialog.set({ planTarget: planTopRungName(plan), row });
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
    }
  }

  protected askRemoveExtra(id: string): void {
    this.resetDialogState();
    this.removingExtra.set(id);
  }

  protected cancelRemoveExtra(): void {
    this.removingExtra.set(null);
  }

  /** Deletes the confirmed row. Payments linked to it stay, unlinked. */
  protected async removeExtra(): Promise<void> {
    const id = this.removingExtra();
    if (id === null || this.busyId() !== null) {
      return;
    }
    this.busyId.set(id);
    this.actionError.set(null);
    try {
      await firstValueFrom(this.plannedExtras.remove(id));
      this.notice.set('plannedExtra.removed');
      await this.reload();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.removingExtra.set(null);
      this.busyId.set(null);
    }
  }

  protected closeAddExtra(): void {
    this.extraDialog.set(null);
    this.resetDialogState();
  }

  protected async submitExtra(form: PlannedExtraFormValue): Promise<void> {
    const row = this.extraDialog()?.row ?? null;
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (row === null) {
        await firstValueFrom(
          this.plannedExtras.create(buildCreatePlannedExtra({ ...form, month: this.period() })),
        );
        this.notice.set('plannedExtra.added');
      } else {
        const patch = buildUpdatePlannedExtra(row, form);
        if (!plannedExtraPatchIsEmpty(patch)) {
          await firstValueFrom(this.plannedExtras.update(row.id, patch));
          this.notice.set('plannedExtra.saved');
        }
      }
      this.extraDialog.set(null);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  // --------------------------------------------------------------------------------- the bills

  protected openAddBill(): void {
    this.resetDialogState();
    this.billDialog.set({ bill: null });
  }

  /** Its own request, and never a reason to fail the page: an older server has none. */
  private async loadSuggestions(): Promise<void> {
    const page = await firstValueFrom(this.bills.suggestions(this.today())).catch(() => null);
    this.suggestions.set(page?.content ?? []);
    const asked = this.suggestions().find(
      (one) => this.suggestionKey(one) === this.askedSuggestion,
    );
    this.askedSuggestion = null;
    if (asked && this.canWrite()) {
      this.addSuggested(asked);
    }
  }

  /**
   * The card's one line: *"$15.49 monthly, next about Sep 3, 2026 · Seen 4 times in Everyday
   * Checking"*. The amount is the server's string, formatted, never parsed.
   */
  protected suggestionDetail(suggestion: BillSuggestion): string {
    const summary = this.i18n.t('bills.suggest.summary', {
      amount: this.i18n.formatMoney(suggestion.amount, this.currency()),
      cadence: this.i18n.t(cadenceKey(suggestion.cadence)),
      date: this.i18n.formatDate(suggestion.nextDate),
    });
    const seen = this.i18n.t('bills.suggest.seen', {
      count: suggestion.occurrences,
      account: suggestion.accountName ?? '',
    });
    return `${summary} · ${seen}`;
  }

  /** *Add it*, and *Already have it* once there is a bill to have. *Not a bill* sits under them. */
  /** *"Adding it plans $15.99 monthly. No money moves."*: a plan, never a payment (CLAUDE.md #13). */
  protected suggestionNote(suggestion: BillSuggestion): string {
    return this.i18n.t('bills.suggest.note', {
      amount: this.i18n.formatMoney(suggestion.amount, this.currency()),
      cadence: this.i18n.t(cadenceKey(suggestion.cadence)),
    });
  }

  protected readonly suggestionActions = computed((): readonly InboxAction[] => [
    { id: 'add', label: this.i18n.t('bills.suggest.add'), primary: true },
    ...(this.activeBills().length > 0
      ? [{ id: 'have', label: this.i18n.t('bills.suggest.have') }]
      : []),
  ]);

  /** The card's two answers call what their own buttons called before the shared card. */
  protected onSuggestionAction(suggestion: BillSuggestion, action: string): void {
    if (action === 'add') {
      this.addSuggested(suggestion);
    } else if (action === 'have') {
      this.openLink(suggestion);
    }
  }

  protected suggestionKey(suggestion: BillSuggestion): string {
    return `${suggestion.payeeId}:${suggestion.accountId}`;
  }

  /** "Add it": the ordinary bill form, filled in. Nothing is saved until the person saves it. */
  protected addSuggested(suggestion: BillSuggestion): void {
    this.resetDialogState();
    this.billDialog.set({ bill: null, suggestion });
  }

  /** One object per open dialog: a fresh one each check would re-fill the form over the person's edits. */
  protected readonly billDraft = computed(() => {
    const suggestion = this.billDialog()?.suggestion;
    return suggestion ? draftFrom(suggestion) : null;
  });

  protected async dismissSuggestion(suggestion: BillSuggestion): Promise<void> {
    await this.answerSuggestion(async () => {
      await firstValueFrom(this.bills.dismissSuggestion(suggestion.payeeId));
      this.dismissed.set(suggestion);
    });
  }

  protected async undoDismiss(): Promise<void> {
    const suggestion = this.dismissed();
    if (!suggestion) {
      return;
    }
    await this.answerSuggestion(async () => {
      await firstValueFrom(this.bills.undismissSuggestion(suggestion.payeeId));
      this.dismissed.set(null);
    });
  }

  protected openLink(suggestion: BillSuggestion): void {
    this.linking.set(suggestion);
    this.linkBillId.set('');
  }

  protected closeLink(): void {
    this.linking.set(null);
  }

  protected async linkSuggestion(): Promise<void> {
    const suggestion = this.linking();
    const billId = this.linkBillId();
    if (!suggestion || billId === '') {
      return;
    }
    await this.answerSuggestion(async () => {
      await firstValueFrom(
        this.bills.linkSuggestion(suggestion.payeeId, suggestion.accountId, billId),
      );
      this.linking.set(null);
      this.notice.set('bills.suggest.linked');
      await this.reload();
    });
  }

  private async answerSuggestion(action: () => Promise<void>): Promise<void> {
    if (!this.canWrite() || this.suggestionBusy()) {
      return;
    }
    this.suggestionBusy.set(true);
    this.suggestionError.set(null);
    try {
      await action();
      await this.loadSuggestions();
    } catch (thrown) {
      this.suggestionError.set(asApiError(thrown));
    } finally {
      this.suggestionBusy.set(false);
    }
  }

  protected openEditBill(bill: Bill): void {
    this.resetDialogState();
    this.billDialog.set({ bill });
    void this.readBillTerms(bill.id);
  }

  protected closeBillDialog(): void {
    this.billDialog.set(null);
    this.billTerms.set(null);
    this.resetDialogState();
  }

  protected openHistory(bill: Bill): void {
    this.resetDialogState();
    this.historyDialog.set(bill);
    void this.readBillTerms(bill.id);
  }

  protected closeHistory(): void {
    this.historyDialog.set(null);
    this.billTerms.set(null);
  }

  /**
   * Reads one bill's amount history. Its own request, and never a reason to fail the page: a server
   * a release behind answers `404` and the history is simply not shown (ADR-0056).
   */
  private async readBillTerms(id: string): Promise<void> {
    this.billTerms.set(null);
    const rows = await firstValueFrom(this.bills.termsHistory(id)).catch(
      (): BillTermsRow[] | null => null,
    );
    // An answer for a bill whose dialog has since closed, or moved on, is not this dialog's.
    const open = this.billDialog()?.bill?.id ?? this.historyDialog()?.id;
    if (open === id) {
      this.billTerms.set(rows);
    }
  }

  protected askToRemoveTerms(termsId: string): void {
    const bill = this.billDialog()?.bill;
    if (bill) {
      this.pending.set({ kind: 'removeTerms', bill, termsId });
    }
  }

  /**
   * Removes a change of amount from the open dialog, then re-reads the bill and its history so the
   * dialog shows the amount that applies now. A refusal is said inside the dialog.
   */
  private async removeBillTerms(bill: Bill, termsId: string): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(this.bills.removeTerms(bill.id, termsId));
      await this.reload();
      const fresh = this.allBills().find((candidate) => candidate.id === bill.id);
      if (fresh && this.billDialog()?.bill?.id === bill.id) {
        this.billDialog.set({ bill: fresh });
      }
      await this.readBillTerms(bill.id);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  protected async submitBill(form: BillFormValue): Promise<void> {
    const target = this.billDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target.bill === null) {
        const created = await firstValueFrom(this.bills.create(buildBillCreate(form)));
        this.notice.set('bills.created');
        if (target.suggestion) {
          // The bill exists either way; the link only stops it being offered again and lets later
          // charges attach themselves, so a refusal here is not the save's failure.
          const from = target.suggestion;
          await firstValueFrom(
            this.bills.linkSuggestion(from.payeeId, from.accountId, created.id),
          ).catch(() => undefined);
          void this.loadSuggestions();
        }
        await this.saveStatementNames(created.id, form);
      } else {
        const patch = buildBillPatch(target.bill, form);
        if (patchIsEmpty(patch) && !form.statementNames) {
          this.closeBillDialog();
          return;
        }
        if (!patchIsEmpty(patch)) {
          await firstValueFrom(this.bills.update(target.bill.id, patch));
        }
        await this.saveStatementNames(target.bill.id, form);
        this.notice.set('bills.updated');
      }
      this.billDialog.set(null);
      await this.reload();
      if (form.debt && form.debt.mode !== 'none') {
        // A debt was created or linked with the bill: the list the form offers has changed.
        const debts = await firstValueFrom(this.debtsService.list()).catch(() => null);
        this.debts.set(debts?.debts ?? this.debts());
      }
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /**
   * "How it shows on your statement" (#163), after the bill is saved: the bill exists either way,
   * so a refusal here says so plainly rather than failing the save.
   */
  private async saveStatementNames(billId: string, form: BillFormValue): Promise<void> {
    if (!form.statementNames) {
      return;
    }
    await firstValueFrom(this.statementNames.replace(billId, form.statementNames)).catch(() =>
      this.notice.set('billMatch.field.saveFailed'),
    );
  }

  /** What "Looks like a bill → Add it" will link: its payee, exactly, in its account. */
  protected readonly statementDraft = computed<StatementNameDraft[] | null>(() => {
    const suggestion = this.billDialog()?.suggestion;
    return suggestion
      ? [{ matchText: suggestion.payeeName, matchKind: 'EXACT', accountId: suggestion.accountId }]
      : null;
  });

  // --------------------------------------------------------------------------- the occurrences

  /**
   * The one-tap action: paid, for what was budgeted, today.
   *
   * No amount and no paid date in the body — the server defaults them to the expected amount and
   * the device's `today`, read at the tap. "I paid it" is the thing somebody taps while looking at
   * a bank app.
   */
  protected async markPaid(bill: Bill, occurrence: BillOccurrence): Promise<void> {
    // One tap only when the bill itself names an open account in its currency. Anything else asks,
    // with the account last used already chosen: money is never recorded silently into an account
    // the bill does not name (#115). A bill that pays a debt asks too (#127): the box to also
    // record it there is ticked, and one tap would decide that without showing it.
    const own = bill.paidFromAccountId ?? '';
    const account = this.payableAccounts().some((one) => one.id === own) ? own : '';
    // A bill saving up asks too (#212): "Also move from Savings" is ticked, and one tap would
    // decide that without showing it.
    if (account === '' || bill.debtId || bill.saveUp) {
      await this.openMarkPaid(bill, occurrence);
      return;
    }
    const offer = await this.readMarkPaidOffer(bill, occurrence, account);
    if (offer === undefined) {
      return;
    }
    // A payment already recorded, or a row the bank brought in (rule 30), is offered before a
    // second one is recorded.
    if (offer.recorded || offer.bankRows) {
      this.showMarkPaid(bill, occurrence, offer.recorded);
      return;
    }
    await this.run(
      occurrenceId(occurrence),
      bill.name,
      () =>
        this.bills.record(bill.id, occurrence.dueDate, buildMarkPaidRecord(new Date(), account)),
      'bills.markedPaid',
    );
  }

  protected isLinked(accountId: string | null | undefined): boolean {
    return this.accounts().some((account) => account.id === accountId && !!account.bank);
  }

  /** A Mark paid read is on its way: other taps wait for it rather than open a second sheet. */
  private markPaidReading = false;
  /** Bumped whenever a dialog opens or closes, so an answer that lands later is not used. */
  private markPaidSequence = 0;

  /**
   * What "How was it paid?" offers for this occurrence, read before it opens: the transaction
   * already recorded that the server points at (#115), and whether the bank brought in a row for
   * the account it would record from (rule 30). Both are asked at once. A row the bank offers is
   * not offered twice. `undefined` when another read was on its way, or the answer came too late.
   */
  private async readMarkPaidOffer(
    bill: Bill,
    occurrence: BillOccurrence,
    accountId: string,
  ): Promise<{ recorded: RecordedOffer | null; bankRows: boolean } | undefined> {
    if (this.markPaidReading) {
      return undefined;
    }
    this.markPaidReading = true;
    const sequence = ++this.markPaidSequence;
    this.busyId.set(occurrenceId(occurrence));
    try {
      const [found, bankRows] = await Promise.all([
        this.recordedCandidates(bill, occurrence),
        this.bankRowIds(accountId, occurrence.expectedAmount),
      ]);
      if (sequence !== this.markPaidSequence) {
        return undefined;
      }
      const row = found ? suggestedRow(found.transactions) : null;
      const recorded =
        found && row && !bankRows.includes(row.id)
          ? {
              row,
              debtPrompt: found.debtPrompt,
              // The row's own answer (0.8.2): the payment on the loan its link would find.
              existingPayment: found.existingPayment ?? row.existingPayment ?? null,
            }
          : null;
      return { recorded, bankRows: bankRows.length > 0 };
    } finally {
      this.markPaidReading = false;
      this.busyId.set(null);
    }
  }

  /** The occurrence's recorded rows; nothing for one not due, or when they cannot be read. */
  private async recordedCandidates(
    bill: Bill,
    occurrence: BillOccurrence,
  ): Promise<RecordedCandidates | null> {
    if (occurrence.status !== 'DUE') {
      return null;
    }
    try {
      return await firstValueFrom(this.planLinks.billTransactions(bill.id, occurrence.dueDate));
    } catch {
      return null;
    }
  }

  /**
   * The transactions behind the rows the bank brought in that could be this payment. None without
   * an account or a connection, and none when they cannot be read (an older server).
   */
  private async bankRowIds(accountId: string, amount: string): Promise<readonly string[]> {
    if (
      accountId === '' ||
      !(this.isLinked(accountId) || (await this.bankService.hasConnection()))
    ) {
      return [];
    }
    try {
      const found = await firstValueFrom(
        this.bankService.candidates([{ accountId, amount: `-${amount}`, date: this.today() }]),
      );
      return (found.legs[0]?.candidates ?? []).map((row) => row.transactionId);
    } catch {
      return [];
    }
  }

  // ------------------------------------------------------------------ Saving up (#212, ADR-0093)

  /**
   * *Saving up*: each bill saving up, one short line each, all figures the server's. Empty on an
   * older server, which sends no `saveUp`, so the page reads exactly as before.
   */
  protected readonly savingUpList = computed(() =>
    this.shownBills()
      .filter((bill): bill is Bill & { saveUp: SaveUp } => !!bill.saveUp)
      .map((bill) => {
        const saveUp = bill.saveUp;
        const money = (amount: string) => this.i18n.formatMoney(amount, bill.currency);
        const owed = compareAmounts(saveUp.toSetAside, '0') === 1;
        const month = shiftPeriod(saveUp.dueOn.slice(0, 7), 1);
        return {
          bill,
          saveUp,
          line: saveUp.paidThisCycle
            ? this.i18n.t('bills.saveUp.paid', {
                month: this.i18n.formatMonthName(Number(month.slice(5, 7))),
              })
            : this.i18n.t('bills.saveUp.row', {
                monthly: money(saveUp.monthly),
                saved: money(saveUp.saved),
                target: money(saveUp.target),
              }),
          due: this.i18n.t('bills.saveUp.due', { date: this.i18n.formatDate(saveUp.dueOn) }),
          behind:
            compareAmounts(saveUp.behind, '0') === 1
              ? this.i18n.t('bills.saveUp.behind', { amount: money(saveUp.behind) })
              : null,
          // Set aside while part of this month's share is still to move and the switch is on.
          canSetAside: owed && saveUp.open && !saveUp.accountArchived,
          done: !owed && compareAmounts(saveUp.setAside, '0') === 1,
        };
      }),
  );

  protected readonly setAsideDialog = signal<{ bill: Bill; saveUp: SaveUp } | null>(null);
  /** What *Link it* offers: money into the savings account lately, `null` while it is read. */
  protected readonly setAsideRows = signal<readonly Transaction[] | null>(null);

  protected openSetAside(bill: Bill): void {
    if (!bill.saveUp) {
      return;
    }
    this.resetDialogState();
    this.setAsideRows.set(null);
    this.setAsideDialog.set({ bill, saveUp: bill.saveUp });
  }

  protected closeSetAside(): void {
    this.setAsideDialog.set(null);
    this.resetDialogState();
  }

  /**
   * The rows *Link it* may offer (D9): money that came into the savings account this month or in
   * the 7 days before it, that nothing else has taken. Spending is never offered; the server checks.
   */
  protected async loadSetAsideRows(): Promise<void> {
    const target = this.setAsideDialog();
    if (!target) {
      return;
    }
    const today = this.today();
    try {
      const found = await firstValueFrom(
        this.transactions.list({
          accountId: target.saveUp.accountId,
          from: shiftDate(`${today.slice(0, 7)}-01`, -7),
          to: today,
        }),
      );
      this.setAsideRows.set(found.content.filter(linkableIntoSavings));
    } catch {
      this.setAsideRows.set([]);
    }
  }

  protected async submitSetAside(request: SetAsideRequest): Promise<void> {
    const target = this.setAsideDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(this.bills.setAside(target.bill.id, request));
      this.setAsideDialog.set(null);
      this.notice.set('bills.setAside.done');
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /**
   * *Move $600 from Savings*, later (D10, N8): a payment made from another account that is not a
   * card, whose fund covered something, and that moved nothing back. `null` for every other row.
   * When the server found the bank's transfer it would link (`bankTransferToLink`), the action is
   * *Link the bank's transfer*, and it links that one.
   */
  protected moveOffer(bill: Bill, occurrence: BillOccurrence): MoveOffer | null {
    const saveUp = bill.saveUp;
    const covered = occurrence.fundCovered ?? null;
    if (
      !saveUp ||
      covered === null ||
      compareAmounts(covered, '0') !== 1 ||
      occurrence.status !== 'PAID' ||
      occurrence.fundMoveTransactionId ||
      !occurrence.paidFromAccountId ||
      occurrence.paidFromAccountId === saveUp.accountId ||
      saveUp.accountArchived
    ) {
      return null;
    }
    const paidFrom = this.accounts().find((one) => one.id === occurrence.paidFromAccountId);
    if (!paidFrom || paidFrom.type === 'CREDIT_CARD') {
      return null;
    }
    const link = occurrence.bankTransferToLink?.transactionId ?? null;
    return {
      amount: covered,
      account: saveUp.accountName,
      link,
      label: link ? 'bills.saveUp.linkLater' : 'bills.saveUp.moveLater',
    };
  }

  protected moveLater(bill: Bill, occurrence: BillOccurrence, move: MoveOffer): void {
    void this.run(
      occurrenceId(occurrence),
      bill.name,
      () =>
        move.link
          ? this.bills.moveFromSavings(bill.id, occurrence.dueDate, move.link)
          : this.bills.moveFromSavings(bill.id, occurrence.dueDate),
      move.link ? 'bills.saveUp.linked' : 'bills.saveUp.moved',
    );
  }

  // ------------------------------------------------------------- Mark paid, with no account (#115)

  protected readonly markPaidDialog = signal<
    (UseTarget & { recorded: RecordedOffer | null }) | null
  >(null);

  /** "How was it paid?", from any way in: what was already recorded is read first. */
  protected async openMarkPaid(bill: Bill, occurrence: BillOccurrence): Promise<void> {
    const offer = await this.readMarkPaidOffer(bill, occurrence, this.paidFromDefault(bill));
    if (offer !== undefined) {
      this.showMarkPaid(bill, occurrence, offer.recorded);
    }
  }

  private showMarkPaid(
    bill: Bill,
    occurrence: BillOccurrence,
    recorded: RecordedOffer | null,
  ): void {
    this.resetDialogState();
    this.markPaidDialog.set({ bill, occurrence, recorded });
  }

  /** "Already recorded?" answered with the offered row: linked, exactly as the picker links. */
  protected async useRecordedFromMarkPaid(pick: {
    transactionId: string;
    recordDebtPayment?: boolean;
    secondDebtPayment?: boolean;
  }): Promise<void> {
    const target = this.markPaidDialog();
    if (target) {
      await this.linkTransaction(
        target,
        pick.transactionId,
        pick.recordDebtPayment,
        () => this.markPaidDialog.set(null),
        pick.secondDebtPayment === true,
      );
    }
  }

  protected closeMarkPaid(): void {
    this.markPaidDialog.set(null);
    this.resetDialogState();
  }

  /** Records the payment from the chosen account, and remembers it so the next tap is one tap. */
  protected async submitMarkPaid(pick: {
    accountId: string;
    recordDebtPayment: boolean;
    bankMatchToken?: string;
    bankRowsDeclined?: boolean;
    moveFromSavings?: boolean;
  }): Promise<void> {
    const { accountId, recordDebtPayment, bankMatchToken, bankRowsDeclined, moveFromSavings } =
      pick;
    const target = this.markPaidDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const marked = await firstValueFrom(
        this.bills.record(target.bill.id, target.occurrence.dueDate, {
          ...buildMarkPaidRecord(new Date(), accountId, recordDebtPayment),
          // The server finds the offered row again from the amount beside the token.
          ...(bankMatchToken
            ? { bankMatchToken, actualAmount: target.occurrence.expectedAmount }
            : {}),
          ...(bankRowsDeclined ? { bankRowsDeclined } : {}),
          ...(moveFromSavings ? { moveFromSavings } : {}),
        }),
      );
      this.lastAccount.remember('bill-payment', accountId);
      // What the server did on the loan, never the box as it was sent (0.8.2).
      this.notice.set(
        marked?.debtPaymentRecorded === true
          ? 'planLink.doneBillDebt'
          : marked?.debtPaymentSkipped === 'ALREADY_LOGGED'
            ? 'planLink.doneBillAlreadyLogged'
            : marked?.debtPaymentSkipped === 'ASKED'
              ? 'planLink.doneBillAsked'
              : 'bills.markedPaid',
      );
      this.markPaidDialog.set(null);
      await this.reload();
      await this.refreshDebts(marked?.debtPaymentRecorded ?? recordDebtPayment);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /** Mark paid on a bill a card pays: Pay a card for that card, which also marks the bill. */
  protected payCardFromMarkPaid(card: PaysCard): void {
    this.markPaidDialog.set(null);
    this.resetDialogState();
    this.notice.set(null);
    this.cardNotice.set([]);
    this.payingCard.set(card.id);
  }

  protected closePayCard(): void {
    this.payingCard.set(null);
  }

  protected async cardPaid(lines: readonly string[]): Promise<void> {
    this.payingCard.set(null);
    this.cardNotice.set(lines);
    await this.reload();
    await this.refreshDebts(true);
  }

  protected async useTransactionFromMarkPaid(): Promise<void> {
    const target = this.markPaidDialog();
    if (target) {
      await this.openUseTransaction(target.bill, target.occurrence);
    }
  }

  /** The account "How was it paid?" opens on: the bill's own, else the one last paid from. */
  protected paidFromDefault(bill: Bill): string {
    const own = bill.paidFromAccountId ?? '';
    return this.payableAccounts().some((one) => one.id === own) ? own : this.lastPaidFrom();
  }

  /** A debt payment was just logged: re-read the debts this page lists, so none is stale (#127). */
  private async refreshDebts(recorded: boolean): Promise<void> {
    if (!recorded) {
      return;
    }
    const debts = await firstValueFrom(this.debtsService.list()).catch(() => null);
    this.debts.set(debts?.debts ?? this.debts());
  }

  /** What the payment sheet preselects: the bill's own account, else this person's last one. */
  protected readonly paymentAccount = computed(() => {
    const target = this.paymentDialog();
    return target ? (markPaidAccount(target.bill, this.lastPaidFrom()) ?? '') : '';
  });

  // ----------------------------------------------------------------------- bills by account

  /** `''` for every bill; otherwise the account whose bills are shown. */
  protected readonly accountFilter = signal('');
  protected readonly byAccount = signal<readonly AccountBills[]>([]);
  protected readonly shownBills = computed(() => {
    const filter = this.accountFilter();
    return filter === ''
      ? this.activeBills()
      : this.activeBills().filter((bill) => bill.paidFromAccountId === filter);
  });

  // ------------------------------------------------------------- the month, as rows (#180, A)

  /** The figure tiles' counts. Over every bill sent, as `total` is, so the two never disagree. */
  protected readonly billCount = computed(() => billCounts(this.allBills()));
  protected readonly paycheckCount = computed(() => paycheckCounts(this.allIncome()));
  /** *"$186.00 overdue"* under Still to pay, left out at zero. */
  protected readonly overdueShown = computed(() => {
    const overdue = this.billTotals()?.overdue;
    return overdue !== undefined && !isZeroAmount(overdue) ? overdue : null;
  });

  /**
   * *Paid so far*: the month's bills as three parts of one bar, each a ratio of the
   * server's total through `amountFraction`; the figures it states are the server's own strings,
   * and no money is summed (the tiles' rule). Null when the month has no bills to draw.
   */
  protected readonly paidChart = computed(() => {
    const totals = this.billTotals();
    if (totals === null || this.billCount().count === 0) {
      return null;
    }
    const share = (amount: string) =>
      Math.min(1, Math.max(0, amountFraction(amount, totals.total) ?? 0));
    // Percentages, rounded to a ten-thousandth so a part never reads 30.000000000000004%.
    const percent = (fraction: number) => Math.round(fraction * 1_000_000) / 10_000;
    const outstanding = share(totals.outstanding);
    const overdue = Math.min(outstanding, share(totals.overdue));
    return {
      paid: percent(1 - outstanding),
      overdue: percent(overdue),
      due: percent(outstanding - overdue),
      outstanding: totals.outstanding,
      overdueAmount: this.overdueShown(),
    };
  });

  /** Statement-name questions (#163) and what an answer did; read with the month. */
  protected readonly billMatches = inject(BillMatchesStore);

  /**
   * Needs you's *Is this your Phone bill?* (kind 1) for a bill in Still to pay: any choice naming
   * one of its occurrences. Questions about other bills stay on Needs you alone.
   */
  protected readonly billAsks = computed(() => {
    const due = new Set(this.dueRows().map((row) => `${row.bill.id}:${row.occurrence.dueDate}`));
    return asksAbout(this.billMatches.asks(), due);
  });

  /** The same answers as Needs you: Yes marks the bill paid with the bank's charge, No asks no more. */
  protected async answerBillAsk(answered: BillAnswer): Promise<void> {
    if (answered.choice?.dueDate) {
      await this.billMatches.markPaid(
        answered.ask,
        answered.choice.billId,
        answered.choice.dueDate,
        answered.countExtra,
      );
    } else {
      await this.billMatches.notThisBill(answered.ask);
    }
    if (this.billMatches.answerError() === null) {
      await this.reload();
    }
  }

  protected async undoBillAsk(): Promise<void> {
    await this.billMatches.undoAnswer();
    await this.reload();
  }

  /** *Still to pay*: every due occurrence of the bills shown, overdue first, then by date. */
  protected readonly dueRows = computed<readonly RowView[]>(() =>
    stillToPay(this.shownBills()).map((row) =>
      this.view(row, row.occurrence.dueDate, this.dueMeta(row)),
    ),
  );
  /** *Paid*, the latest first. Collapsed to {@link PAID_SHOWN} until Show all. */
  protected readonly paidList = computed<readonly RowView[]>(() =>
    paidRows(this.shownBills()).map((row) =>
      this.view(row, paidOn(row.occurrence), this.paidMeta(row)),
    ),
  );
  protected readonly paidOpen = signal(false);
  protected readonly paidShown = computed(() =>
    this.paidOpen() ? this.paidList() : this.paidList().slice(0, PAID_SHOWN),
  );
  protected readonly paidFolds = computed(() => this.paidList().length > PAID_SHOWN);
  /** Skipped this month: listed under Not due, since it did not apply. */
  protected readonly skippedList = computed<readonly RowView[]>(() =>
    skippedRows(this.shownBills()).map((row) =>
      this.view(row, row.occurrence.dueDate, this.i18n.t(scheduleKindKey(row.bill.schedule.kind))),
    ),
  );
  /** Bills with a date to fall on and nothing in this month, each with its schedule. */
  protected readonly notDueList = computed(() =>
    // A bill saving up is in *Saving up* instead, so it is listed once (#212).
    notDueDatedBills(this.shownBills().filter((bill) => !bill.saveUp)).map((bill) => ({
      bill,
      meta: this.said(bill.schedule),
    })),
  );
  /**
   * Irregular bills with nothing recorded this month, under *Still to pay* (#210): one line, "No
   * set date · Not counted until paid", and Mark paid on the date chosen.
   */
  protected readonly noDateList = computed(() =>
    noSetDateBills(this.shownBills()).map((bill) => ({
      bill,
      meta: `${this.i18n.t('bills.tab.noSetDate')} · ${this.i18n.t('bills.tab.notCountedUntilPaid')}`,
      showsAmount: !isZeroAmount(bill.expectedAmount),
    })),
  );
  protected readonly paycheckCountKey = computed<MessageKey>(() =>
    this.paycheckCount().count === 1
      ? 'bills.tab.paychecksReceivedOne'
      : 'bills.tab.paychecksReceived',
  );
  protected readonly billCountKey = computed<MessageKey>(() =>
    this.dueRows().length === 1 ? 'bills.tab.billCountOne' : 'bills.tab.billCount',
  );

  /** *Coming in*: each paycheck of the month, by date, the retired sources' that still count too. */
  protected readonly paycheckList = computed<readonly PaycheckView[]>(() =>
    paycheckRows(this.allIncome()).map((row) => ({
      ...row,
      key: paycheckId(row.paycheck),
      meta: this.paycheckMeta(row),
    })),
  );
  /** Active sources with no paycheck this month, still listed so they can be changed. */
  protected readonly quietIncome = computed(() =>
    this.activeIncome().filter((source) => source.paychecks.length === 0),
  );

  /** Nothing planned at all: one line and the two ways to start, in place of the columns. */
  protected readonly monthEmpty = computed(
    () =>
      this.billsError() === null &&
      this.incomeError() === null &&
      this.activeBills().length === 0 &&
      this.activeIncome().length === 0,
  );

  /** *Looks like a bill* shows three here; the rest are in Needs you. */
  protected readonly topSuggestions = computed(() =>
    this.suggestions().slice(0, SUGGESTIONS_SHOWN),
  );

  private view(row: BillRow, date: string, meta: string): RowView {
    return {
      ...row,
      key: occurrenceId(row.occurrence),
      meta,
      day: this.dayOfMonth(date),
      month: this.monthShort(date),
      date,
    };
  }

  /** One fact: how late, else the debt it pays, else how often and when. */
  private dueMeta({ bill, occurrence }: BillRow): string {
    if (occurrence.overdue) {
      const late = daysLate(occurrence.dueDate, this.today());
      return late === 1
        ? this.i18n.t('bills.tab.dayLate')
        : this.i18n.t('bills.tab.daysLate', { count: late });
    }
    if (bill.debtName) {
      return bill.paidFromAccountName
        ? this.i18n.t('bills.tab.paysDebtFrom', {
            debt: bill.debtName,
            account: bill.paidFromAccountName,
          })
        : this.i18n.t('bills.tab.paysDebt', { debt: bill.debtName });
    }
    return this.i18n.t('bills.tab.dueWhen', {
      schedule: this.shortSchedule(bill.schedule),
      when: this.when(occurrence.dueDate),
    });
  }

  /** Who said it was paid: the bank's match, a card payment, or the household. */
  private paidMeta({ occurrence }: BillRow): string {
    const date = this.monthDay(paidOn(occurrence));
    if (occurrence.paidByCardPayment) {
      return this.i18n.t('bills.paidByCardPayment', {
        date: this.i18n.formatDate(occurrence.paidByCardPayment.date),
      });
    }
    if (occurrence.statusSource === 'AUTO_MATCHED') {
      return occurrence.paidFromAccountName
        ? this.i18n.t('bills.tab.matched', { date, account: occurrence.paidFromAccountName })
        : this.i18n.t('bills.tab.matchedNoAccount', { date });
    }
    return this.i18n.t('bills.tab.recorded', { date });
  }

  private paycheckMeta({ source, paycheck }: PaycheckRow): string {
    if (paycheck.received) {
      return this.i18n.t('bills.tab.received', { date: this.monthDay(paycheck.payDate) });
    }
    const when = this.when(paycheck.payDate);
    return source.accountName
      ? this.i18n.t('bills.tab.expected', { when, account: source.accountName })
      : this.i18n.t('bills.tab.expectedNoAccount', { when });
  }

  /** "Every Friday" for a weekly bill; the kind alone otherwise, as the date says the rest. */
  private shortSchedule(schedule: Schedule): string {
    return schedule.kind === 'WEEKLY'
      ? this.said(schedule)
      : this.i18n.t(scheduleKindKey(schedule.kind));
  }

  private when(date: string): string {
    switch (nearDay(date, this.today())) {
      case 'today':
        return this.i18n.t('bills.tab.today');
      case 'tomorrow':
        return this.i18n.t('bills.tab.tomorrow');
      default:
        return this.monthDay(date);
    }
  }

  /** A calendar date's parts, in UTC so the date stays the one it names (`formatDate`). */
  private formatPart(date: string, options: Intl.DateTimeFormatOptions): string {
    const parsed = new Date(date);
    return Number.isNaN(parsed.getTime())
      ? ''
      : new Intl.DateTimeFormat(this.i18n.locale(), { ...options, timeZone: 'UTC' }).format(parsed);
  }

  /** "Aug 3" — or "3 Aug" — in the viewer's locale. */
  private monthDay(date: string): string {
    return this.formatPart(date, { month: 'short', day: 'numeric' });
  }

  private dayOfMonth(date: string): string {
    return this.formatPart(date, { day: 'numeric' });
  }

  private monthShort(date: string): string {
    return this.formatPart(date, { month: 'short' });
  }

  protected readonly filteredAccount = computed(
    () => this.byAccount().find((group) => group.accountId === this.accountFilter()) ?? null,
  );
  protected filterBy(event: Event): void {
    this.accountFilter.set((event.target as HTMLSelectElement).value);
  }

  protected readonly filteredNames = computed(() =>
    this.shownBills()
      .map((bill) => bill.name)
      .join(', '),
  );

  protected async skip(bill: Bill, occurrence: BillOccurrence): Promise<void> {
    await this.run(
      occurrenceId(occurrence),
      bill.name,
      () => this.bills.record(bill.id, occurrence.dueDate, { status: 'SKIPPED' }),
      'bills.skipped',
    );
  }

  /** A date skipped before the bill started: one plain chip says all of it (0.8.2). */
  protected skippedBeforeStart(occurrence: BillOccurrence): boolean {
    return occurrence.status === 'SKIPPED' && occurrence.beforeStart === true;
  }

  /** An assertion that it is due — which is not the same as forgetting what was recorded. */
  protected async markDue(bill: Bill, occurrence: BillOccurrence): Promise<void> {
    await this.run(
      occurrenceId(occurrence),
      bill.name,
      () => this.bills.record(bill.id, occurrence.dueDate, { status: 'DUE' }),
      'bills.markedDue',
    );
  }

  protected openPayment(bill: Bill, occurrence: BillOccurrence | null): void {
    this.resetDialogState();
    this.paymentDialog.set({ bill, occurrence });
  }

  protected closePayment(): void {
    this.paymentDialog.set(null);
    this.resetDialogState();
  }

  protected async submitPayment(form: OccurrenceFormValue): Promise<void> {
    const target = this.paymentDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      // The due date identifies the occurrence; the sheet only chooses it for an irregular bill.
      const dueDate = target.occurrence?.dueDate ?? form.dueDate;
      const marked = await firstValueFrom(
        this.bills.record(target.bill.id, dueDate, buildPaidRecord(form)),
      );
      this.lastAccount.remember('bill-payment', form.paidFromAccountId);
      this.notice.set('bills.markedPaid');
      this.paymentDialog.set(null);
      await this.reload();
      await this.refreshDebts(marked?.debtPaymentRecorded ?? form.recordDebtPayment === true);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  // ------------------------------------------------------- a transaction already recorded (#112)

  protected readonly useDialog = signal<UseTarget | null>(null);
  protected readonly useRows = signal<readonly TransactionCandidate[]>([]);
  protected readonly useTruncated = signal(false);
  protected readonly useDebt = signal<Pick<
    RecordedCandidates,
    'currency' | 'debtPrompt' | 'existingPayment'
  > | null>(null);
  protected readonly useLoading = signal(false);
  protected readonly useAccountId = signal('');

  /**
   * Lists the unowned money out near the due date from the server's own bill-side query
   * (`transaction-candidates`): nothing is fetched wholesale or filtered here.
   */
  protected async openUseTransaction(bill: Bill, occurrence: BillOccurrence): Promise<void> {
    this.resetDialogState();
    this.paymentDialog.set(null);
    this.markPaidDialog.set(null);
    this.useAccountId.set(bill.paidFromAccountId ?? '');
    this.useRows.set([]);
    this.useTruncated.set(false);
    this.useDebt.set(null);
    this.useDialog.set({ bill, occurrence });
    await this.loadUseRows(bill.id, occurrence.dueDate);
  }

  /** The record form's own button: swap it for the picker on the same occurrence. */
  protected async useTransactionFromPayment(): Promise<void> {
    const target = this.paymentDialog();
    if (target?.occurrence) {
      await this.openUseTransaction(target.bill, target.occurrence);
    }
  }

  protected async chooseUseAccount(accountId: string): Promise<void> {
    const target = this.useDialog();
    this.useAccountId.set(accountId);
    if (target) {
      await this.loadUseRows(target.bill.id, target.occurrence.dueDate);
    }
  }

  protected closeUseTransaction(): void {
    this.useDialog.set(null);
    this.useRows.set([]);
    this.resetDialogState();
  }

  private async loadUseRows(billId: string, dueDate: string): Promise<void> {
    this.useLoading.set(true);
    this.dialogError.set(null);
    try {
      const found = await firstValueFrom(
        this.planLinks.billTransactions(billId, dueDate, this.useAccountId() || undefined),
      );
      this.useRows.set(found.transactions);
      this.useTruncated.set(found.truncated);
      this.useDebt.set(found);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.useLoading.set(false);
    }
  }

  /** Links the chosen transaction. The server marks the occurrence paid from it as it stands. */
  protected async useTransaction(pick: {
    transaction: TransactionCandidate;
    recordDebt?: boolean;
    secondDebtPayment?: boolean;
  }): Promise<void> {
    const target = this.useDialog();
    if (target) {
      await this.linkTransaction(
        target,
        pick.transaction.id,
        pick.recordDebt,
        () => this.useDialog.set(null),
        pick.secondDebtPayment === true,
      );
    }
  }

  private async linkTransaction(
    target: UseTarget,
    transactionId: string,
    /** The debt box as shown, or undefined when none was (sent then as absent). */
    recordDebt: boolean | undefined,
    close: () => void,
    /** The box was ticked past "already logged": a second payment, on purpose (0.8.2). */
    secondDebtPayment = false,
  ): Promise<void> {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      // An unpaid occurrence is marked paid by the transaction through its own `PUT` (Mark paid).
      // Recording a payment on its debt, or filling an occurrence already paid with no transaction,
      // is the hand attach's: the same server code, with the options the `PUT` does not carry.
      const viaMarkPaid = target.occurrence.status === 'DUE';
      // The debt box, when the sheet showed it, is sent either way (0.8.2).
      const offered = recordDebt !== undefined;
      // What the server did on the loan, never the box as it was sent (0.8.2): an older server
      // that says nothing is read as nothing recorded.
      let debtRecorded = false;
      let skipped: string | null | undefined = null;
      if (viaMarkPaid) {
        const marked = await firstValueFrom(
          this.bills.record(
            target.bill.id,
            target.occurrence.dueDate,
            buildLinkRecord(transactionId, new Date(), recordDebt, secondDebtPayment),
          ),
        );
        debtRecorded = marked?.debtPaymentRecorded === true;
        skipped = marked?.debtPaymentSkipped;
      } else {
        const linked = await firstValueFrom(
          this.planLinks.attach(transactionId, {
            billId: target.bill.id,
            dueDate: target.occurrence.dueDate,
            ...(offered ? { recordDebtPayment: recordDebt } : {}),
            ...(offered && recordDebt && secondDebtPayment ? { secondDebtPayment: true } : {}),
          }),
        );
        debtRecorded = linked.debtPaymentRecorded;
        skipped = linked.debtPaymentSkipped;
      }
      close();
      this.notice.set(
        debtRecorded
          ? 'planLink.doneBillDebt'
          : skipped === 'ALREADY_LOGGED'
            ? 'planLink.doneBillAlreadyLogged'
            : skipped === 'ASKED'
              ? 'planLink.doneBillAsked'
              : 'bills.useTransactionDone',
      );
      await this.reload();
      await this.refreshDebts(debtRecorded);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  // -------------------------------------------------------------------------------- the income

  protected openAddIncome(): void {
    this.resetDialogState();
    this.incomeDialog.set({ source: null });
  }

  protected openEditIncome(source: IncomeSource): void {
    this.resetDialogState();
    this.incomeDialog.set({ source });
  }

  protected closeIncomeDialog(): void {
    this.incomeDialog.set(null);
    this.resetDialogState();
  }

  protected async submitIncome(form: IncomeFormValue): Promise<void> {
    const target = this.incomeDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      if (target.source === null) {
        await firstValueFrom(this.income.create(buildIncomeCreate(form)));
        this.notice.set('bills.income.created');
      } else {
        const patch = buildIncomePatch(target.source, form, this.today());
        if (patchIsEmpty(patch)) {
          this.closeIncomeDialog();
          return;
        }
        await firstValueFrom(this.income.update(target.source.id, patch));
        this.notice.set('bills.income.updated');
      }
      this.incomeDialog.set(null);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /** "Received": asks what arrived, pre-filled with the plan figure (ADR-0044). */
  protected openReceive(source: IncomeSource, paycheck: Paycheck): void {
    this.resetDialogState();
    this.depositsSequence++;
    this.deposits.set([]);
    this.depositsLoading.set(false);
    this.paycheckDialog.set({ source, paycheck });
  }

  protected closeReceive(): void {
    this.depositsSequence++;
    this.paycheckDialog.set(null);
    this.resetDialogState();
  }

  protected readonly deposits = signal<readonly TransactionCandidate[]>([]);
  protected readonly depositsLoading = signal(false);
  /**
   * Bumped as the dialog opens and closes. A list that answers after the dialog moved to another
   * paycheck is dropped: its suggested deposit is not this paycheck's, and would be one tap away.
   */
  private depositsSequence = 0;

  /** Money in near the pay date that nothing owns, for "Use a deposit already recorded" (#115). */
  protected async loadDeposits(): Promise<void> {
    const target = this.paycheckDialog();
    if (!target) {
      return;
    }
    const sequence = this.depositsSequence;
    this.depositsLoading.set(true);
    try {
      const found = await firstValueFrom(
        this.planLinks.deposits(target.paycheck, target.source.accountId),
      );
      if (sequence === this.depositsSequence) {
        this.deposits.set(found);
      }
    } catch (thrown) {
      if (sequence === this.depositsSequence) {
        this.dialogError.set(asApiError(thrown));
      }
    } finally {
      if (sequence === this.depositsSequence) {
        this.depositsLoading.set(false);
      }
    }
  }

  protected async submitReceive(submission: PaycheckSubmission): Promise<void> {
    const target = this.paycheckDialog();
    if (!target) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(
        this.income.receive(target.source.id, target.paycheck.payDate, receiveRequest(submission)),
      );
      this.notice.set('bills.income.receivedDone');
      this.paycheckDialog.set(null);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /**
   * *Change the planned amount*: one paycheck's plan figure, opened on that date's planned amount
   * (not the source's usual one) and saved as pay from that pay date (ADR-0044): a pay change set
   * for a later date is replaced, as the hint says. Moves no money. An unchanged amount sends
   * nothing.
   */
  protected openPlanned(source: IncomeSource, paycheck: Paycheck): void {
    this.resetDialogState();
    this.planDialog.set({ source, paycheck });
  }

  protected closePlanned(): void {
    this.planDialog.set(null);
    this.resetDialogState();
  }

  protected async submitPlanned(amount: string): Promise<void> {
    const target = this.planDialog();
    if (!target) {
      return;
    }
    if (sameAmount(amount, target.paycheck.plannedAmount)) {
      this.closePlanned();
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(
        // No payKind: the amount alone, so the server refuses to replace hourly pay set for a
        // later date (income-pay-kind-required) instead of turning it fixed.
        this.income.update(target.source.id, {
          version: target.source.version,
          amount,
          effectiveFrom: target.paycheck.payDate,
        }),
      );
      this.notice.set('bills.income.plannedChanged');
      this.planDialog.set(null);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  /** Undo is reversible by tapping Received again, so it is not asked about first. */
  protected undoPaycheck(source: IncomeSource, paycheck: Paycheck): void {
    void this.run(
      paycheckId(paycheck),
      source.name,
      () => this.income.undo(source.id, paycheck.payDate),
      'bills.income.undone',
    );
  }

  protected closeRetire(): void {
    this.retireDialog.set(null);
    this.resetDialogState();
  }

  /** Retiring keeps the paychecks on or before the end date. */
  protected async submitRetire(endDate: string): Promise<void> {
    const source = this.retireDialog();
    if (!source) {
      return;
    }
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      await firstValueFrom(
        this.income.update(source.id, { version: source.version, active: false, endDate }),
      );
      this.notice.set('bills.income.retired');
      this.retireDialog.set(null);
      await this.reload();
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  // ------------------------------------------------------------------- asking before destroying

  protected askToRetireBill(bill: Bill): void {
    this.pending.set({ kind: 'retireBill', bill });
  }

  protected askToDeleteBill(bill: Bill): void {
    this.pending.set({ kind: 'deleteBill', bill });
  }

  protected askToForget(bill: Bill, occurrence: BillOccurrence): void {
    this.pending.set({ kind: 'forget', bill, occurrence });
  }

  protected askToRetireIncome(source: IncomeSource): void {
    this.resetDialogState();
    this.retireDialog.set(source);
  }

  protected askToDeleteIncome(source: IncomeSource): void {
    this.pending.set({ kind: 'deleteIncome', source });
  }

  protected cancelPending(): void {
    this.pending.set(null);
  }

  protected async confirmPending(): Promise<void> {
    const action = this.pending();
    if (!action) {
      return;
    }
    this.pending.set(null);
    switch (action.kind) {
      case 'retireBill':
        await this.run(
          action.bill.id,
          action.bill.name,
          () => this.bills.update(action.bill.id, { version: action.bill.version, active: false }),
          'bills.retired',
        );
        break;
      case 'deleteBill':
        await this.run(
          action.bill.id,
          action.bill.name,
          () => this.bills.remove(action.bill.id),
          'bills.deleted',
        );
        break;
      case 'forget':
        await this.run(
          occurrenceId(action.occurrence),
          action.bill.name,
          () => this.bills.forget(action.bill.id, action.occurrence.dueDate),
          'bills.forgotten',
        );
        break;
      case 'removeTerms':
        await this.removeBillTerms(action.bill, action.termsId);
        break;
      case 'deleteIncome':
        await this.run(
          action.source.id,
          action.source.name,
          () => this.income.remove(action.source.id),
          'bills.income.deleted',
        );
        break;
    }
  }

  protected async restoreBill(bill: Bill): Promise<void> {
    await this.run(
      bill.id,
      bill.name,
      () => this.bills.update(bill.id, { version: bill.version, active: true }),
      'bills.restored',
    );
  }

  protected async restoreIncome(source: IncomeSource): Promise<void> {
    await this.run(
      source.id,
      source.name,
      () => this.income.update(source.id, { version: source.version, active: true }),
      'bills.income.restored',
    );
  }

  /**
   * Runs one row-level request, keeping the failure beside the thing it was about.
   *
   * A refused write must not empty the screen: the state is reloaded only on success, and on
   * failure the page is exactly as it was with an explanation naming the bill.
   */
  private async run(
    id: string,
    subject: string,
    request: () => Observable<unknown>,
    said: MessageKey,
  ): Promise<void> {
    this.busyId.set(id);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(request());
      this.notice.set(said);
      await this.reload();
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
      this.actionErrorSubject.set(subject);
    } finally {
      this.busyId.set(null);
    }
  }

  /** Hides a tip for the household. It moves no money; the page re-reads, so it is gone. */
  protected dismissTip(key: string): void {
    void this.run(
      key,
      this.i18n.t('advice.tips.heading'),
      () => this.adviceService.dismiss(key),
      'advice.tips.dismissed',
    );
  }

  /**
   * Removes a mapping a weekly check-in remembered. Nothing recorded is undone: the bill's paid
   * occurrences stay paid, and the next check-in simply asks about that charge again.
   */
  protected unmap(bill: Bill, ruleId: string): void {
    void this.run(
      ruleId,
      bill.name,
      () => this.checkIns.removeChargeRule(ruleId),
      'checkIn.mapping.removed',
    );
  }

  // ------------------------------------------------------------------------------ what to show

  /** A schedule in words — "Every other Wednesday, from 5 August 2026". */
  protected said(schedule: Schedule): string {
    return scheduleSaid(schedule, this.i18n, this.today());
  }

  /** Whether a figure the server sent is negative. Read from its sign, never from a parse. */
  protected readonly negative = isNegative;

  /** Which note a short month gets: the plan fit, and spending past it caused the shortfall. */
  protected readonly overspent = overspendCausedShortfall;

  /** The id a row's in-flight state is keyed on. An occurrence has no id, so its date serves. */
  protected readonly rowId = occurrenceId;

  protected readonly paycheckRowId = paycheckId;

  /** Hours as the server sent them, without trailing zeros: "37.50" reads as "37.5". */
  protected hours(value: string | null): string {
    return value === null ? '' : trimAmount(value);
  }

  /** A received paycheck shows its plan too only when they differ, as a paid bill does. */
  protected receivedDiffers(paycheck: Paycheck): boolean {
    return (
      paycheck.receivedAmount !== null &&
      !sameAmount(paycheck.receivedAmount, paycheck.plannedAmount)
    );
  }

  /**
   * Which sentence an occurrence's figures get.
   *
   * A payment that surprised shows **both** numbers, because the difference is the useful one. A
   * payment that did not is one figure: repeating it would make every row look like a discrepancy.
   */
  /**
   * Whether to print the budgeted figure as well as the paid one.
   *
   * <b>Only when they differ.</b> The difference is the useful number (ADR-0025); printing
   * "Budgeted $40.00  Paid $40.00" on every settled row says nothing twice, and a weekly bill
   * would say it four times a month. When they agree there is one figure to report, so there is
   * one figure.
   */
  protected showsBothFigures(occurrence: BillOccurrence): boolean {
    return (
      occurrence.status === 'PAID' &&
      occurrence.actualAmount !== null &&
      !sameAmount(occurrence.actualAmount, occurrence.expectedAmount)
    );
  }

  /** What the single figure is: what was really paid, when that is known. */
  protected theFigure(occurrence: BillOccurrence): string {
    return occurrence.status === 'PAID' && occurrence.actualAmount !== null
      ? occurrence.actualAmount
      : occurrence.expectedAmount;
  }

  /** An ended bill with nothing left in the month: listed under Ended bills (#85). */
  private static endedAndGone(bill: Bill): boolean {
    return bill.ended === true && bill.occurrences.length === 0;
  }

  /** Two keys rather than "1 arrivals": the catalogue has no plural machinery. */
  protected arrivalsKey(source: IncomeSource): MessageKey {
    return source.dates.length === 1 ? 'bills.income.arrivalsOne' : 'bills.income.arrivals';
  }

  /** Same reason, for the Owed card's count. */
  protected debtCountKey(summary: PeriodSummary): MessageKey {
    return summary.debtCount === 1 ? 'bills.owed.countOne' : 'bills.owed.count';
  }

  private resetDialogState(): void {
    this.markPaidSequence++;
    this.dialogBusy.set(false);
    this.dialogError.set(null);
    this.notice.set(null);
    this.actionError.set(null);
    this.actionErrorSubject.set(null);
  }
}

/** A paycheck is identified by its source and pay date, as an occurrence is (ADR-0044). */
function paycheckId(paycheck: Paycheck): string {
  return `${paycheck.incomeSourceId}:${paycheck.payDate}`;
}

/** An occurrence is identified by its bill and its due date — it usually has no row at all. */
function occurrenceId(occurrence: BillOccurrence): string {
  return `${occurrence.billId}:${occurrence.dueDate}`;
}

/**
 * Whether *Link it* may offer a row (#212, D9): money in, and taken by nothing else. A transfer's
 * arriving leg qualifies; spending never does, so a purchase cannot hide in a bill's savings. A row
 * of zero is not money in either, so it is never offered (as on the phone).
 */
function linkableIntoSavings(row: Transaction): boolean {
  return (
    compareAmounts(row.amount, '0') === 1 &&
    !row.goal &&
    !row.savedFor &&
    !row.bill &&
    !row.income &&
    !row.envelope &&
    !row.debtPayment &&
    !row.investment &&
    row.balanceCorrection !== true
  );
}
