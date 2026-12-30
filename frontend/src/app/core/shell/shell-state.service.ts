import { Injectable, computed, inject, signal } from '@angular/core';
import { catchError, firstValueFrom, forkJoin, map, of } from 'rxjs';
import { currentDate, shiftDate, shiftPeriod } from '../period';
import { AccountsService } from '../../features/accounts/data/accounts.service';
import { BankStatus, bankListed } from '../../features/bank/data/bank.models';
import { BankPairsService } from '../../features/bank/data/bank-pairs.service';
import { BankService } from '../../features/bank/data/bank.service';
import { BillsService } from '../../features/bills/data/bills.service';
import { CheckInService } from '../../features/check-in/data/check-in.service';
import {
  KEPT_DAYS_AHEAD,
  keptByHand,
  keptKey,
  readNotYet,
} from '../../features/needs-you/data/kept-by-hand';
import { NeedsYouService, NeedsYouSummary } from '../../features/needs-you/data/needs-you.service';
import { RulesService } from '../../features/rules/data/rules.service';
import {
  StatementNamesService,
  billQuestionCount,
} from '../../features/bills/data/statement-names';
import { Audience } from './places';

/**
 * What the shell shows beside its places: whether Banks is listed, the *Needs you* count and the
 * check-in's due day. Each read that fails leaves its part empty: the shell never shows an error.
 *
 * The count is the number of cards on *Needs you*. It comes from `GET /api/needs-you/summary`
 * (bank-connections.md, *Needs you summary*), kind by kind, plus kind 5, the bills kept by hand,
 * which this client works out from its own date and *Not yet*. A server a release behind has no
 * summary (404): then the count is added up from the bank and bill reads, as in 0.8. Whenever a
 * store behind *Needs you* reads or answers, it reports its kinds, so the badge follows an answer
 * without a read of its own.
 */
@Injectable({ providedIn: 'root' })
export class ShellState {
  private readonly bank = inject(BankService);
  private readonly pairs = inject(BankPairsService);
  private readonly bills = inject(StatementNamesService);
  private readonly needsYouService = inject(NeedsYouService);
  private readonly billsService = inject(BillsService);
  private readonly accounts = inject(AccountsService);
  private readonly checkIns = inject(CheckInService);
  private readonly rules = inject(RulesService);

  private readonly status = signal<BankStatus | null>(null);
  private readonly sameOne = signal(0);
  private readonly pairQuestions = signal(0);
  private readonly billQuestions = signal(0);
  /** Bill suggestions and one for rows with no category: Needs you's own. */
  private readonly otherQuestions = signal(0);
  /** Kind 5, the bills kept by hand that are due, on this device. */
  private readonly kept = signal(0);
  /** The open week's Sunday, or null once it is completed or could not be read. */
  readonly checkInDue = signal<string | null>(null);
  /**
   * Whether the sidebar lists Rules (#196, rules.md rule 7): a bank connected or any rule at all,
   * as the server decides. A server a release behind (404) or a failed read lists nothing.
   */
  readonly rulesListed = signal(false);

  readonly banksListed = computed(() => {
    const status = this.status();
    return status !== null && bankListed(status);
  });

  readonly needsYou = computed(
    () =>
      this.sameOne() +
      this.pairQuestions() +
      this.billQuestions() +
      this.otherQuestions() +
      this.kept(),
  );

  /** The tabs and places this household is offered, beyond everybody's. */
  audiences(instanceAdmin: boolean): ReadonlySet<Audience> {
    const offered = new Set<Audience>();
    if (this.banksListed()) {
      offered.add('banks');
    }
    if (instanceAdmin) {
      offered.add('admin');
    }
    return offered;
  }

  /** Reads everything again: at sign-in and on moving to another place. */
  async refresh(): Promise<void> {
    await Promise.all([this.refreshCount(), this.refreshCheckIn(), this.refreshRules()]);
  }

