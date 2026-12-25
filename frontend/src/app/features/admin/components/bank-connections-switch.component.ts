import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { connectionsKeyWarningKey } from '../data/health.models';

/**
 * The bank connections switch (ADR-0077). Presentational, as the other switches: it says what is
 * on, **what the server would ask, of whom, and who decides**, and asks for the change, in the
 * same shape as the others. Where the key comes from is System health's to say. Without a usable
 * key it says why in one line and offers no switch.
 */
@Component({
  selector: 'app-bank-connections-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note" data-testid="bank-connections-state">
        {{ (enabled() ? 'admin.bankConnections.on' : 'admin.bankConnections.off') | t }}
      </p>
      <ul class="sent" data-testid="bank-connections-sent">
        @for (key of sentKeys; track key) {
          <li>{{ key | t }}</li>
        }
      </ul>
      <p class="card-note">{{ 'admin.bankConnections.whenOff' | t }}</p>
      @for (code of warnings(); track code) {
        @if (warningKey(code); as warning) {
          <p class="card-note key-warning" data-testid="bank-connections-warning">
            {{ warning | t }}
          </p>
        }
      }
      <app-error-alert [error]="error()" />
      @if (savedOn() !== null) {
        <div class="alert alert-success" role="status">
          <p>
            {{
              (savedOn() ? 'admin.bankConnections.savedOn' : 'admin.bankConnections.savedOff') | t
            }}
          </p>
        </div>
      }
      @if (configured() || enabled()) {
        <div>
          <button
            type="button"
            [class]="enabled() ? 'btn btn-secondary' : 'btn btn-primary'"
            [disabled]="busy()"
            (click)="toggled.emit(!enabled())"
          >
            {{ (enabled() ? 'admin.bankConnections.turnOff' : 'admin.bankConnections.turnOn') | t }}
          </button>
        </div>
      } @else {
        <p class="card-note" data-testid="bank-connections-no-key">
          {{ 'admin.bankConnections.noKey' | t }}
        </p>
      }
    </div>
  `,
  styles: `
    p {
      margin: 0;
    }
    .sent {
      margin: 0;
      padding-inline-start: var(--space-4);
    }
    .key-warning {
      color: var(--color-accent-text);
    }
  `,
})
export class BankConnectionsSwitchComponent {
  /** Who decides, what is asked, and what it tells the bridge: one plain sentence each. */
  protected readonly sentKeys = [
    'admin.bankConnections.what.who',
    'admin.bankConnections.what.asks',
    'admin.bankConnections.what.readOnly',
  ] as const;

  readonly enabled = input.required<boolean>();
  /** Whether the server has a usable key; without one, there is nothing to turn on. */
  readonly configured = input.required<boolean>();
  /** What is wrong with the key, as codes; a code this client does not know is not shown. */
  readonly warnings = input<readonly string[]>([]);
  protected readonly warningKey = connectionsKeyWarningKey;
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly savedOn = input<boolean | null>(null);

  readonly toggled = output<boolean>();
}
