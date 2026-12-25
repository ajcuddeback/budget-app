import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { BillMatchesStore } from '../data/bill-matches.store';
import { BillMark } from '../data/statement-names';

/**
 * Home's one quiet line for bills marked paid on their own (#163, ADR-0083): *"Budget Owl marked
 * 2 bills paid · Review"*. Review lists each with Undo; Done clears the line. Nothing shows when
 * nothing was marked, or against a server without it. A `VIEWER` reads the list and changes
 * nothing.
 */
@Component({
  selector: 'app-bill-marks-line',
  imports: [TranslatePipe, ModalDirective, ErrorAlertComponent],
  providers: [BillMatchesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (store.marked().length > 0) {
      <p class="card line" role="status">
        <span>{{ lineText() }}</span>
        <button type="button" class="btn btn-secondary btn-small" (click)="open.set(true)">
          {{ 'billMatch.home.review' | t }}
        </button>
      </p>
    }
    @if (open()) {
      <dialog
        appModal
        class="dialog"
        aria-labelledby="bill-marks-title"
        (dismissed)="open.set(false)"
      >
        <div class="stack">
          <h2 class="card-title" id="bill-marks-title">{{ 'billMatch.review.title' | t }}</h2>
          <app-error-alert [error]="store.answerError()" />
          <ul class="marks">
            @for (mark of store.marked(); track mark.id) {
              <li class="mark">
                <span>{{ markText(mark) }}</span>
                @if (canWrite()) {
                  <button
                    type="button"
                    class="btn btn-secondary btn-small"
                    [disabled]="store.busyId() !== null"
                    [attr.aria-label]="'billMatch.review.undoFor' | t: { bill: mark.billName }"
                    (click)="store.undo(mark)"
                  >
                    {{ 'billMatch.review.undo' | t }}
                  </button>
                }
              </li>
            } @empty {
              <li class="mark">{{ 'billMatch.review.empty' | t }}</li>
            }
          </ul>
          <div class="cluster dialog-actions">
            <button
              type="button"
              class="btn btn-primary"
              [disabled]="store.busyId() !== null"
              (click)="done()"
            >
              {{ 'billMatch.review.done' | t }}
            </button>
          </div>
        </div>
      </dialog>
    }
  `,
  styles: `
    .line {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
      margin: 0;
    }
    .marks {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .mark {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
      padding-block: var(--space-3);
      border-block-end: 1px solid var(--color-divider);
      overflow-wrap: anywhere;
    }
    .mark:last-child {
      border-block-end: 0;
    }
  `,
})
export class BillMarksLineComponent {
  protected readonly store = inject(BillMatchesStore);
  private readonly i18n = inject(I18nService);
  private readonly auth = inject(AuthService);

  protected readonly open = signal(false);
  protected readonly canWrite = computed(() => this.auth.membership()?.role !== 'VIEWER');

  protected readonly lineText = computed(() => {
    const count = this.store.marked().length;
    return count === 1
      ? this.i18n.t('billMatch.home.markedOne')
      : this.i18n.t('billMatch.home.marked', { count });
  });

  constructor() {
    void this.store.load();
  }

  protected markText(mark: BillMark): string {
    return this.i18n.t('billMatch.review.item', {
      bill: mark.billName,
      amount: this.i18n.formatMoney(mark.amount, this.store.currency()),
      account: mark.accountName,
      date: this.i18n.formatDate(mark.date),
    });
  }

  /** Done: a member clears the line; a viewer only closes the list. */
  protected async done(): Promise<void> {
    if (this.canWrite()) {
      await this.store.reviewed();
    }
    this.open.set(false);
  }
}
