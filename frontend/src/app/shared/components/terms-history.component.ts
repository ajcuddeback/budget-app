import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { TranslatePipe } from '../../core/i18n/t.pipe';
import { TermsHistoryRow } from '../terms-history';

/**
 * The list both histories share: newest first, each row saying what changed, with **Remove** on
 * the rows that may go. Presentational: it shows and reports; the page asks and removes.
 */
@Component({
  selector: 'app-terms-history',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="rows" [attr.aria-label]="label()">
      @for (row of rows(); track row.id) {
        <li class="row">
          <span class="row-main">
            <span class="row-title">{{ row.from }}</span>
            @if (row.changes.length > 0) {
              <span class="row-sub">{{ row.changes.join(' · ') }}</span>
            }
          </span>
          @if (row.removable && canRemove()) {
            <button
              type="button"
              class="btn btn-secondary btn-small"
              [disabled]="busy()"
              [attr.aria-label]="'terms.removeLabel' | t: { from: row.from }"
              (click)="removed.emit(row.id)"
            >
              {{ 'terms.remove' | t }}
            </button>
          }
        </li>
      }
    </ul>
  `,
})
export class TermsHistoryComponent {
  /** Newest first. */
  readonly rows = input.required<readonly TermsHistoryRow[]>();
  readonly label = input.required<string>();
  /** A `VIEWER` reads the history and never sees Remove. */
  readonly canRemove = input(false);
  readonly busy = input(false);

  /** The id of the row somebody asked to remove. */
  readonly removed = output<string>();
}
