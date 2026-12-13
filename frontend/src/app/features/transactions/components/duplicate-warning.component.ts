import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { DuplicateMatch } from '../data/plan-link.models';

/**
 * "Already recorded?" (#115): the rows that look like the one about to be saved, before it is.
 *
 * Advisory. It lists what the server found and offers two ways out: save anyway, or go back to the
 * form untouched. Presentational: inputs in, outputs out.
 */
@Component({
  selector: 'app-duplicate-warning',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe, ModalDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog
      class="dialog"
      appModal
      aria-labelledby="duplicate-title"
      (dismissed)="cancelled.emit()"
    >
      <div class="stack">
        <h2 class="card-title" id="duplicate-title">{{ 'transactions.duplicateTitle' | t }}</h2>
        <p>{{ 'transactions.duplicateLede' | t }}</p>
        <ul class="duplicate-list">
          @for (match of matches(); track match.id) {
            <li>
              {{ match.date | dateOnly }},
              <bdi dir="auto">{{ match.payeeName ?? match.accountName }}</bdi>,
              {{ match.amount | money: match.currency }}
            </li>
          }
        </ul>
        <div class="cluster dialog-actions">
          <button
            type="button"
            class="btn btn-primary"
            [disabled]="busy()"
            (click)="confirmed.emit()"
          >
            {{ (busy() ? 'common.saving' : 'transactions.duplicateSaveAnyway') | t }}
          </button>
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="cancelled.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
        </div>
      </div>
    </dialog>
  `,
  styles: `
    .duplicate-list {
      margin: 0;
      padding-inline-start: var(--space-6);
    }
  `,
})
export class DuplicateWarningComponent {
  readonly matches = input.required<readonly DuplicateMatch[]>();
  readonly busy = input(false);

  readonly confirmed = output<void>();
  readonly cancelled = output<void>();
}
