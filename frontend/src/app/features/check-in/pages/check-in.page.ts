import { debtBoxTicked } from '../../../core/debt-box';
import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent, ChipTone } from '../../../shared/components/chip.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { InboxItemComponent } from '../../../shared/components/inbox-item.component';
import { MascotNoteComponent } from '../../../shared/components/mascot-note.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { PayLinkComponent } from '../../../shared/components/pay-link.component';
import { Answered, BankQuestionListComponent } from '../../bank/components/question-list.component';
import { BankQuestionsStore } from '../../bank/data/bank-questions.store';
import {
  BillAnswer,
  CardExtraAnswer,
  BillQuestionListComponent,
} from '../../bills/components/bill-question-list.component';
import { BillMatchesStore } from '../../bills/data/bill-matches.store';
import { BankPairInboxComponent } from '../../bank/components/pair-inbox.component';
import { CardPaymentNoticeComponent } from '../../accounts/components/card-payment-notice.component';
import { BillAnswerNoticeComponent } from '../../bills/components/answer-notice.component';
import { PayACardSheetComponent } from '../../accounts/pages/pay-a-card-sheet.component';
import {
  PaycheckDialogComponent,
  PaycheckSubmission,
  receiveRequest,
} from '../../bills/components/paycheck-dialog.component';
import { Paycheck } from '../../bills/data/bills.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Account } from '../../accounts/data/account.models';
import { GoalsService } from '../../goals/data/goals.service';
import { LastAccountService } from '../../../core/last-account.service';
import { PlanLinkService } from '../../transactions/data/plan-link.service';
import { TransactionCandidate } from '../../transactions/data/plan-link.models';
import { BillsService } from '../../bills/data/bills.service';
import { IncomeService } from '../../bills/data/income.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { Category } from '../../categories/data/category.models';
import {
  AnswerBody,
  AnswerChoice,
  BillChoice,
  CardDue,
  Choice,
  IncomeLine,
  Item,
  Money,
  OccurrenceLine,
  StaleItem,
  Step,
  Week,
} from '../data/check-in.models';
import { CheckInService, WEEK_PATTERN } from '../data/check-in.service';
import {
  CategoryChip,
  Formatters,
  Said,
  accountSaid,
  answeredBy,
  categoryChips,
  choiceEffect,
  choiceLabel,
  chosenCategory,
  dueNextWeekSaid,
  incomeSaid,
  isNegative,
  isPositive,
  itemReason,
  magnitude,
  nextStepKey,
  nextWeekFigure,
  nothingToAsk,
  occurrenceStatus,
  prepaidSaid,
  progress,
  replacesRule,
  shownSteps,
  spentSaid,
  staleItems,
  staleSaid,
  doneWell,
  stepHeading,
  stepNameKey,
  stepStatus,
  stepperSaid,
  streakSaid,
  summary,
  surplusSaid,
  weekNumber,
  withVersion,
} from '../data/check-in-text';

const CHOICE_NAME: Readonly<Record<AnswerChoice, MessageKey>> = {
  MARK_PAID: 'checkIn.choiceName.MARK_PAID',
  SKIP: 'checkIn.choiceName.SKIP',
  PREPAID: 'checkIn.choiceName.PREPAID',
  CATEGORY: 'checkIn.choiceName.CATEGORY',
  ATTACH: 'checkIn.choiceName.ATTACH',
  NOT_A_BILL: 'checkIn.choiceName.NOT_A_BILL',
  LEAVE: 'checkIn.choiceName.LEAVE',
  DEBT: 'checkIn.choiceName.DEBT',
  GOAL: 'checkIn.choiceName.GOAL',
  ROLL_OVER: 'checkIn.choiceName.ROLL_OVER',
};

/** A category as the picker offers it: active only, labelled with its parent. */
interface CategoryOption {
  readonly id: string;
  readonly label: Said;
}

/** What "Different bill" has chosen so far, per item, before it is sent. */
interface BillPick {
  readonly billId: string;
  readonly dueDate: string;
  readonly remember: boolean;
}

/**
 * `/check-in` and `/check-in/2026-W34` — the weekly check-in (`weekly-check-in.md`, UI).
 *
 * - **One page on a wide screen, one step per screen on a phone.** Both are this template: the
 *   sections are always in the DOM in the same order with the same fields, and the stylesheet shows
 *   only the current one below 40rem, with the stepper and a footer naming the next step. The
 *   numbers cannot differ between viewports because there is only one copy of them.
 * - **Every answer saves as it is given**, one request each, and the server answers with the whole
 *   week. The figure at the bottom is replaced from that answer, never computed here, and sits in an
 *   `aria-live` region so a change is announced.
 * - **Nothing financial is kept in the browser.** The only state here is which screen is showing
 *   and what a half-made "Different bill" choice holds.
 * - **A `VIEWER` sees every item, answer and figure and no control**, and the server refuses the
 *   writes regardless.
 * - **A stale refusal re-reads and marks each item with its reason.** Nothing still valid is
 *   cleared.
 */
