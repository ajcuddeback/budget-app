import { Injectable, computed, effect, inject, signal } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { ShellState } from '../../../core/shell/shell-state.service';
import { BankAnswer, BankQuestion } from './bank.models';
import { BankService } from './bank.service';
import {
  BankPairAnswer,
  BankPairOverview,
  BankPairQuestion,
  BankPairWaiting,
  NO_PAIRS,
} from './bank-pairs.models';
import { BankPairsService } from './bank-pairs.service';

/**
 * "Needs you": the open "Same one?" questions (rule 25), and the matcher's "Which account paid
 * this?" and "Paid from an account Nightjar Budget doesn't track?" (ADR-0082), for the Needs you
 * page, the check-in and Home's one line. Provided by the page that uses it. Answers write at once;
 * a stale answer reads the list again.
 */
@Injectable()
export class BankQuestionsStore {
  private readonly service = inject(BankService);

  readonly loading = signal(false);
  readonly loaded = signal(false);
  readonly questions = signal<readonly BankQuestion[]>([]);
  /** More are open than the one page shows. */
  readonly total = signal(0);
  readonly loadError = signal<ApiError | null>(null);
  readonly answerError = signal<ApiError | null>(null);
  readonly busyId = signal<string | null>(null);
  readonly notice = signal<MessageKey | null>(null);
  /** Bumped by every answer that landed, so a page beside it can re-read what the answer moved. */
  readonly answered = signal(0);
  readonly hidden = computed(() => Math.max(0, this.total() - this.questions().length));

  private readonly pairsService = inject(BankPairsService);
  /** What the matcher made, asks and waits for. Empty on a server a release behind. */
  readonly pairs = signal<BankPairOverview>(NO_PAIRS);
  readonly pairQuestions = computed<readonly BankPairQuestion[]>(() => this.pairs().questions);
  /** Card payments asked about once the wait is over. */
  readonly asks = computed<readonly BankPairWaiting[]>(() =>
    this.pairs().waiting.filter((one) => one.state === 'ASK'),
  );
  /** Card payments still waiting for the bank's side: a label in the ledger, never a question. */
  readonly waitingIds = computed(
    () =>
      new Set(
        this.pairs()
          .waiting.filter((one) => one.state === 'WAITING')
          .map((one) => one.row.transactionId),
      ),
  );
  /** Everything here that needs an answer: Home's count. */
  readonly needsYou = computed(
    () => this.total() + this.pairQuestions().length + this.asks().length,
  );

  constructor() {
    // What this read and every answer leave open is the shell's count too: no read of its own.
    const shell = inject(ShellState);
    effect(() => {
      if (this.loaded()) {
        shell.reportBankQuestions(this.total(), this.pairQuestions().length + this.asks().length);
      }
    });
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    const pairsLoaded = this.loadPairs();
    try {
      const page = await firstValueFrom(this.service.questions());
      this.questions.set(page.content);
      this.total.set(page.totalElements);
      await pairsLoaded;
      this.loaded.set(true);
    } catch (thrown) {
      const error = asApiError(thrown);
      // A server without bank connections has no questions; that is not a failure to show.
      if (isOldServer(error)) {
        this.questions.set([]);
        this.total.set(0);
        await pairsLoaded;
        this.loaded.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }

  async answer(question: BankQuestion, answer: BankAnswer): Promise<void> {
    if (this.busyId() !== null) {
      return;
    }
    this.busyId.set(question.id);
    this.answerError.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(this.service.answer(question.id, answer, question.matchToken));
      this.answered.update((count) => count + 1);
      this.questions.update((all) => all.filter((one) => one.id !== question.id));
      this.total.update((total) => Math.max(0, total - 1));
      this.notice.set(
        question.bankRowId ? `bank.answered.after.${answer}` : `bank.answered.${answer}`,
      );
      if (this.questions().length === 0 && this.total() > 0) {
        await this.load();
      }
    } catch (thrown) {
      const error = asApiError(thrown);
      this.answerError.set(error);
      // Gone, changed or answered elsewhere since it was read: show what is true now.
      if (error.status === 404 || error.status === 409 || error.code === 'bank-match-stale') {
        await this.load();
      }
    } finally {
      this.busyId.set(null);
    }
  }

  /** The matcher's part. A failure, an older server's included, leaves it empty without a word. */
  async loadPairs(): Promise<void> {
    try {
      this.pairs.set(await firstValueFrom(this.pairsService.overview()));
    } catch {
      this.pairs.set(NO_PAIRS);
    }
  }

  /** One tap on a matcher's question: pair with a candidate, or None of these / from outside. */
  async answerPair(
    transactionId: string,
    answer: BankPairAnswer,
    withTransactionId: string | null = null,
  ): Promise<void> {
    await this.pairWrite(transactionId, `bank.pairs.answered.${answer}`, () =>
      this.pairsService.answer(transactionId, answer, withTransactionId),
    );
  }

  /** Undo of a pair the matcher made. */
  async undoPair(id: string): Promise<void> {
    await this.pairWrite(id, 'bank.pairs.undone', () => this.pairsService.undo(id));
  }

  /** Done: the pairs the matcher made leave this list and Home's line. */
  async dismissPaired(): Promise<void> {
    const ids = this.pairs().paired.map((one) => one.id);
    if (ids.length === 0 || this.busyId() !== null) {
      return;
    }
    this.busyId.set('dismiss');
    try {
      await firstValueFrom(this.pairsService.dismiss(ids), { defaultValue: null });
    } catch (thrown) {
      this.answerError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
      await this.loadPairs();
    }
  }

  private async pairWrite(
    busy: string,
    said: MessageKey,
    write: () => Observable<unknown>,
  ): Promise<void> {
    if (this.busyId() !== null) {
      return;
    }
    this.busyId.set(busy);
    this.answerError.set(null);
    this.notice.set(null);
    try {
      await firstValueFrom(write(), { defaultValue: null });
      this.answered.update((count) => count + 1);
      this.notice.set(said);
    } catch (thrown) {
      this.answerError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
      await this.loadPairs();
    }
  }
}
