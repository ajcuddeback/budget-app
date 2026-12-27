import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import {
  Observable,
  catchError,
  firstValueFrom,
  forkJoin,
  map,
  of,
  switchMap,
  tap,
  throwError,
} from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { LastAccountService } from '../../../core/last-account.service';
import { ShellState } from '../../../core/shell/shell-state.service';
import { currentDate, shiftDate, shiftPeriod } from '../../../core/period';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { DebtsService } from '../../debt/data/debts.service';
import { BankConnection } from '../../bank/data/bank.models';
import { BankService } from '../../bank/data/bank.service';
import { BankQuestionsStore } from '../../bank/data/bank-questions.store';
import { buildLinkRecord, buildMarkPaidRecord } from '../../bills/data/bill-patch';
import { BillMatchesStore } from '../../bills/data/bill-matches.store';
import {
  Bill,
  BillOccurrence,
  BillSuggestion,
  RecordStatusRequest,
} from '../../bills/data/bills.models';
import { BillsService } from '../../bills/data/bills.service';
import { PlanLinkService } from '../../transactions/data/plan-link.service';
import { RecordedOffer } from '../../bills/components/mark-paid-dialog.component';
import { suggestedRow } from '../../transactions/data/plan-link.models';
import { Transaction } from '../../transactions/data/transaction.models';
import { TransactionsService } from '../../transactions/data/transactions.service';
import { KEPT_DAYS_AHEAD, KeptByHand, keptByHand, keptKey } from './kept-by-hand';

/** Where *Not yet* is remembered on this device: `{billId}:{dueDate}` → the day it was said. */
const NOT_YET_KEY = 'budgetowl.needsYou.notYet';

/** Every kind of question, in the order the page lists them and Home cuts to three. */
export const KINDS = [
  'billAsk',
  'cardExtra',
  'claim',
  'held',
  'cardPayment',
  'sameOne',
  'pairQuestion',
  'pairAsk',
  'kept',
  'suggestion',
  'uncategorised',
] as const;

export type Kind = (typeof KINDS)[number];

/** How many of each kind are drawn: all of them, or Home's first three in {@link KINDS} order. */
export type Shown = Record<Kind, number>;

/** What an answer did, with its Undo when the endpoint has one. */
export interface Notice {
  text: string;
  undo: (() => Observable<unknown>) | null;
}

/** The Mark paid dialog for a bill kept by hand that one tap cannot settle. */
export interface MarkPaidTarget {
  item: KeptByHand;
  recorded: RecordedOffer | null;
}

/** The uncategorised rows: how many, and the first few payees. */
export interface Uncategorised {
  count: number;
  payees: readonly (string | null)[];
}

/**
 * *Needs you* (`bank-connections.md`, *Redesign (A)*): every question Budget Owl could not settle,
 * in one order, for the page and for Home's first three. The bank's and the bills' questions are
 * their own stores', answered exactly as before; this adds the bills kept by hand, the bills it
 * suggests, the rows with no category and the last bank check. Provided by the page that shows it.
 *
 * Each kind loads and fails alone. Every answer re-reads what it answered, so an answer that lost a
 * race with another screen (a `409`, a `404`) shows what is true now.
 */
@Injectable()
export class NeedsYouStore {
  private readonly i18n = inject(I18nService);
  private readonly billsService = inject(BillsService);
  private readonly accountsService = inject(AccountsService);
  private readonly debtsService = inject(DebtsService);
  private readonly bankService = inject(BankService);
  private readonly transactions = inject(TransactionsService);
  private readonly planLinks = inject(PlanLinkService);
  private readonly lastAccount = inject(LastAccountService);
  readonly bank = inject(BankQuestionsStore);
  readonly bills = inject(BillMatchesStore);

  readonly loaded = signal(false);
  private readonly allKept = signal<readonly KeptByHand[]>([]);
  private readonly notYet = signal<Readonly<Record<string, string>>>(readNotYet());
  readonly suggestions = signal<readonly BillSuggestion[]>([]);
  /** Active bills, for "It's a bill I have". */
  readonly activeBills = signal<readonly Bill[]>([]);
  readonly uncategorised = signal<Uncategorised>({ count: 0, payees: [] });
  readonly connections = signal<readonly BankConnection[]>([]);
  /** The household currency, from the bills read. */
  readonly currency = signal('');
  /** Open accounts in the household currency, for the Mark paid dialog. */
  readonly payableAccounts = signal<readonly Account[]>([]);