@Component({
  selector: 'app-check-in-page',
  imports: [
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ErrorAlertComponent,
    InboxItemComponent,
    AvatarComponent,
    ChipComponent,
    IconComponent,
    MascotNoteComponent,
    NoHouseholdComponent,
    ConfirmDialogComponent,
    PaycheckDialogComponent,
    PayLinkComponent,
    PayACardSheetComponent,
    CardPaymentNoticeComponent,
    BillAnswerNoticeComponent,
    BankPairInboxComponent,
    BankQuestionListComponent,
    BillQuestionListComponent,
    NgTemplateOutlet,
  ],
  providers: [BankQuestionsStore, BillMatchesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './check-in.page.html',
  styleUrl: './check-in.page.css',
})
export class CheckInPage {
  private readonly service = inject(CheckInService);
  /** The bank's "Same one?" questions (bank-connections.md, rule 25): outside the draft. */
  protected readonly bank = inject(BankQuestionsStore);
  /** Bills a statement name matched but could not mark paid (#163): the same Needs you list. */
  protected readonly billMatches = inject(BillMatchesStore);
  private readonly categoriesService = inject(CategoriesService);
  private readonly income = inject(IncomeService);
  private readonly billsService = inject(BillsService);
  private readonly accountsService = inject(AccountsService);
  private readonly goalsService = inject(GoalsService);
  private readonly planLinks = inject(PlanLinkService);
  private readonly lastAccount = inject(LastAccountService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly noHousehold = signal(false);

  protected readonly week = signal<Week | null>(null);
  private readonly categories = signal<readonly Category[]>([]);
  /** For the surplus's "From" picker (#88, #89). Read after the week, and only to offer a choice. */
  private readonly accounts = signal<readonly Account[]>([]);
  /**
   * Ids of the one-time bills and income sources in this week, for the "One time" marker (#104).
   * The week's lines do not carry a schedule, so it is read from the month's lists, best effort:
   * a failed read leaves the marker out and the line is still shown.
   */
  private readonly oneTimeIds = signal<ReadonlySet<string>>(new Set());
  private readonly goalAccounts = signal<ReadonlyMap<string, string | null>>(new Map());

  /** The item being saved, or `finish` / `start` / `discard`. One write at a time. */
  protected readonly busy = signal<string | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly notice = signal<Said | null>(null);
  protected readonly stale = signal<readonly StaleItem[]>([]);
  /** Another week's unfinished draft, from `409 check-in-draft-open`. */
  protected readonly draftOpen = signal<string | null>(null);
  protected readonly confirmingDiscard = signal(false);
  /** The paycheck the "Mark received" dialog is about, with its source's name. */
  protected readonly receiving = signal<{ name: string; paycheck: Paycheck } | null>(null);
  protected readonly receiveError = signal<ApiError | null>(null);
  /** The source's own account (not the matched hint's), so the dialog can offer the deposit. */
  protected readonly receiveAccount = signal<string | null>(null);
  protected readonly receiveAccountId = signal<string | null>(null);
  protected readonly receiveLinked = computed(() =>
    this.accounts().some((account) => account.id === this.receiveAccountId() && !!account.bank),
  );
  /** Money in near the pay date that nothing owns, for "Use a deposit already recorded" (#115). */
  protected readonly deposits = signal<readonly TransactionCandidate[]>([]);
  protected readonly depositsLoading = signal(false);

  /**
   * Cards the person said *Not yet* to, for as long as this page is open. Nothing is stored: the
   * question comes back next week if it still applies (docs/features/money-flow.md, "Pay a card").
   */
  private readonly notYet = signal<ReadonlySet<string>>(new Set());
  /** The card **Pay it now** opened the Pay a card sheet for. */
  protected readonly payingCard = signal<string | null>(null);
  protected readonly cardNotice = signal<readonly string[]>([]);

  /** *"Did you pay Citi?"*: the Bills step's cards, less those dismissed. */
  protected readonly cardQuestions = computed<readonly CardDue[]>(() => {
    const bills = this.week()?.steps.find((step) => step.step === 'BILLS');
    const dismissed = this.notYet();
    return (bills?.cardsDue ?? []).filter((due) => !dismissed.has(due.accountId));
  });

  /** Which step a phone shows. A desktop shows them all and ignores it. */
  protected readonly screen = signal(0);
  protected readonly picks = signal<Readonly<Record<string, BillPick>>>({});
  /** The debt-plan prompt's tick, per item, before the answer it belongs to is given. */
  private readonly prompts = signal<Readonly<Record<string, boolean>>>({});
  /** Rows whose **Other…** picker is open. */
  private readonly others = signal<ReadonlySet<string>>(new Set());
  /** *Remember these shops next time*, once flipped here; until then read from the answers. */
  private readonly rememberChoice = signal<boolean | null>(null);

  /** The week the route asked for, or `null` for "the current one". */
  private requested: string | null = null;

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  protected readonly steps = computed<readonly Step[]>(() => {
    const week = this.week();
    return week ? shownSteps(week) : [];
  });

  /** The questions sit in step 1 when the week shows it, and on their own otherwise. */
  protected readonly bankInStep = computed(
    () => this.status() !== 'COMPLETED' && this.steps().some((step) => step.step === 'WHATS_NEW'),
  );
  protected readonly bankShown = computed(
    () =>
      this.bank.needsYou() > 0 ||
      this.billMatches.asksTotal() > 0 ||
      this.billMatches.answerError() !== null ||
      this.billMatches.notice() !== null ||
      this.bank.notice() !== null ||
      this.bank.answerError() !== null ||
      this.bank.loadError() !== null,
  );

  protected readonly status = computed(() => this.week()?.status ?? 'NOT_STARTED');
  protected readonly editable = computed(() => this.canWrite() && this.status() === 'DRAFT');
  protected readonly number = computed(() => weekNumber(this.week()?.week ?? ''));
  protected readonly progress = computed(() => {
    const week = this.week();
    return week ? progress(week) : { answered: 0, shown: 0 };
  });

  protected readonly stepperLine = computed<Said>(
    () =>
      stepperSaid(
        this.steps(),
        Math.min(this.screen(), this.steps().length - 1),
        this.formatters,
      ) ?? {
        key: 'checkIn.stepsLabel',
      },
  );

  /** Nothing asked anywhere, the bank's and the bills' questions included. */
  protected readonly nothingToDo = computed(
    () =>
      this.status() !== 'COMPLETED' &&
      nothingToAsk(this.steps(), this.bank.needsYou() + this.billMatches.asksTotal()),
  );

  /** *"$63.00 under your weekly figure."*, from step 4's figures, shown under step 2's spending. */
  protected readonly surplusLine = computed(() =>
    surplusSaid(
      this.steps().find((step) => step.step === 'NEXT_WEEK')?.figures ?? null,
      this.formatters,
    ),
  );

  protected readonly staleByKey = computed(() => {
    const byKey = new Map<string, string>();
    for (const item of this.stale()) {
      if (item.itemKey !== null && !byKey.has(item.itemKey)) {
        byKey.set(item.itemKey, item.reason);
      }
    }
    return byKey;
  });

  /** Reasons no single item carries, such as `basis-changed`. */
  protected readonly staleGeneral = computed(() => {
    const reasons = new Set<string>();
    for (const item of this.stale()) {
      if (item.itemKey === null) {
        reasons.add(item.reason);
      }
    }
    return [...reasons];
  });

  protected readonly categoryOptions = computed<readonly CategoryOption[]>(() =>
    this.categories()
      .filter((category) => !category.archived)
      .map((category): CategoryOption => ({
        id: category.id,
        label: category.parentName
          ? {
              key: 'checkIn.categorize.categoryPath',
              params: { parent: category.parentName, name: category.name },
            }
          : { key: 'checkIn.accountNoDigits', params: { name: category.name } },
      })),
  );

  /** On when every row filed so far is remembered, or as last flipped on this page. */
  protected readonly rememberShops = computed(() => {
    const chosen = this.rememberChoice();
    if (chosen !== null) {
      return chosen;
    }
    const filed = this.filedRows();
    return filed.length > 0 && filed.every((item) => item.answer?.remember === true);
  });

  /** Step 2's rows filed with a category, whose shop can be remembered. */
  private filedRows(): Item[] {
    const step = this.steps().find((candidate) => candidate.step === 'CATEGORIZE');
    return (step?.items ?? []).filter(
      (item) => item.payeeName !== null && item.answer?.choice === 'CATEGORY',
    );
  }

  protected readonly summaryLines = computed(() => {
    const week = this.week();
    return week && week.status === 'COMPLETED' ? summary(week, this.formatters) : [];
  });

  protected readonly formatters: Formatters = {
    money: (money: Money) => this.i18n.formatMoney(money.amount, money.currency),
    date: (iso: string) => this.i18n.formatDate(iso),
    month: (period: string) => this.i18n.formatMonth(period),
    list: (parts: readonly string[]) => {
      try {
        return new Intl.ListFormat(this.i18n.locale(), { type: 'conjunction' }).format(parts);
      } catch {
        return parts.join(', ');
      }
    },
    t: (key: MessageKey, params?: MessageParams) => this.i18n.t(key, params),
  };

  constructor() {
    inject(ActivatedRoute)
      .paramMap.pipe(takeUntilDestroyed(inject(DestroyRef)))
      .subscribe((params) => {
        this.requested = params.get('week');
        this.screen.set(0);
        this.rememberChoice.set(null);
        this.stale.set([]);
        this.notice.set(null);
        this.draftOpen.set(null);
        void this.load();
      });
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    try {
      if (this.requested !== null && !WEEK_PATTERN.test(this.requested)) {
        // Never sent: a path segment that is not a week is not worth a request to refuse.
        throw new ApiError(404, 'not-found');
      }
      const [week, categories] = await Promise.all([
        this.read(),
        firstValueFrom(this.categoriesService.list(false)),
      ]);
      this.week.set(week);
      this.categories.set(categories.content);
      this.noHousehold.set(false);
      void this.loadSurplusSources();
      void this.loadOneTime(week);
      void this.bank.load();
      void this.billMatches.load();
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 403 && error.code !== 'read-only-role') {
        this.noHousehold.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  /**
   * The accounts and goals the surplus's "From" picker needs. Best effort and never awaited by the
   * page: a convenience that failed leaves the picker out, and the surplus is still allocated.
   */
  private async loadSurplusSources(): Promise<void> {
    if (!this.canWrite()) {
      return;
    }
    try {
      const [accounts, goals] = await Promise.all([
        firstValueFrom(this.accountsService.list(false)),
        firstValueFrom(this.goalsService.list(false, 0, 200)),
      ]);
      this.accounts.set(accounts.content);
      this.goalAccounts.set(new Map(goals.content.map((goal) => [goal.id, goal.accountId])));
    } catch {
      this.accounts.set([]);
      this.goalAccounts.set(new Map());
    }
  }

  private async loadOneTime(week: Week): Promise<void> {
    const months = new Set<string>();
    for (const step of week.steps) {
      for (const line of step.income ?? []) {
        months.add(line.expectedDate.slice(0, 7));
      }
      for (const line of step.bills ?? []) {
        months.add(line.dueDate.slice(0, 7));
      }
    }
    try {
      const ids = new Set<string>();
      for (const period of months) {
        const [income, bills] = await Promise.all([
          firstValueFrom(this.income.list(period, false)),
          firstValueFrom(this.billsService.list(period, false)),
        ]);
        for (const source of income.content) {
          if (source.schedule.kind === 'ONE_TIME') {
            ids.add(source.id);
          }
        }
        for (const bill of bills.content) {
          if (bill.schedule.kind === 'ONE_TIME') {
            ids.add(bill.id);
          }
        }
      }
      this.oneTimeIds.set(ids);
    } catch {
      this.oneTimeIds.set(new Set());
    }
  }

  /** Whether a bill or income source is a one-time item, once the lists have been read. */
  protected isOneTime(id: string): boolean {
    return this.oneTimeIds().has(id);
  }

  private read(): Promise<Week> {
    return firstValueFrom(
      this.requested === null ? this.service.current() : this.service.get(this.requested),
    );
  }

  /** An answer writes at once, so the server's counts are read again after it. */
  protected async answerBank(answered: Answered): Promise<void> {
    await this.bank.answer(answered.question, answered.answer);
    await this.reread();
  }

  /** Mark paid or Not this bill: at once, outside the draft, like the bank's questions. */
  protected async answerBill(answered: BillAnswer): Promise<void> {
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
    await this.reread();
  }

  /** "Count the extra?" about a card payment (#172): at once, outside the draft. */
  protected async answerCardExtra(answered: CardExtraAnswer): Promise<void> {
    await this.billMatches.countCardExtra(answered.ask, answered.count);
    await this.reread();
  }

  protected dismissCard(due: CardDue): void {
    this.notYet.update((set) => new Set([...set, due.accountId]));
  }

  protected openPayCard(due: CardDue): void {
    this.cardNotice.set([]);
    this.payingCard.set(due.accountId);
  }

  protected closePayCard(): void {
    this.payingCard.set(null);
  }

  protected async cardPaid(lines: readonly string[]): Promise<void> {
    this.payingCard.set(null);
    this.cardNotice.set(lines);
    // The card drops out of the question, and a bill it paid out of what is still to pay.
    await this.reread();
  }

  private async reread(): Promise<void> {
    try {
      this.week.set(await this.read());
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    }
  }

  // ------------------------------------------------------------------------------- writes

  protected async start(): Promise<void> {
    const week = this.week();
    if (!week || !this.canWrite()) {
      return;
    }
    this.begin('start');
    try {
      this.week.set(await firstValueFrom(this.service.start(week.week)));
    } catch (thrown) {
      const error = asApiError(thrown);
      const open = error.params['week'];
      if (
        error.code === 'check-in-draft-open' &&
        typeof open === 'string' &&
        WEEK_PATTERN.test(open)
      ) {
        this.draftOpen.set(open);
      } else {
        this.actionError.set(error);
      }
    } finally {
      this.busy.set(null);
    }
  }

  /** Discards the other week's draft that is blocking this one, then starts this one. */
  protected async discardOpenDraft(): Promise<void> {
    const open = this.draftOpen();
    if (open === null || !this.canWrite()) {
      return;
    }
    this.begin('discard');
    try {
      await firstValueFrom(this.service.discard(open));
      this.draftOpen.set(null);
      this.notice.set({ key: 'checkIn.discarded' });
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.busy.set(null);
    }
  }

  protected askToDiscard(): void {
    this.confirmingDiscard.set(true);
  }

  protected cancelDiscard(): void {
    this.confirmingDiscard.set(false);
  }

  protected async discard(): Promise<void> {
    const week = this.week();
    if (!week || !this.canWrite()) {
      return;
    }
    this.begin('discard');
    try {
      await firstValueFrom(this.service.discard(week.week));
      this.confirmingDiscard.set(false);
      this.notice.set({ key: 'checkIn.discarded' });
      this.stale.set([]);
      this.screen.set(0);
      await this.reread();
    } catch (thrown) {
      this.confirmingDiscard.set(false);
      this.actionError.set(asApiError(thrown));
    } finally {
      this.busy.set(null);
    }
  }

  protected async answer(item: Item, body: AnswerBody): Promise<void> {
    const week = this.week();
    if (!week || !this.editable()) {
      return;
    }
    this.begin(item.itemKey);
    try {
      this.week.set(
        await firstValueFrom(this.service.answer(week.week, item.itemKey, withVersion(item, body))),
      );
      this.forget(item.itemKey);
    } catch (thrown) {
      await this.refused(asApiError(thrown));
    } finally {
      this.busy.set(null);
    }
  }

  protected async clear(item: Item): Promise<void> {
    const week = this.week();
    if (!week || !this.editable() || item.answer === null) {
      return;
    }
    this.begin(item.itemKey);
    try {
      await firstValueFrom(this.service.clearAnswer(week.week, item.itemKey));
      this.forget(item.itemKey);
      await this.reread();
    } catch (thrown) {
      await this.refused(asApiError(thrown));
    } finally {
      this.busy.set(null);
    }
  }

  protected async finish(): Promise<void> {
    const week = this.week();
    if (!week || !this.editable() || week.version === null || week.basis === null) {
      return;
    }
    this.begin('finish');
    try {
      this.week.set(
        await firstValueFrom(this.service.complete(week.week, week.version, week.basis)),
      );
      this.stale.set([]);
      this.screen.set(0);
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.code === 'check-in-stale') {
        this.stale.set(staleItems(error));
        await this.reread();
        this.showFirstStale();
      } else {
        await this.refused(error);
      }
    } finally {
      this.busy.set(null);
    }
  }

  /**
   * Bills & Income's "Received", offered on a paycheck not yet received (ADR-0044). It writes at
   * once, outside the draft, and the week is re-read for the figures it moves.
   */
  protected async openReceive(line: IncomeLine): Promise<void> {
    const sequence = ++this.receiveSequence;
    this.receiveError.set(null);
    this.deposits.set([]);
    this.depositsLoading.set(false);
    const account = await this.sourceAccount(line);
    if (sequence !== this.receiveSequence) {
      return;
    }
    this.receiveAccount.set(account?.name ?? null);
    this.receiveAccountId.set(account?.id ?? null);
    this.receiving.set({
      name: line.name,
      paycheck: {
        incomeSourceId: line.incomeSourceId,
        payDate: line.expectedDate,
        plannedAmount: line.expected.amount,
        receivedAmount: null,
        currency: line.expected.currency,
        transactionId: null,
        received: false,
      },
    });
  }

  protected closeReceive(): void {
    this.receiveSequence++;
    this.receiving.set(null);
  }

  /**
   * Bumped as the dialog opens and closes. An answer that lands after the dialog moved to another
   * paycheck is dropped: its suggested deposit is not this paycheck's, and would be one tap away.
   */
  private receiveSequence = 0;

  /**
   * The income source's account name, or null when it has none or cannot be read. The line's own
   * account is the deposit it was matched to, which is not the source's. Null means the dialog
   * offers no deposit and the request leaves `recordDeposit` out, as before.
   */
  private async sourceAccount(
    line: IncomeLine,
  ): Promise<{ id: string | null; name: string } | null> {
    try {
      const source = await firstValueFrom(
        this.income.get(line.incomeSourceId, line.expectedDate.slice(0, 7)),
      );
      return source.accountName === null
        ? null
        : { id: source.accountId ?? null, name: source.accountName };
    } catch {
      return null;
    }
  }

  protected async loadDeposits(): Promise<void> {
    const target = this.receiving();
    if (!target) {
      return;
    }
    const sequence = this.receiveSequence;
    this.depositsLoading.set(true);
    try {
      const found = await firstValueFrom(
        this.planLinks.deposits(target.paycheck, this.receiveAccountId()),
      );
      if (sequence === this.receiveSequence) {
        this.deposits.set(found);
      }
    } catch (thrown) {
      if (sequence === this.receiveSequence) {
        this.receiveError.set(asApiError(thrown));
      }
    } finally {
      if (sequence === this.receiveSequence) {
        this.depositsLoading.set(false);
      }
    }
  }

  protected async submitReceive(submission: PaycheckSubmission): Promise<void> {
    const target = this.receiving();
    if (!target || !this.editable()) {
      return;
    }
    this.begin('receive');
    this.receiveError.set(null);
    try {
      await firstValueFrom(
        this.income.receive(
          target.paycheck.incomeSourceId,
          target.paycheck.payDate,
          receiveRequest(submission),
        ),
      );
      this.receiving.set(null);
      this.notice.set({ key: 'bills.income.receivedDone' });
      await this.reread();
    } catch (thrown) {
      this.receiveError.set(asApiError(thrown));
    } finally {
      this.busy.set(null);
    }
  }

  protected hasUnreceived(step: Step): boolean {
    return (step.income ?? []).some((line) => !line.received);
  }

  /**
   * A refusal that a re-read answers: someone else answered first, finished the week, or the draft
   * moved. Anything else is shown as it came.
   */
  private async refused(error: ApiError): Promise<void> {
    if (error.code === 'stale-version') {
      this.notice.set({ key: 'checkIn.answerConflict' });
      await this.reread();
    } else if (error.code === 'check-in-completed') {
      this.actionError.set(error);
      await this.reread();
    } else if (error.code === 'transaction-already-planned') {
      // Here it means another answer this week already names that charge, not a plan item.
      this.actionError.set(
        new ApiError(error.status, error.code, { ...error.params, reason: 'check-in' }),
      );
    } else if (error.code === 'validation-failed' && error.params['reason'] === 'pay-the-card') {
      // The account chosen is the card this bill pays.
      this.actionError.set(
        new ApiError(error.status, error.code, { ...error.params, reason: 'paid-from-the-card' }),
      );
    } else {
      this.actionError.set(error);
    }
  }

  private begin(what: string): void {
    this.busy.set(what);
    this.actionError.set(null);
    this.notice.set(null);
  }

  /** An answered item is no longer stale, and its half-made choices are spent. */
  private forget(itemKey: string): void {
    this.stale.update((items) => items.filter((item) => item.itemKey !== itemKey));
    this.picks.update((picks) =>
      Object.fromEntries(Object.entries(picks).filter(([key]) => key !== itemKey)),
    );
  }

  private showFirstStale(): void {
    const first = this.stale().find((item) => item.itemKey !== null)?.itemKey ?? null;
    const steps = this.steps();
    const index =
      first === null
        ? steps.length - 1
        : steps.findIndex((step) => step.items.some((item) => item.itemKey === first));
    this.screen.set(Math.max(0, index));
    if (first !== null) {
      queueMicrotask(() => document.getElementById(this.itemId(first))?.scrollIntoView?.());
    }
  }

  // --------------------------------------------------------------------- answering helpers

  protected prepaid(item: Item): void {
    void this.answer(item, { choice: 'PREPAID' });
  }

  protected leave(item: Item): void {
    void this.answer(item, { choice: 'LEAVE' });
  }

  protected skip(item: Item): void {
    void this.answer(item, { choice: 'SKIP' });
  }

  protected notABill(item: Item): void {
    void this.answer(item, { choice: 'NOT_A_BILL' });
  }

  // -------------------------------------------------------- Mark paid records or links (#115)

  /** The item whose "how was it paid?" panel is open, or `null`. */
  protected readonly markPaidFor = signal<string | null>(null);
  protected readonly markPaidAccountId = signal('');
  protected readonly markPaidRows = signal<readonly TransactionCandidate[]>([]);
  protected readonly markPaidRowsLoading = signal(false);
  protected readonly markPaidRowsFor = signal<string | null>(null);

  /** Open the choice: *Paid from* an account, or *Use a transaction already recorded*. */
  protected markPaid(item: Item): void {
    if (this.markPaidFor() === item.itemKey) {
      this.markPaidFor.set(null);
      return;
    }
    const choices = this.markPaidAccounts(item);
    const saved = item.answer?.paidFromAccountId ?? '';
    const remembered = this.lastAccount.pick('bill-payment', choices);
    this.markPaidAccountId.set(
      choices.some((account) => account.id === saved)
        ? saved
        : remembered !== ''
          ? remembered
          : choices.length === 1
            ? choices[0].id
            : '',
    );
    this.markPaidRows.set([]);
    this.markPaidRowsFor.set(null);
    this.markPaidFor.set(item.itemKey);
  }

  /** Open accounts in the bill's currency: where the payment could be recorded. */
  protected markPaidAccounts(item: Item): readonly Account[] {
    const currency = item.expected?.currency;
    return currency === undefined ? [] : this.surplusAccountsFor(currency);
  }

  protected pickMarkPaidAccount(accountId: string): void {
    this.markPaidAccountId.set(accountId);
  }

  protected async markPaidFrom(item: Item): Promise<void> {
    const accountId = this.markPaidAccountId();
    if (accountId === '') {
      return;
    }
    await this.answer(item, {
      choice: 'MARK_PAID',
      recordDebtPayment: this.prompted(item),
      paidFromAccountId: accountId,
      requireTransaction: true,
    });
    if (this.actionError() === null) {
      this.lastAccount.remember('bill-payment', accountId);
      this.markPaidFor.set(null);
    }
  }

  /** The charges near the due date that nothing owns, from the server's own bill-side list. */
  protected async showMarkPaidRows(item: Item): Promise<void> {
    if (item.billId === null || item.dueDate === null) {
      return;
    }
    this.markPaidRowsFor.set(item.itemKey);
    this.markPaidRowsLoading.set(true);
    try {
      const found = await firstValueFrom(
        this.planLinks.billTransactions(item.billId, item.dueDate),
      );
      this.markPaidRows.set(found.transactions);
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.markPaidRowsLoading.set(false);
    }
  }

  protected async markPaidWith(item: Item, transaction: TransactionCandidate): Promise<void> {
    await this.answer(item, {
      choice: 'MARK_PAID',
      recordDebtPayment: this.prompted(item),
      transactionId: transaction.id,
      requireTransaction: true,
    });
    if (this.actionError() === null) {
      this.markPaidFor.set(null);
    }
  }

  /** What the saved answer says: the account it comes from, or that a charge is linked. */
  protected markPaidSaid(item: Item): { key: MessageKey; params: MessageParams } | null {
    const answer = item.answer;
    if (answer?.choice !== 'MARK_PAID') {
      return null;
    }
    if (answer.paidFromAccountId) {
      const account =
        this.accounts().find((one) => one.id === answer.paidFromAccountId)?.name ?? '';
      return { key: 'checkIn.overdue.paidFrom', params: { account } };
    }
    if (answer.transactionId) {
      return { key: 'checkIn.overdue.usesTransaction', params: {} };
    }
    return null;
  }

  /**
   * The card's note, under its answers: what the primary answer moves, in the server's names. A
   * charge attached marks a bill paid and records no new money; *Mark paid* says the account the
   * answer names, or that the account is still to choose.
   */
  protected noteOf(item: Item): Said | null {
    switch (item.kind) {
      case 'UNUSUAL_CHARGE':
        return item.multiple !== null && item.billName !== null
          ? { key: 'checkIn.note.attach', params: { bill: item.billName } }
          : null;
      case 'OVERDUE_BILL':
        return this.markPaidSaid(item) ?? { key: 'checkIn.note.markPaid' };
      case 'BILL_CHARGE':
        return item.reason !== 'RULE_MATCH' && item.billName !== null
          ? { key: 'checkIn.note.attach', params: { bill: item.billName } }
          : null;
      default:
        return null;
    }
  }

  /** The card's title: the payee from the bank file (the card isolates it), else the bill. */
  protected cardTitleOf(item: Item): string {
    return item.payeeName ?? item.billName ?? '—';
  }

  /** The charge's size at the card's right, as the server sent it. */
  protected cardAmountOf(item: Item): string | null {
    const amount = this.chargeAmount(item);
    return amount ? this.formatters.money(amount) : null;
  }

  /** Paid on the positive chip, overdue on the negative, anything still due as a plain mark. */
  protected billTone(line: OccurrenceLine): ChipTone {
    if (line.status === 'PAID') {
      return 'positive';
    }
    return line.overdue ? 'negative' : 'brand';
  }

  protected noteId(item: Item): string {
    return this.itemId(item.itemKey) + '-note';
  }

  /** *"You said: Prepaid"*, once answered. An attach says where it went on its own line. */
  protected youSaidOf(item: Item): Said | null {
    const choice = item.answer?.choice;
    if (choice === undefined || choice === 'ATTACH') {
      return null;
    }
    return { key: 'checkIn.youSaid', params: { choice: this.i18n.t(CHOICE_NAME[choice]) } };
  }

  /**
   * The debt-plan prompt, part of the answer it is ticked with: ticked for a debt's bill unless a
   * payment is already logged that month, as Bills ticks it (#176).
   */
  protected prompted(item: Item): boolean {
    return (
      this.prompts()[item.itemKey] ??
      item.answer?.recordDebtPayment ??
      debtBoxTicked(item.debtPrompt !== null, item.debtPrompt?.existingPayment)
    );
  }

  protected togglePrompt(item: Item, checked: boolean): void {
    this.prompts.update((prompts) => ({ ...prompts, [item.itemKey]: checked }));
    const answer = item.answer;
    if (answer?.choice === 'MARK_PAID') {
      // The debt box changes one part of the answer; how it was paid is kept as it was saved.
      void this.answer(item, {
        choice: 'MARK_PAID',
        recordDebtPayment: checked,
        ...(answer.paidFromAccountId ? { paidFromAccountId: answer.paidFromAccountId } : {}),
        ...(answer.transactionId ? { transactionId: answer.transactionId } : {}),
        requireTransaction: true,
      });
    } else if (answer?.choice === 'ATTACH' && answer.billId && answer.dueDate) {
      void this.answer(item, {
        choice: 'ATTACH',
        billId: answer.billId,
        dueDate: answer.dueDate,
        remember: answer.remember,
        recordDebtPayment: checked,
      });
    }
  }

  protected chooseCategory(item: Item, categoryId: string): void {
    if (categoryId === '') {
      void this.clear(item);
      return;
    }
    void this.answer(item, {
      choice: 'CATEGORY',
      categoryId,
      remember: item.payeeName !== null && this.rememberShops(),
    });
  }

  /**
   * The step's one switch: the existing *Always file … here*, given to each row filed so far, one
   * answer at a time, each from the week the last one returned.
   */
  protected async setRememberShops(remember: boolean): Promise<void> {
    this.rememberChoice.set(remember);
    const keys = this.filedRows()
      .filter((item) => item.answer?.remember !== remember)
      .map((item) => item.itemKey);
    for (const key of keys) {
      const item = this.filedRows().find((candidate) => candidate.itemKey === key);
      const categoryId = item ? chosenCategory(item) : null;
      if (!item || categoryId === null) {
        continue;
      }
      await this.answer(item, { choice: 'CATEGORY', categoryId, remember });
      if (this.actionError() !== null) {
        return;
      }
    }
  }

  /** Whether step 2 offers the switch: some row names a shop to remember. */
  protected remembersShops(step: Step): boolean {
    return step.items.some((item) => item.payeeName !== null);
  }

  protected categoryChipsOf(item: Item): CategoryChip[] {
    return categoryChips(item);
  }

  protected otherOpen(item: Item): boolean {
    return this.others().has(item.itemKey);
  }

  protected toggleOther(item: Item): void {
    this.others.update((open) => {
      const next = new Set(open);
      if (!next.delete(item.itemKey)) {
        next.add(item.itemKey);
      }
      return next;
    });
  }

  /** "Map it" or "Attach": the bill and date the server suggested. */
  protected attachSuggested(item: Item): void {
    const billId = item.suggestedBillId ?? item.billId;
    const dueDate = item.suggestedDueDate ?? item.dueDate;
    if (billId === null || dueDate === null) {
      this.openPicker(item);
      return;
    }
    void this.answer(item, {
      choice: 'ATTACH',
      billId,
      dueDate,
      // "Map it" creates the mapping; a rule that already exists needs no second one.
      remember: item.reason === 'RECURRING',
      recordDebtPayment: this.prompted(item),
    });
  }

  protected openPicker(item: Item): void {
    const choices = this.billChoices();
    const first = choices[0];
    this.picks.update((picks) => ({
      ...picks,
      [item.itemKey]: {
        billId: first?.billId ?? '',
        dueDate: first?.dueDates[0] ?? '',
        remember: item.reason === 'RECURRING',
      },
    }));
  }

  protected pickBill(item: Item, billId: string): void {
    const choice = this.billChoices().find((bill) => bill.billId === billId);
    this.picks.update((picks) => ({
      ...picks,
      [item.itemKey]: {
        billId,
        dueDate: choice?.dueDates[0] ?? '',
        remember: picks[item.itemKey]?.remember ?? false,
      },
    }));
  }

  protected pickDate(item: Item, dueDate: string): void {
    this.picks.update((picks) => {
      const pick = picks[item.itemKey];
      return pick ? { ...picks, [item.itemKey]: { ...pick, dueDate } } : picks;
    });
  }

  protected pickRemember(item: Item, remember: boolean): void {
    this.picks.update((picks) => {
      const pick = picks[item.itemKey];
      return pick ? { ...picks, [item.itemKey]: { ...pick, remember } } : picks;
    });
  }

  protected attachPicked(item: Item): void {
    const pick = this.picks()[item.itemKey];
    if (!pick || pick.billId === '' || pick.dueDate === '') {
      return;
    }
    void this.answer(item, {
      choice: 'ATTACH',
      billId: pick.billId,
      dueDate: pick.dueDate,
      remember: pick.remember,
      // The prompt belongs to the bill the server named; a different bill carries none.
      recordDebtPayment: pick.billId === item.billId && this.prompted(item),
    });
  }

  protected allocate(choice: Choice): void {
    const step = this.steps().find((candidate) => candidate.step === 'NEXT_WEEK');
    const item = step?.items.find((candidate) => candidate.kind === 'ALLOCATION');
    const surplus = step?.figures?.surplus;
    if (!item || !surplus) {
      return;
    }
    // The amount is the server's own surplus, sent back so it can tell the person saw the same
    // figure. It is never typed and never worked out here.
    const amount = surplus.amount;
    // The one open account in the right currency is preselected; with several, the person chooses.
    const only = this.surplusAccountsFor(surplus.currency);
    const accountId = only.length === 1 && this.keptIn(choice) ? only[0].id : null;
    const from = accountId === null ? {} : { accountId };
    if (choice.choice === 'DEBT' && choice.debtId) {
      void this.answer(item, { choice: 'DEBT', debtId: choice.debtId, amount, ...from });
    } else if (choice.choice === 'GOAL' && choice.goalId) {
      void this.answer(item, { choice: 'GOAL', goalId: choice.goalId, amount, ...from });
    } else if (choice.choice === 'ROLL_OVER') {
      void this.answer(item, { choice: 'ROLL_OVER', amount });
    }
  }

  /** A new choice of account for the surplus already allocated; `''` is none. */
  protected chooseFrom(step: Step, choice: Choice, accountId: string): void {
    const item = this.allocationItem(step);
    const surplus = step.figures?.surplus;
    if (!item || !surplus) {
      return;
    }
    const from = accountId === '' ? {} : { accountId };
    const amount = surplus.amount;
    if (choice.choice === 'DEBT' && choice.debtId) {
      void this.answer(item, { choice: 'DEBT', debtId: choice.debtId, amount, ...from });
    } else if (choice.choice === 'GOAL' && choice.goalId) {
      void this.answer(item, { choice: 'GOAL', goalId: choice.goalId, amount, ...from });
    }
  }

  /** Open accounts in the surplus's currency: where it could come from. */
  private surplusAccountsFor(currency: string): readonly Account[] {
    return this.accounts().filter((account) => !account.archived && account.currency === currency);
  }

  /** A debt always can; a goal only when it is kept in an account (the server refuses otherwise). */
  private keptIn(choice: Choice): boolean {
    if (choice.choice === 'DEBT') {
      return true;
    }
    return choice.goalId !== null && (this.goalAccounts().get(choice.goalId) ?? null) !== null;
  }

  /** The "From" picker, under the debt or goal that is chosen. */
  protected offersFrom(step: Step, choice: Choice): boolean {
    return (
      this.editable() &&
      this.allocated(step, choice) &&
      (choice.choice === 'DEBT' || choice.choice === 'GOAL') &&
      this.keptIn(choice) &&
      this.fromChoices(step).length > 0
    );
  }

  protected fromChoices(step: Step): readonly Account[] {
    const currency = step.figures?.surplus?.currency;
    return currency === undefined ? [] : this.surplusAccountsFor(currency);
  }

  protected fromOf(step: Step): string {
    return this.allocationItem(step)?.answer?.accountId ?? '';
  }

  // ------------------------------------------------------------------------- navigation

  protected go(index: number): void {
    const last = this.steps().length - 1;
    this.screen.set(Math.min(Math.max(index, 0), Math.max(last, 0)));
    queueMicrotask(() => document.getElementById('check-in-top')?.scrollIntoView?.());
  }

  // ------------------------------------------------------------------------- template reads

  protected attachedOf(item: Item): Said | null {
    const answer = item.answer;
    if (answer?.choice !== 'ATTACH' || !answer.billName || !answer.dueDate) {
      return null;
    }
    return {
      key: 'checkIn.charge.attachedTo',
      params: { bill: answer.billName, date: this.i18n.formatDate(answer.dueDate) },
    };
  }

  protected itemId(itemKey: string): string {
    return 'item-' + itemKey.replace(/[^a-zA-Z0-9-]/g, '-');
  }

  protected stepId(step: Step): string {
    return 'step-' + step.step.toLowerCase().replace('_', '-');
  }

  protected stepName(step: Step): MessageKey {
    return stepNameKey(step.step);
  }

  protected nextKey(index: number): MessageKey | null {
    const next = this.steps()[index + 1];
    return next ? nextStepKey(next.step) : null;
  }

  /** Done and good news: the green tick. A week that went over keeps its number. */
  protected doneWell(step: Step): boolean {
    return doneWell(step);
  }

  protected heading(step: Step): Said {
    return stepHeading(this.withBillQuestions(step), this.formatters);
  }

  protected statusOf(step: Step): Said {
    return stepStatus(this.withBillQuestions(step));
  }

  /** What's new counts the bill questions in its Needs you too (#163); the server's count has none. */
  private withBillQuestions(step: Step): Step {
    const asks = this.billMatches.asksTotal();
    return step.step === 'WHATS_NEW' && asks > 0
      ? { ...step, questions: step.questions + asks }
      : step;
  }

  protected reasonOf(item: Item): Said | null {
    return itemReason(item, this.formatters);
  }

  protected prepaidOf(item: Item): Said {
    return prepaidSaid(item);
  }

  protected incomeOf(line: IncomeLine): Said[] {
    return incomeSaid(line, this.formatters);
  }

  protected accountOf(item: Item): Said | null {
    return accountSaid(item.accountName, item.accountLastFour);
  }

  protected answeredByOf(item: Item): Said | null {
    return answeredBy(item);
  }

  protected occurrenceStatusOf(line: OccurrenceLine): Said {
    return occurrenceStatus(line, this.formatters);
  }

  protected chosenCategoryOf(item: Item): string {
    return chosenCategory(item) ?? '';
  }

  protected chosenCategoryName(item: Item): string | null {
    if (item.answer) {
      return item.answer.choice === 'CATEGORY' ? item.answer.categoryName : null;
    }
    return item.preAnswer?.categoryName ?? null;
  }

  protected replacesRuleOf(item: Item): Said | null {
    return item.answer?.remember ? replacesRule(item, chosenCategory(item)) : null;
  }

  protected byRule(item: Item): boolean {
    return item.answer ? item.answer.byRule : item.preAnswer !== null;
  }

  protected chose(item: Item, choice: string): boolean {
    return (item.answer?.choice ?? item.preAnswer?.choice ?? null) === choice;
  }

  protected pickOf(item: Item): BillPick | null {
    return this.picks()[item.itemKey] ?? null;
  }

  protected datesFor(billId: string): readonly string[] {
    return this.billChoices().find((bill) => bill.billId === billId)?.dueDates ?? [];
  }

  protected billChoices(): readonly BillChoice[] {
    return this.steps().find((step) => step.step === 'BILLS')?.billChoices ?? [];
  }

  protected staleOf(item: Item): Said | null {
    const reason = this.staleByKey().get(item.itemKey);
    return reason === undefined ? null : staleSaid(reason);
  }

  protected staleGeneralSaid(reason: string): Said {
    return staleSaid(reason);
  }

  protected allocationItem(step: Step): Item | null {
    return step.items.find((item) => item.kind === 'ALLOCATION') ?? null;
  }

  protected allocated(step: Step, choice: Choice): boolean {
    const answer = this.allocationItem(step)?.answer;
    if (!answer || answer.choice !== choice.choice) {
      return false;
    }
    return choice.choice === 'DEBT'
      ? answer.debtId === choice.debtId
      : choice.choice === 'GOAL'
        ? answer.goalId === choice.goalId
        : true;
  }

  protected choiceValue(choice: Choice): string {
    return `${choice.choice}:${choice.debtId ?? choice.goalId ?? ''}`;
  }

  protected choiceLabelOf(choice: Choice): Said {
    return choiceLabel(choice);
  }

  protected choiceEffectOf(step: Step, choice: Choice): Said[] {
    if (!step.figures) {
      return [];
    }
    // Only the chosen debt or goal is taken from an account.
    const accountId = this.allocated(step, choice) ? this.fromOf(step) : '';
    const account = this.accounts().find((one) => one.id === accountId);
    return choiceEffect(choice, step.figures, this.formatters, account?.name ?? null);
  }

  protected offersAllocation(step: Step): boolean {
    const surplus = step.figures?.surplus ?? null;
    return surplus !== null && isPositive(surplus) && this.allocationItem(step) !== null;
  }

  protected figureOf(step: Step): { amount: Money; perDay: Money } | null {
    if (!step.figures) {
      return null;
    }
    const answer = this.allocationItem(step)?.answer;
    return nextWeekFigure(step.figures, answer?.choice === 'ROLL_OVER');
  }

  protected negative(money: Money): boolean {
    return isNegative(money);
  }

  protected spentOf(step: Step): Said | null {
    const spending = step.weekSpending ?? step.figures?.weekSpending ?? null;
    const soFar = this.steps().find((candidate) => candidate.figures)?.figures?.soFar ?? false;
    return spending ? spentSaid(spending, soFar, this.formatters) : null;
  }

  protected dueNextWeekOf(step: Step): Said | null {
    return dueNextWeekSaid(step.dueNextWeek ?? [], this.formatters);
  }

  protected streakOf(step: Step): Said | null {
    return streakSaid(step.streak, this.formatters);
  }

  protected chargeAmount(item: Item): Money | null {
    return item.amount ? magnitude(item.amount) : null;
  }

  /** A bill row's date block: the day large, the month short, in the reader's locale. */
  protected dateBlock(iso: string): { day: string; month: string } {
    const date = new Date(`${iso}T00:00:00Z`);
    const part = (options: Intl.DateTimeFormatOptions): string =>
      new Intl.DateTimeFormat(this.i18n.locale(), { ...options, timeZone: 'UTC' }).format(date);
    return { day: part({ day: 'numeric' }), month: part({ month: 'short' }) };
  }

  protected rangeOf(week: Week): string {
    return this.i18n.t('checkIn.range', {
      from: this.i18n.formatDate(week.weekStart),
      to: this.i18n.formatDate(week.weekEnd),
    });
  }
}
