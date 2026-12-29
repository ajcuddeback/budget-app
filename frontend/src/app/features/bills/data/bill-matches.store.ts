import { Injectable, computed, effect, inject, signal } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { ShellState } from '../../../core/shell/shell-state.service';
import { TransfersService } from '../../transactions/data/transfers.service';
import {
  BillAsk,
  BillMark,
  CardExtraAsk,
  CardPaymentAsk,
  ClaimAsk,
  HeldAsk,
  StatementNamesService,
  billQuestionCount,
} from './statement-names';

/**
 * What an answer did, in words, and how to take it back when it can be (#176): Yes to "Was this a
 * payment to {card}?" and to "Was your payment on the 3rd the 19th's?". Shown the way the bank's
 * "Same one" answer is ("Matched to your entry.").
 */
export interface BillMatchNotice {
  text: string;
  undo: (() => Observable<unknown>) | null;
  /** What Undo says once done; "Undone." when not given. */
  undone?: string;
}

/**
 * What statement names marked and ask (#163): Home's one "marked N bills paid" line, and the bill
 * questions in the one Needs you list. Provided by the page that uses it. Answers write at once; a
 * stale answer reads the list again. A server without the route has nothing to say.
 */
@Injectable()
export class BillMatchesStore {
  private readonly service = inject(StatementNamesService);
  private readonly transfers = inject(TransfersService);
  private readonly i18n = inject(I18nService);

  readonly loaded = signal(false);
  readonly asks = signal<readonly BillAsk[]>([]);
  /** Card payments asked about (#172), in the same Needs you. */
  readonly cardAsks = signal<readonly CardExtraAsk[]>([]);
  /** "Was this a payment to {card}?" (#176, G11), in the same Needs you. */
  readonly cardPaymentAsks = signal<readonly CardPaymentAsk[]>([]);
  /** "Was your payment on the 3rd the 19th's?" (#176), in the same Needs you. */
  readonly claimAsks = signal<readonly ClaimAsk[]>([]);
  /** "Your bank paid … Record it on {debt}?" (#176), in the same Needs you. */
  readonly heldAsks = signal<readonly HeldAsk[]>([]);
  /** Every question waiting: the bills' and the card payments'. */
  readonly asksTotal = signal(0);
  readonly marked = signal<readonly BillMark[]>([]);
  readonly currency = signal('');
  readonly loadError = signal<ApiError | null>(null);
  readonly answerError = signal<ApiError | null>(null);
  readonly busyId = signal<string | null>(null);
  /** What the last answer did, with its Undo; cleared by the next write. */
  readonly notice = signal<BillMatchNotice | null>(null);
  /** Bumped by every answer that landed, so a page beside it can re-read what the answer moved. */
  readonly answered = signal(0);

  readonly hasAnything = computed(() => this.asksTotal() > 0 || this.marked().length > 0);

  constructor() {
    // What this read and every answer leave open is the shell's count too: no read of its own.
    const shell = inject(ShellState);
    effect(() => {
      if (this.loaded() && this.loadError() === null) {
        shell.reportBillQuestions(this.asksTotal());
      }
    });
  }

  async load(): Promise<void> {
    this.loadError.set(null);
    try {
      const inbox = await firstValueFrom(this.service.inbox());
      this.asks.set(inbox.asks);
      this.cardAsks.set(inbox.cardExtras ?? []);
      this.cardPaymentAsks.set(inbox.cardPaymentAsks ?? []);
      this.claimAsks.set(inbox.claimAsks ?? []);
      this.heldAsks.set(inbox.heldAsks ?? []);
      this.asksTotal.set(billQuestionCount(inbox));
      this.marked.set(inbox.marked);
      this.currency.set(inbox.currency);
    } catch (thrown) {
      const error = asApiError(thrown);
      if (!isOldServer(error)) {
        this.loadError.set(error);
      }
      this.asks.set([]);
      this.cardAsks.set([]);
      this.cardPaymentAsks.set([]);
      this.claimAsks.set([]);
      this.heldAsks.set([]);
      this.asksTotal.set(0);
      this.marked.set([]);
    } finally {
      this.loaded.set(true);
    }
  }