  readonly busy = signal(false);
  /** Any answer in flight, in this store or the bank's or the bills': one at a time. */
  readonly anyBusy = computed(
    () => this.busy() || this.bank.busyId() !== null || this.bills.busyId() !== null,
  );
  readonly error = signal<ApiError | null>(null);
  readonly notice = signal<Notice | null>(null);
  readonly markPaid = signal<MarkPaidTarget | null>(null);
  private readonly wrote = signal(0);
  /** Changes after every answer that landed here, so Home re-reads its hero and Coming up. */
  readonly answered = computed(() => this.wrote() + this.bank.answered() + this.bills.answered());
  /**
   * An answer has something to say: what it did (with its Undo), or why it was refused. Shown even
   * once no question is left, so answering the last one still says so and can be undone.
   */
  readonly saying = computed(
    () =>
      this.notice() !== null ||
      this.error() !== null ||
      this.bank.notice() !== null ||
      this.bank.answerError() !== null ||
      this.bills.notice() !== null ||
      this.bills.answerError() !== null,
  );

  readonly kept = computed(() => {
    const today = currentDate();
    const hidden = this.notYet();
    return this.allKept().filter((item) => hidden[keptKey(item)] !== today);
  });

  /** How many of each kind wait. Kind 1 to 4 count the server's totals, not only those listed. */
  private readonly waiting = computed<Shown>(() => ({
    billAsk: this.bills.asks().length,
    cardExtra: this.bills.cardAsks().length,
    claim: this.bills.claimAsks().length,
    held: this.bills.heldAsks().length,
    cardPayment: this.bills.cardPaymentAsks().length,
    sameOne: this.bank.questions().length,
    pairQuestion: this.bank.pairQuestions().length,
    pairAsk: this.bank.asks().length,
    kept: this.kept().length,
    suggestion: this.suggestions().length,
    uncategorised: this.uncategorised().count > 0 ? 1 : 0,
  }));

  /** The number on the badges: one per question, and one for the rows needing a category. */
  readonly count = computed(
    () =>
      this.bills.asksTotal() +
      this.bank.needsYou() +
      this.kept().length +
      this.suggestions().length +
      this.waiting().uncategorised,
  );

  readonly shownAll = computed(() => this.waiting());

  /** The first `limit` questions in {@link KINDS} order, counted per kind. */
  shown(limit: number): Shown {
    const waiting = this.waiting();
    let left = limit;
    const shown = {} as Shown;
    for (const kind of KINDS) {
      shown[kind] = Math.min(left, waiting[kind]);
      left -= shown[kind];
    }
    return shown;
  }

  /** The newest bank check, where bank connections are in use; null otherwise. */
  readonly lastCheck = computed(() => newest(this.connections().map((one) => one.lastSyncAt)));
  /** The soonest next check, once the server sends one (an API gap until then). */
  readonly nextCheck = computed(() => soonest(this.connections().map((one) => one.nextCheckAt)));
  readonly banksInUse = computed(() => this.connections().length > 0);

  constructor() {
    // One answer can settle another kind's question (a bill asked about twice): all read again.
    let first = true;
    effect(() => {
      this.answered();
      if (first) {
        first = false;
        return;
      }
      untracked(() => void this.reread());
    });
    // The shell's badge counts the bank's and the bills' questions from their stores; these too.
    const shell = inject(ShellState);
    effect(() => {
      if (this.loaded()) {
        shell.reportOtherQuestions(
          this.kept().length + this.suggestions().length + this.waiting().uncategorised,
        );
      }
    });
  }

  async load(): Promise<void> {
    this.notice.set(null);
    await Promise.all([
      this.bank.load(),
      this.bills.load(),
      this.loadKept(),
      this.loadSuggestions(),
      this.loadUncategorised(),
      this.loadConnections(),
    ]);
    this.loaded.set(true);
  }

  private async reread(): Promise<void> {
    await Promise.all([
      this.bank.load(),
      this.bills.load(),
      this.loadKept(),
      this.loadSuggestions(),
      this.loadUncategorised(),
    ]);
  }

  /** The bills kept by hand: this month's, and next month's while the week ahead reaches it. */
  async loadKept(): Promise<void> {
    const today = currentDate();
    const period = today.slice(0, 7);
    const next = shiftPeriod(period, 1);
    const reachesNext = shiftDate(today, KEPT_DAYS_AHEAD).startsWith(next);
    const read = forkJoin([
      this.billsService.list(period, false),
      reachesNext ? this.billsService.list(next, false) : of(null),
      this.accountsService.list(false),
      this.debtsService.list().pipe(catchError(() => of(null))),
    ]).pipe(
      map(([now, later, accounts, debts]) => ({
        bills: [...now.content, ...(later?.content ?? [])],
        currency: now.currency,
        accounts: accounts.content,
        debts: debts?.debts ?? [],
      })),
      catchError(() => of(null)),
    );
    const found = await firstValueFrom(read);
    this.allKept.set(found ? keptByHand(found.bills, found.accounts, today, found.debts) : []);
    this.activeBills.set(
      found ? found.bills.filter((bill, at, all) => isFirst(bill, at, all)) : [],
    );
    this.currency.set(found?.currency ?? '');
    this.payableAccounts.set(
      found ? found.accounts.filter((one) => !one.archived && one.currency === found.currency) : [],
    );
  }

