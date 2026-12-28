import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../../core/api-error';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../../shared/components/modal.directive';

/** One entry in full, with every word already chosen by the page. */
export interface LogEntryView {
  time: string;
  level: string;
  area: string;
  logger: string;
  thread: string;
  message: string;
  exception: string | null;
  correlationId: string | null;
}

/**
 * One log entry: the full message, the exception summary when there is one, the facts, and
 * "Show everything from this request". A native modal `<dialog>` (focus moved in, trapped, and
 * handed back to the row that opened it; Escape closes it).
 *
 * All of it is the server's text, interpolated. `white-space: pre-wrap` keeps an exception
 * summary's lines, and `overflow-wrap: anywhere` breaks a 2,000-character run with no space.
 */
@Component({
  selector: 'app-log-entry-dialog',
  imports: [TranslatePipe, ModalDirective, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog
      appModal
      class="dialog log-dialog"
      aria-labelledby="log-entry-title"
      (dismissed)="closed.emit()"
    >
      <h2 class="card-title" id="log-entry-title" tabindex="-1" autofocus>
        {{ 'logs.entry.heading' | t }}
      </h2>
      <div class="stack">
        @if (error(); as failure) {
          <app-error-alert [error]="failure" />
        } @else if (entry(); as e) {
          <section aria-labelledby="log-entry-message">
            <h3 class="label" id="log-entry-message">{{ 'logs.entry.message' | t }}</h3>
            <p class="text" dir="auto">{{ e.message }}</p>
          </section>
          @if (e.exception) {
            <section aria-labelledby="log-entry-exception">
              <h3 class="label" id="log-entry-exception">{{ 'logs.entry.exception' | t }}</h3>
              <!-- Scrolls on its own when long, so it takes focus: a keyboard can scroll it too. -->
              <pre class="text exception" tabindex="0" aria-labelledby="log-entry-exception">{{
                e.exception
              }}</pre>
            </section>
          }
          <dl class="facts">
            <div>
              <dt>{{ 'logs.entry.time' | t }}</dt>
              <dd>{{ e.time }}</dd>
            </div>
            <div>
              <dt>{{ 'logs.entry.level' | t }}</dt>
              <dd>{{ e.level }}</dd>
            </div>
            <div>
              <dt>{{ 'logs.entry.area' | t }}</dt>
              <dd>{{ e.area }}</dd>
            </div>
            <div>
              <dt>{{ 'logs.entry.logger' | t }}</dt>
              <dd>{{ e.logger }}</dd>
            </div>
            <div>
              <dt>{{ 'logs.entry.thread' | t }}</dt>
              <dd>{{ e.thread }}</dd>
            </div>
            <div>
              <dt>{{ 'logs.entry.correlationId' | t }}</dt>
              <dd>{{ e.correlationId ?? ('logs.entry.noCorrelationId' | t) }}</dd>
            </div>
          </dl>
        } @else {
          <p role="status">{{ 'common.loading' | t }}</p>
        }
      </div>
      <div class="dialog-actions">
        @if (entry()?.correlationId; as id) {
          <button type="button" class="btn btn-primary" (click)="showRequest.emit(id)">
            {{ 'logs.entry.showRequest' | t }}
          </button>
        }
        <button type="button" class="btn btn-secondary" (click)="closed.emit()">
          {{ 'logs.entry.close' | t }}
        </button>
      </div>
    </dialog>
  `,
  styles: `
    .log-dialog {
      inline-size: min(48rem, calc(100vw - var(--space-6)));
    }

    .label {
      margin: 0 0 var(--space-1);
      font-family: var(--font-body);
      font-size: 0.875rem;
      font-weight: 600;
      color: var(--color-muted);
    }

    .text {
      margin: 0;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }

    .exception {
      max-block-size: 16rem;
      overflow: auto;
      padding: var(--space-3);
      font-size: 0.875rem;
      tab-size: 2;
      background: var(--color-bg);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
    }

    .facts {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
      gap: var(--space-3) var(--space-6);
      margin: 0;
    }

    .facts dt {
      color: var(--color-muted);
      font-size: 0.875rem;
    }

    .facts dd {
      margin: 0;
      font-weight: 600;
      overflow-wrap: anywhere;
    }
  `,
})
export class LogEntryDialogComponent {
  /** `null` while it loads. */
  readonly entry = input<LogEntryView | null>(null);
  readonly error = input<ApiError | null>(null);

  readonly closed = output<void>();
  readonly showRequest = output<string>();
}
