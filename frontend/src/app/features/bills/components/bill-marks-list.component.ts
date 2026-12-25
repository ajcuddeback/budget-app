import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { BillMark } from '../data/statement-names';

/**
 * The bills marked paid on their own (#163, ADR-0083), each with Undo, in the review of what was
 * matched for you on "Needs you". Home counts them in its one line beside the bank's pairs
 * (ADR-0082). A `VIEWER` reads the list and changes nothing.
 */
@Component({
  selector: 'app-bill-marks-list',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="marks">
      @for (mark of marks(); track mark.id) {
        <li class="mark">
          <span>{{ markText(mark) }}</span>
          @if (canAnswer()) {
            <button
              type="button"
              class="btn btn-secondary btn-small"
              [disabled]="busyId() !== null"
              [attr.aria-label]="'billMatch.review.undoFor' | t: { bill: mark.billName }"
              (click)="undone.emit(mark)"
            >
              {{ 'billMatch.review.undo' | t }}
            </button>
          }
        </li>
      }
    </ul>
  `,
  styles: `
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
export class BillMarksListComponent {
  private readonly i18n = inject(I18nService);

  readonly marks = input.required<readonly BillMark[]>();
  readonly currency = input.required<string>();
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly undone = output<BillMark>();

  protected markText(mark: BillMark): string {
    return this.i18n.t('billMatch.review.item', {
      bill: mark.billName,
      amount: this.i18n.formatMoney(mark.amount, this.currency()),
      account: mark.accountName,
      date: this.i18n.formatDate(mark.date),
    });
  }
}
