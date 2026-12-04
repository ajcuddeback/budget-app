import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { TermsHistoryComponent } from '../../../shared/components/terms-history.component';
import { TermsHistoryRow } from '../../../shared/terms-history';

/**
 * A bill's amount history, to read and nothing else (ADR-0056).
 *
 * What a `VIEWER` gets in place of the edit dialog: the same rows, with no form and no Remove.
 * Presentational — the page fetches the rows and hands them over. `null` rows mean the server keeps
 * no history (a release behind) and the dialog says so rather than showing an empty list.
 */
@Component({
  selector: 'app-bill-history-dialog',
  imports: [TranslatePipe, ModalDirective, TermsHistoryComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog
      appModal
      class="dialog"
      aria-labelledby="bill-history-title"
      (dismissed)="closed.emit()"
    >
      <div class="stack">
        <h2 class="card-title" id="bill-history-title">{{ 'terms.bill.heading' | t }}</h2>
        <p class="card-note" dir="auto">{{ name() }}</p>
        @if (terms(); as rows) {
          <p class="field-hint">{{ 'terms.bill.lede' | t }}</p>
          <app-terms-history [rows]="rows" [label]="'terms.bill.heading' | t" />
          @if (rows.length < 2) {
            <p class="field-hint">{{ 'terms.none.yet' | t }}</p>
          }
        } @else {
          <p class="field-hint">{{ 'terms.unavailable' | t }}</p>
        }
        <div class="cluster dialog-actions">
          <button type="button" class="btn btn-secondary" (click)="closed.emit()">
            {{ 'common.close' | t }}
          </button>
        </div>
      </div>
    </dialog>
  `,
})
export class BillHistoryDialogComponent {
  readonly name = input.required<string>();
  readonly terms = input<readonly TermsHistoryRow[] | null>(null);
  readonly closed = output<void>();
}