  markPaid(ask: BillAsk, billId: string, dueDate: string, countExtra?: boolean): Promise<void> {
    return this.write(ask.id, () => this.service.markPaid(ask.id, billId, dueDate, countExtra));
  }

  /** "Count the extra?" about a card payment: Yes or No. Nothing moves either way. */
  countCardExtra(ask: CardExtraAsk, count: boolean): Promise<void> {
    return this.write(ask.transferGroupId, () => this.service.countCardExtra(ask, count));
  }

  /**
   * "Was this a payment to {card}?": a card is Yes, recorded through Pay a card with the bank's row;
   * null is No. Undo is the card payment's own, on the card's page.
   */
  answerCardPayment(ask: CardPaymentAsk, cardId: string | null): Promise<void> {
    if (cardId === null) {
      return this.write(ask.transactionId, () => this.service.notACardPayment(ask));
    }
    const card = ask.cards.find((one) => one.cardId === cardId)?.cardName ?? '';
    return this.write(
      ask.transactionId,
      () => this.service.payCardFromRow(ask, cardId),
      (transferGroupId) => ({
        text: this.i18n.t('billMatch.cardPayment.done', { card }),
        undo:
          typeof transferGroupId === 'string' ? () => this.transfers.remove(transferGroupId) : null,
      }),
    );
  }

  /** "Yes, that was it" (true) or "No, this is another one" (false). */
  answerClaim(ask: ClaimAsk, same: boolean): Promise<void> {
    if (!same) {
      return this.write(ask.occurrenceId, () => this.service.claimNo(ask));
    }
    return this.write(
      ask.occurrenceId,
      () => this.service.claimYes(ask),
      () => ({
        text: this.i18n.t('billMatch.claim.done', { date: this.i18n.formatDate(ask.dueDate) }),
        undo: () => this.service.unclaim(ask),
      }),
    );
  }

  /** Takes back what the last answer recorded, and only that. */
  undoAnswer(): Promise<void> {
    const notice = this.notice();
    const undo = notice?.undo;
    if (!undo) {
      return Promise.resolve();
    }
    return this.write('undo-answer', undo, () => ({
      text: notice?.undone ?? this.i18n.t('billMatch.answer.undone'),
      undo: null,
    }));
  }

  /** "Yes, record it" (true) or "No, leave the debt as is" (false). */
  answerHeld(ask: HeldAsk, record: boolean): Promise<void> {
    if (!record) {
      // Nothing was recorded, so there is nothing to undo.
      return this.write(
        ask.occurrenceId,
        () => this.service.leaveHeld(ask),
        () => ({ text: this.i18n.t('billMatch.held.left'), undo: null }),
      );
    }
    return this.write(
      ask.occurrenceId,
      () => this.service.recordHeld(ask),
      (paymentId) => ({
        text: this.i18n.t('billMatch.held.recorded', { debt: ask.debtName }),
        undo:
          typeof paymentId === 'string'
            ? () => this.service.deleteHeldPayment(ask, paymentId)
            : null,
        // The server spends the date's hold, so it is not asked about again.
        undone: this.i18n.t('billMatch.held.undone'),
      }),
    );
  }

  notThisBill(ask: BillAsk): Promise<void> {
    return this.write(ask.id, () => this.service.notThisBill(ask.id));
  }

  undo(mark: BillMark): Promise<void> {
    return this.write(mark.id, () => this.service.undo(mark.id));
  }

  /** Done: the marks listed leave Home. */
  async reviewed(): Promise<void> {
    const ids = this.marked().map((one) => one.id);
    if (ids.length === 0) {
      return;
    }
    await this.write('reviewed', () => this.service.reviewed(ids));
  }

  private async write<T>(
    id: string,
    call: () => Observable<T>,
    said?: (answer: T | null) => BillMatchNotice,
  ): Promise<void> {
    if (this.busyId() !== null) {
      return;
    }
    this.busyId.set(id);
    this.answerError.set(null);
    this.notice.set(null);
    try {
      const answer = await firstValueFrom(call(), { defaultValue: null });
      this.answered.update((count) => count + 1);
      if (said) {
        this.notice.set(said(answer));
      }
    } catch (thrown) {
      this.answerError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
    }
    await this.load();
  }
}