  async refreshCount(): Promise<void> {
    const today = currentDate();
    // Banks is listed from the status alone, so it shows as soon as that lands.
    const reading = firstValueFrom(this.bank.status().pipe(catchError(() => of(null)))).then(
      (status) => {
        this.status.set(status);
        return status;
      },
    );
    const [status, summary] = await Promise.all([
      reading,
      firstValueFrom(this.needsYouService.summary(today).pipe(catchError(() => of(null)))),
      this.refreshKept(today),
    ]);
    if (summary) {
      this.useSummary(summary);
      return;
    }
    // No summary (a server a release behind, or a failure): the 0.8 reads, bank and bills only.
    const [pairQuestions, billQuestions] = await Promise.all([
      firstValueFrom(
        this.pairs.overview().pipe(
          map(
            (overview) =>
              overview.questions.length +
              overview.waiting.filter((one) => one.state === 'ASK').length,
          ),
          catchError(() => of(0)),
        ),
      ),
      firstValueFrom(
        this.bills.inbox().pipe(
          map(billQuestionCount),
          catchError(() => of(0)),
        ),
      ),
    ]);
    this.sameOne.set(status?.needsYou ?? 0);
    this.pairQuestions.set(pairQuestions);
    this.billQuestions.set(billQuestions);
  }

  /** Each kind from the server's one read, grouped as the stores report them. */
  private useSummary(summary: NeedsYouSummary): void {
    this.sameOne.set(summary.sameOne);
    this.pairQuestions.set(summary.pairQuestions + summary.paidFromOutside);
    this.billQuestions.set(
      summary.billAsks +
        summary.cardExtraAsks +
        summary.cardPaymentAsks +
        summary.claimAsks +
        summary.heldAsks,
    );
    this.otherQuestions.set(summary.billSuggestions + (summary.uncategorised > 0 ? 1 : 0));
  }

  /**
   * Kind 5 from the bills (this month's, and next month's while the week ahead reaches it) and
   * the accounts, less what *Not yet* hid today. A failed read counts none.
   */
  private async refreshKept(today: string): Promise<void> {
    const period = today.slice(0, 7);
    const next = shiftPeriod(period, 1);
    const reachesNext = shiftDate(today, KEPT_DAYS_AHEAD).startsWith(next);
    const found = await firstValueFrom(
      forkJoin([
        this.billsService.list(period, false),
        reachesNext ? this.billsService.list(next, false) : of(null),
        this.accounts.list(false),
      ]).pipe(catchError(() => of(null))),
    );
    if (!found) {
      this.kept.set(0);
      return;
    }
    const [now, later, accounts] = found;
    const hidden = readNotYet();
    const due = keptByHand([...now.content, ...(later?.content ?? [])], accounts.content, today);
    this.kept.set(due.filter((item) => hidden[keptKey(item)] !== today).length);
  }

  private async refreshCheckIn(): Promise<void> {
    const week = await firstValueFrom(this.checkIns.current().pipe(catchError(() => of(null))));
    this.checkInDue.set(week && week.status !== 'COMPLETED' ? week.weekEnd : null);
  }

  async refreshRules(): Promise<void> {
    const summary = await firstValueFrom(this.rules.summary().pipe(catchError(() => of(null))));
    this.rulesListed.set(summary?.listed ?? false);
  }

  /** What *Needs you*'s bank questions read, or left open after an answer. */
  reportBankQuestions(sameOne: number, pairQuestions: number): void {
    this.sameOne.set(sameOne);
    this.pairQuestions.set(pairQuestions);
  }

  /** What *Needs you* found beyond the bank's and the bills' questions, whenever it reads. */
  reportOtherQuestions(count: number): void {
    this.otherQuestions.set(count);
  }

  /** The bills kept by hand *Needs you* shows, whenever it reads or one is answered. */
  reportKept(count: number): void {
    this.kept.set(count);
  }

  /** What *Needs you*'s bill questions read, or left open after an answer. */
  reportBillQuestions(count: number): void {
    this.billQuestions.set(count);
  }

  /** Signed out: nothing of the last household's may show. */
  clear(): void {
    this.status.set(null);
    this.sameOne.set(0);
    this.pairQuestions.set(0);
    this.billQuestions.set(0);
    this.otherQuestions.set(0);
    this.kept.set(0);
    this.checkInDue.set(null);
    this.rulesListed.set(false);
  }
}
