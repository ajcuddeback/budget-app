import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { DateTimePipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ImportCardRule } from '../../import/data/import.models';

/**
 * The payee text an import has learned to suggest this card for (#65).
 *
 * Presentational. A rule only ever pre-selects a card on the import review; nothing is applied
 * unseen. A `VIEWER` reads the list and is offered no Remove (the server refuses them anyway).
 * The pattern is text from somebody's bank statement: interpolated, never HTML, and isolated.
 */
@Component({
  selector: 'app-card-import-rules',
  imports: [TranslatePipe, DateTimePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card stack" aria-labelledby="card-rules-heading" data-testid="card-rules">
      <h2 class="card-title" id="card-rules-heading">{{ 'card.rules.heading' | t }}</h2>
      <p class="small muted">{{ 'card.rules.intro' | t }}</p>
      @if (rules().length === 0) {
        <p class="muted" data-testid="card-rules-empty">{{ 'card.rules.empty' | t }}</p>
      } @else {
        <ul class="rows">
          @for (rule of rules(); track rule.id) {
            <li class="row">
              <div class="row-main">
                <span class="row-title"
                  ><bdi dir="auto">{{ rule.pattern }}</bdi></span
                >
                <span class="row-sub">{{
                  'card.rules.saved' | t: { date: (rule.createdAt | dateTime) }
                }}</span>
              </div>
              @if (canWrite()) {
                <div class="row-actions">
                  <button
                    type="button"
                    class="btn btn-secondary btn-small"
                    [disabled]="busy()"
                    (click)="removed.emit(rule)"
                  >
                    {{ 'card.rules.remove' | t }}
                    <span class="visually-hidden"
                      ><bdi dir="auto">{{ rule.pattern }}</bdi></span
                    >
                  </button>
                </div>
              }
            </li>
          }
        </ul>
      }
    </section>
  `,
})
export class CardImportRulesComponent {
  readonly rules = input.required<readonly ImportCardRule[]>();
  readonly canWrite = input.required<boolean>();
  readonly busy = input(false);

  readonly removed = output<ImportCardRule>();
}
