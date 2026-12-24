import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { BankAnswer, BankQuestion } from './bank.models';
import { BankService } from './bank.service';

/**
 * The open "Same one?" questions, for the questions page and the check-in (rule 25). Provided by
 * the page that uses it. Answers write at once; a stale answer reads the list again.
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
  readonly hidden = computed(() => Math.max(0, this.total() - this.questions().length));

  async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    try {
      const page = await firstValueFrom(this.service.questions());
      this.questions.set(page.content);
      this.total.set(page.totalElements);
      this.loaded.set(true);
    } catch (thrown) {
      const error = asApiError(thrown);
      // A server without bank connections has no questions; that is not a failure to show.
      if (isOldServer(error)) {
        this.questions.set([]);
        this.total.set(0);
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
      // Gone or changed since it was read: show what is true now.
      if (error.status === 404 || error.code === 'bank-match-stale') {
        await this.load();
      }
    } finally {
      this.busyId.set(null);
    }
  }
}