  private async loadSuggestions(): Promise<void> {
    const page = await firstValueFrom(
      this.billsService.suggestions(currentDate()).pipe(catchError(() => of(null))),
    );
    this.suggestions.set(page?.content ?? []);
  }

  private async loadUncategorised(): Promise<void> {
    const page = await firstValueFrom(
      this.transactions.list({ uncategorised: true }).pipe(catchError(() => of(null))),
    );
    this.uncategorised.set({
      count: page?.totalElements ?? 0,
      payees: (page?.content ?? []).slice(0, 3).map((row: Transaction) => row.payeeName),
    });
  }

  private async loadConnections(): Promise<void> {
    const page = await firstValueFrom(
      this.bankService.connections().pipe(catchError(() => of(null))),
    );
    this.connections.set(page?.content ?? []);
  }

  // ------------------------------------------------------------------------- kept by hand

  /**
   * "It's paid": Bills' one-tap Mark paid, from the account the bill names (ADR-0045). A payment
   * already recorded, no account to record from, or a debt's bill (whether it pays the debt is
   * the person's to say, #127) opens the Mark paid dialog instead: money is never recorded into an
   * account the bill does not name (#115).
   */
  async keptPaid(item: KeptByHand): Promise<void> {
    if (this.anyBusy()) {
      return;
    }
    const recorded = await this.recordedOffer(item);
    if (recorded === undefined) {
      return;
    }
    if (item.account === null || recorded !== null || item.bill.debtId) {
      this.markPaid.set({ item, recorded });
      return;
    }
    await this.recordKept(item, buildMarkPaidRecord(new Date(), item.account.id));
  }

  /** The Mark paid dialog's "Paid from": the chosen account, remembered for next time. */
  async keptPaidFrom(pick: {
    accountId: string;
    recordDebtPayment: boolean;
    bankMatchToken?: string;
    bankRowsDeclined?: boolean;
  }): Promise<void> {
    const target = this.markPaid();
    if (!target) {
      return;
    }
    const { accountId, recordDebtPayment, bankMatchToken, bankRowsDeclined } = pick;
    const done = await this.recordKept(target.item, {
      ...buildMarkPaidRecord(new Date(), accountId, recordDebtPayment),
      ...(bankMatchToken
        ? { bankMatchToken, actualAmount: target.item.occurrence.expectedAmount }
        : {}),
      ...(bankRowsDeclined ? { bankRowsDeclined } : {}),
    });
    if (done) {
      this.lastAccount.remember('bill-payment', accountId);
    }
  }

  /** The Mark paid dialog's "Already recorded?": that row is linked, nothing new is recorded. */
  async keptRecordedChosen(pick: {
    transactionId: string;
    recordDebtPayment: boolean;
  }): Promise<void> {
    const target = this.markPaid();
    if (target) {
      await this.recordKept(
        target.item,
        buildLinkRecord(pick.transactionId, new Date(), pick.recordDebtPayment),
      );
    }
  }

  /** "Not yet": not asked again on this device today. Nothing is written. */
  keptNotYet(item: KeptByHand): void {
    const next = { ...pruned(this.notYet()), [keptKey(item)]: currentDate() };
    this.notYet.set(next);
    try {
      localStorage.setItem(NOT_YET_KEY, JSON.stringify(next));
    } catch {
      // Private browsing: it is hidden until the page is read again.
    }
  }

  /** The account the Mark paid dialog starts on: the bill's own, else the one last used. */
  defaultAccount(item: KeptByHand): string {
    return item.account?.id ?? this.lastAccount.pick('bill-payment', this.payableAccounts());
  }

  /** `undefined` when the read failed: the error is shown and nothing is recorded. */
  private async recordedOffer(item: KeptByHand): Promise<RecordedOffer | null | undefined> {
    this.busy.set(true);
    this.error.set(null);
    try {
      const found = await firstValueFrom(
        this.planLinks.billTransactions(item.bill.id, item.occurrence.dueDate),
      );
      const row = suggestedRow(found.transactions);
      return row
        ? { row, debtPrompt: found.debtPrompt, existingPayment: found.existingPayment }
        : null;
    } catch (thrown) {
      this.error.set(asApiError(thrown));
      return undefined;
    } finally {
      this.busy.set(false);
    }
  }

