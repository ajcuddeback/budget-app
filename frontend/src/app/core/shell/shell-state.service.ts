import { Injectable, computed, inject, signal } from '@angular/core';
import { catchError, firstValueFrom, map, of } from 'rxjs';
import { BankStatus, bankListed } from '../../features/bank/data/bank.models';
import { BankPairsService } from '../../features/bank/data/bank-pairs.service';
import { BankService } from '../../features/bank/data/bank.service';
import { CheckInService } from '../../features/check-in/data/check-in.service';
import {
  StatementNamesService,
  billQuestionCount,
} from '../../features/bills/data/statement-names';
import { Audience } from './places';

/**
 * What the shell shows beside its places: whether Banks is listed, the *Needs you* count and the
 * check-in's due day. Each read that fails leaves its part empty: the shell never shows an error.
 *
 * The count is the number of cards on *Needs you*: "Same one?" questions, the matcher's two kinds
 * of question, and every bill question. It is added up here from the reads that page makes until
 * the server sends one figure (`GET /api/needs-you/summary`, bank-connections.md, "The count").
 */
@Injectable({ providedIn: 'root' })
export class ShellState {
  private readonly bank = inject(BankService);
  private readonly pairs = inject(BankPairsService);
  private readonly bills = inject(StatementNamesService);
  private readonly checkIns = inject(CheckInService);

  private readonly status = signal<BankStatus | null>(null);
  private readonly sameOne = signal(0);
  private readonly pairQuestions = signal(0);
  private readonly billQuestions = signal(0);
  /** Bills kept by hand, bill suggestions and one for rows with no category: Needs you's own. */
  private readonly otherQuestions = signal(0);
  /** The open week's Sunday, or null once it is completed or could not be read. */
  readonly checkInDue = signal<string | null>(null);

  readonly banksListed = computed(() => {
    const status = this.status();
    return status !== null && bankListed(status);
  });

  readonly needsYou = computed(
    () => this.sameOne() + this.pairQuestions() + this.billQuestions() + this.otherQuestions(),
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
    await Promise.all([this.refreshCount(), this.refreshCheckIn()]);
  }

  async refreshCount(): Promise<void> {
    const [status, pairQuestions, billQuestions] = await Promise.all([
      firstValueFrom(this.bank.status().pipe(catchError(() => of(null)))),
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
    this.status.set(status);
    this.sameOne.set(status?.needsYou ?? 0);
    this.pairQuestions.set(pairQuestions);
    this.billQuestions.set(billQuestions);
  }

  private async refreshCheckIn(): Promise<void> {
    const week = await firstValueFrom(this.checkIns.current().pipe(catchError(() => of(null))));
    this.checkInDue.set(week && week.status !== 'COMPLETED' ? week.weekEnd : null);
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
    this.checkInDue.set(null);
  }
}
