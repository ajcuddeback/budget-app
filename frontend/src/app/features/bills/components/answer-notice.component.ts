import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { BillMatchNotice } from '../data/bill-matches.store';

/**
 * What a Yes in Needs you did (#176): "Recorded as a payment to Travel Card." or "Counted as the
 * Aug 5, 2026 payment.", the way the bank's *Same one* says "Matched to your entry.", with **Undo**
 * when the answer recorded something that can be taken back. A `VIEWER` answers nothing, so never
 * sees it.
 */
@Component({
  selector: 'app-bill-answer-notice',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="alert alert-success said" role="status">
      <p>{{ notice().text }}</p>
      @if (notice().undo) {
        <button
          type="button"
          class="btn btn-secondary btn-small"
          [disabled]="busy()"
          (click)="undone.emit()"
        >
          {{ 'billMatch.review.undo' | t }}
        </button>
      }
    </div>
  `,
  styles: `
    .said {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
    }
  `,
})
export class BillAnswerNoticeComponent {
  readonly notice = input.required<BillMatchNotice>();
  readonly busy = input(false);
  readonly undone = output<void>();
}
