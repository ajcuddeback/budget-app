import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { magnitude } from '../../../core/money';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { isNegative } from '../../bills/data/bills.models';
import { Envelope, EnvelopeEntry, entrySourceKey } from '../data/envelope.models';

/**
 * An envelope opened from its card: what is left as the headline, the running total under it, the
 * log with every row's source said, and the envelope's own actions. Presentational: the page
 * fetches the log and does every write.
 */
@Component({
  selector: 'app-envelope-log',
  imports: [DateOnlyPipe, MoneyPipe, ModalDirective, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let e = envelope();
    <dialog
      appModal
      class="dialog"
      aria-labelledby="envelope-log-title"
      (dismissed)="closed.emit()"
    >
      <div class="stack">
        <div class="cluster head">
          <h2 class="card-title" id="envelope-log-title" dir="auto">{{ e.name }}</h2>
          <button
            type="button"
            class="btn btn-secondary btn-small"
            [attr.aria-label]="'budget.log.close' | t: { name: e.name }"
            (click)="closed.emit()"
          >
            {{ 'common.close' | t }}
          </button>
        </div>

        <p class="figure" [class.is-over]="over()">
          @if (over()) {
            {{ 'budget.card.overBy' | t: { amount: magnitude(e.remaining) | money: e.currency } }}
          } @else {
            {{ e.remaining | money: e.currency }} {{ 'envelopes.left' | t }}
          }
        </p>
        <p class="card-note">
          {{
            'budget.card.spentOf'
              | t: { spent: e.spent | money: e.currency, amount: e.amount | money: e.currency }
          }}
        </p>
        @if (repeatsLabel(); as repeats) {
          <p class="card-note">{{ repeats }}</p>
        }

        @if (canWrite()) {
          <div class="cluster">
            <button
              type="button"
              class="btn btn-primary"
              [disabled]="busy()"
              (click)="logSpend.emit()"
            >
              {{ 'envelopes.logSpend' | t }}
            </button>
            <button
              type="button"
              class="btn btn-secondary"
              [disabled]="busy()"
              (click)="edit.emit()"
            >
              {{ 'common.edit' | t }}
            </button>
            @if (repeatsOn()) {
              <button
                type="button"
                class="btn btn-secondary"
                [disabled]="busy()"
                (click)="stopRepeating.emit()"
              >
                {{ 'envelopes.stopRepeating' | t }}
              </button>
            }
            <button
              type="button"
              class="btn btn-secondary"
              [disabled]="busy()"
              (click)="archive.emit()"
            >
              {{ 'envelopes.archive' | t }}
            </button>
            <button
              type="button"
              class="btn btn-danger"
              [disabled]="busy()"
              (click)="remove.emit()"
            >
              {{ 'common.delete' | t }}
            </button>
          </div>
        }

        @if (loading()) {
          <p role="status">{{ 'common.loading' | t }}</p>
        } @else if (entries().length === 0) {
          <p class="field-hint">{{ 'envelopes.logEmpty' | t }}</p>
        } @else {
          <ul class="log">
            @for (entry of entries(); track entry.id) {
              <li class="log-row">
                <span class="log-amount">{{ entry.amount | money: entry.currency }}</span>
                <span class="log-meta">
                  <span>{{ entry.date | dateOnly }}</span>
                  @if (entry.payeeName) {
                    <span aria-hidden="true">·</span>
                    <span>{{ entry.payeeName }}</span>
                  }
                  <span aria-hidden="true">·</span>
                  <!-- Said on every row: a figure typed and one taken from a transaction are
                       different kinds of claim. -->
                  <span class="badge">{{ sourceKey(entry.source) | t }}</span>
                  @if (entry.transactionId && entry.paidFromAccountName) {
                    <span aria-hidden="true">·</span>
                    <a
                      class="link"
                      routerLink="/transactions"
                      [queryParams]="{ transaction: entry.transactionId }"
                      >{{ 'moneyFlow.paidFrom' | t: { account: entry.paidFromAccountName } }}</a
                    >
                  }
                </span>
                @if (entry.note) {
                  <span class="log-note">{{ entry.note }}</span>
                }
                @if (canWrite()) {
                  <span class="cluster">
                    <button
                      type="button"
                      class="btn btn-secondary btn-small"
                      [disabled]="busy()"
                      (click)="editEntry.emit(entry)"
                    >
                      {{ 'common.edit' | t }}
                    </button>
                    <button
                      type="button"
                      class="btn btn-danger btn-small"
                      [disabled]="busy()"
                      (click)="removeEntry.emit(entry)"
                    >
                      {{ 'common.delete' | t }}
                    </button>
                  </span>
                }
              </li>
            }
          </ul>
        }
      </div>
    </dialog>
  `,
  styles: `
    .head {
      justify-content: space-between;
    }

    .head .card-title {
      margin: 0;
    }

    .figure {
      margin: 0;
      font-family: var(--font-display);
      font-size: var(--text-title);
      font-weight: var(--weight-display);
    }

    .figure.is-over {
      color: var(--negative);
    }

    .log {
      display: grid;
      gap: var(--space-3);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .log-row {
      display: grid;
      gap: var(--space-1);
      padding-block-end: var(--space-3);
      border-block-end: 1px solid var(--line);
    }

    .log-amount {
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
    }

    .log-meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
      font-size: var(--text-small);
      color: var(--ink-2);
    }

    .log-note {
      font-size: var(--text-small);
      color: var(--ink-2);
    }
  `,
})
export class EnvelopeLogComponent {
  readonly envelope = input.required<Envelope>();
  readonly entries = input.required<readonly EnvelopeEntry[]>();
  readonly loading = input(false);
  readonly canWrite = input(false);
  readonly busy = input(false);
  /** *Repeats every month* or *Repeats until March 2027*; `null` for a single month. */
  readonly repeatsLabel = input<string | null>(null);
  /** Whether later months follow this one, so there is a repeat to stop. */
  readonly repeatsOn = input(false);

  readonly logSpend = output();
  readonly edit = output();
  readonly stopRepeating = output();
  readonly archive = output();
  readonly remove = output();
  readonly editEntry = output<EnvelopeEntry>();
  readonly removeEntry = output<EnvelopeEntry>();
  readonly closed = output();

  protected readonly magnitude = magnitude;
  protected readonly sourceKey = entrySourceKey;
  protected readonly over = computed(() => isNegative(this.envelope().remaining));
}
