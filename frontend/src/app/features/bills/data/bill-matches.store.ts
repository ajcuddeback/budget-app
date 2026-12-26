import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { BillAsk, BillMark, CardExtraAsk, StatementNamesService } from './statement-names';

/**
 * What statement names marked and ask (#163): Home's one "marked N bills paid" line, and the bill
 * questions in the one Needs you list. Provided by the page that uses it. Answers write at once; a
 * stale answer reads the list again. A server without the route has nothing to say.
 */
@Injectable()
export class BillMatchesStore {
  private readonly service = inject(StatementNamesService);

  readonly loaded = signal(false);
  readonly asks = signal<readonly BillAsk[]>([]);
  /** Card payments asked about (#172), in the same Needs you. */
  readonly cardAsks = signal<readonly CardExtraAsk[]>([]);
  /** Every question waiting: the bills' and the card payments'. */
  readonly asksTotal = signal(0);
  readonly marked = signal<readonly BillMark[]>([]);
  readonly currency = signal('');
  readonly loadError = signal<ApiError | null>(null);
  readonly answerError = signal<ApiError | null>(null);
  readonly busyId = signal<string | null>(null);

  readonly hasAnything = computed(() => this.asksTotal() > 0 || this.marked().length > 0);

  async load(): Promise<void> {
    this.loadError.set(null);
    try {
      const inbox = await firstValueFrom(this.service.inbox());
      this.asks.set(inbox.asks);
      this.cardAsks.set(inbox.cardExtras ?? []);
      this.asksTotal.set(inbox.asksTotal + (inbox.cardExtras?.length ?? 0));
      this.marked.set(inbox.marked);
      this.currency.set(inbox.currency);
    } catch (thrown) {
      const error = asApiError(thrown);
      if (!isOldServer(error)) {
        this.loadError.set(error);
      }
      this.asks.set([]);
      this.cardAsks.set([]);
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

  private async write(id: string, call: () => Observable<void>): Promise<void> {
    if (this.busyId() !== null) {
      return;
    }
    this.busyId.set(id);
    this.answerError.set(null);
    try {
      await firstValueFrom(call());
    } catch (thrown) {
      this.answerError.set(asApiError(thrown));
    } finally {
      this.busyId.set(null);
    }
    await this.load();
  }
}
