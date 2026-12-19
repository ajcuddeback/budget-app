import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';

/** One field the apply will write, already in words: real value, then the new one. */
export interface ApplyRow {
  label: string;
  from: string | null;
  to: string;
}

/**
 * "This is exactly what will be written to your real budget." Presentational: the page reads the
 * real item, words every row and owns the request. It sends nothing itself.
 */
@Component({
  selector: 'app-apply-dialog',
  imports: [TranslatePipe, ModalDirective, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog appModal class="dialog" aria-labelledby="apply-title" (dismissed)="closed.emit()">
      <div class="stack">
        <h2 class="card-title" id="apply-title">{{ heading() }}</h2>
        <p>{{ summary() }}</p>

        @if (notice(); as said) {
          <div class="alert" role="alert">
            <p>{{ said }}</p>
          </div>
        }
        @if (warning(); as warned) {
          <p class="apply-warning" role="note">{{ warned }}</p>
        }
        <app-error-alert [error]="error()" />

        @if (rows().length > 0) {
          <dl class="apply-rows">
            @for (row of rows(); track row.label) {
              <div class="apply-row">
                <dt>{{ row.label }}</dt>
                <dd>
                  @if (row.from !== null) {
                    <span class="muted">{{ row.from }}</span>
                    <span aria-hidden="true"> &rarr; </span>
                    <span class="visually-hidden">{{ 'planner.apply.to' | t }}</span>
                  }
                  <strong>{{ row.to }}</strong>
                </dd>
              </div>
            }
          </dl>
        }

        <div class="cluster dialog-actions">
          <button
            type="button"
            class="btn btn-primary"
            [disabled]="busy() || !canConfirm()"
            (click)="confirmed.emit()"
          >
            {{ (busy() ? 'common.saving' : 'planner.apply.confirm') | t }}
          </button>
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="closed.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
        </div>
      </div>
    </dialog>
  `,
  styles: `
    .apply-warning {
      margin: 0;
      padding: var(--space-3);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-md);
      background: var(--color-surface);
    }
    .apply-rows {
      margin: 0;
      display: grid;
      gap: var(--space-2);
    }
    .apply-row {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      gap: var(--space-2) var(--space-4);
      padding-block: var(--space-2);
      border-block-end: 1px solid var(--color-divider);
    }
    .apply-row dd {
      margin: 0;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class ApplyDialogComponent {
  readonly heading = input.required<string>();
  readonly summary = input.required<string>();
  readonly rows = input<readonly ApplyRow[]>([]);
  /** A short reason to look again: the real plan moved, or the target is gone. */
  readonly notice = input<string | null>(null);
  /** What the real budget keeps doing after this apply, e.g. a debt's minimum still counting. */
  readonly warning = input<string | null>(null);
  readonly canConfirm = input(true);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly confirmed = output<void>();
  readonly closed = output<void>();
}