  private async recordKept(item: KeptByHand, request: RecordStatusRequest): Promise<boolean> {
    const { bill, occurrence } = item;
    let wrote: BillOccurrence | null = null;
    const done = await this.write(
      () =>
        this.billsService
          .record(bill.id, occurrence.dueDate, request)
          .pipe(tap((written) => (wrote = written))),
      {
        text: this.i18n.t('needsYou.kept.done', { bill: bill.name }),
        undo: () => this.forgetIfUnchanged(bill.id, occurrence.dueDate, wrote),
      },
    );
    if (done) {
      this.markPaid.set(null);
    } else {
      await this.loadKept();
    }
    return done;
  }

  /**
   * Un-paying takes back what the mark recorded, and only that (ADR-0045). Forgetting removes the
   * occurrence's payment whoever recorded it, so it is read first: if anyone has restated it since,
   * it is left as it is and the person is told.
   */
  private forgetIfUnchanged(
    billId: string,
    dueDate: string,
    wrote: BillOccurrence | null,
  ): Observable<void> {
    return this.billsService.get(billId, dueDate.slice(0, 7)).pipe(
      switchMap((bill) => {
        const now = bill.occurrences.find((one) => one.dueDate === dueDate);
        const same =
          wrote !== null &&
          now?.status === 'PAID' &&
          now.transactionId === wrote.transactionId &&
          now.paidFromAccountId === wrote.paidFromAccountId;
        return same ? this.billsService.forget(billId, dueDate) : throwError(() => new UndoStale());
      }),
    );
  }

  // ------------------------------------------------------------------------- looks like a bill

  async linkSuggestion(suggestion: BillSuggestion, bill: Bill): Promise<void> {
    await this.write(
      () => this.billsService.linkSuggestion(suggestion.payeeId, suggestion.accountId, bill.id),
      { text: this.i18n.t('needsYou.suggest.linked', { bill: bill.name }), undo: null },
    );
    await this.loadSuggestions();
  }

  async dismissSuggestion(suggestion: BillSuggestion): Promise<void> {
    await this.write(() => this.billsService.dismissSuggestion(suggestion.payeeId), {
      text: this.i18n.t('needsYou.suggest.dismissed', { payee: suggestion.payeeName }),
      undo: () => this.billsService.undismissSuggestion(suggestion.payeeId),
    });
    await this.loadSuggestions();
  }

  // ------------------------------------------------------------------------- undo

  async undo(): Promise<void> {
    const undo = this.notice()?.undo;
    if (!undo) {
      return;
    }
    if (!(await this.write(undo, { text: this.i18n.t('needsYou.undone'), undo: null }))) {
      await this.loadKept();
    }
  }

  /** One write at a time, across every kind; `true` when it landed. */
  private async write(call: () => Observable<unknown>, said: Notice): Promise<boolean> {
    if (this.anyBusy()) {
      return false;
    }
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(call(), { defaultValue: null });
      this.notice.set(said);
      this.wrote.update((count) => count + 1);
      return true;
    } catch (thrown) {
      if (thrown instanceof UndoStale) {
        this.notice.set({ text: this.i18n.t('needsYou.undoChanged'), undo: null });
      } else {
        this.error.set(asApiError(thrown));
      }
      return false;
    } finally {
      this.busy.set(false);
    }
  }
}

/** Undo found the payment restated since the tap, so it was left alone. */
class UndoStale extends Error {}

function readNotYet(): Record<string, string> {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(NOT_YET_KEY) ?? '{}');
    return stored && typeof stored === 'object' ? pruned(stored as Record<string, string>) : {};
  } catch {
    return {};
  }
}

/** Only today's answers are kept: tomorrow each is asked again. */
function pruned(said: Readonly<Record<string, unknown>>): Record<string, string> {
  const today = currentDate();
  return Object.fromEntries(Object.entries(said).filter(([, day]) => day === today)) as Record<
    string,
    string
  >;
}

function isFirst(bill: Bill, at: number, all: readonly Bill[]): boolean {
  return bill.active && !bill.ended && all.findIndex((one) => one.id === bill.id) === at;
}

function newest(times: readonly (string | null | undefined)[]): string | null {
  return (
    times
      .filter((time): time is string => !!time)
      .sort()
      .at(-1) ?? null
  );
}

function soonest(times: readonly (string | null | undefined)[]): string | null {
  return times.filter((time): time is string => !!time).sort()[0] ?? null;
}
