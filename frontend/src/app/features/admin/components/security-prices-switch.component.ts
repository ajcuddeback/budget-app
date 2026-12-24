import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/**
 * The investment prices switch (ADR-0071). Presentational, as the metal one: it says what is on,
 * **exactly what the server would send, to whom, and what that tells them**, and asks for the
 * change. Without the self-hoster's key it says how to add one and offers no switch.
 */
@Component({
  selector: 'app-security-prices-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note" data-testid="security-prices-state">
        {{ (enabled() ? 'admin.securityPrices.on' : 'admin.securityPrices.off') | t }}
      </p>
      <ul class="sent" data-testid="security-prices-sent">
        @for (key of sentKeys; track key) {
          <li>{{ key | t: { host: source() } }}</li>
        }
      </ul>
      <p class="card-note">{{ 'admin.securityPrices.whenOff' | t }}</p>
      <app-error-alert [error]="error()" />
      @if (savedOn() !== null) {
        <div class="alert alert-success" role="status">
          <p>
            {{ (savedOn() ? 'admin.securityPrices.savedOn' : 'admin.securityPrices.savedOff') | t }}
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
            {{ (enabled() ? 'admin.securityPrices.turnOff' : 'admin.securityPrices.turnOn') | t }}
          </button>
        </div>
      } @else {
        <p class="card-note" data-testid="security-prices-no-key">
          {{ 'admin.securityPrices.noKey' | t }}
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
  `,
})
export class SecurityPricesSwitchComponent {
  /** What is sent, to whom, and what that tells them: one plain sentence each. */
  protected readonly sentKeys = [
    'admin.securityPrices.sent.asks',
    'admin.securityPrices.sent.which',
    'admin.securityPrices.sent.carries',
    'admin.securityPrices.sent.learns',
    'admin.securityPrices.sent.timing',
    'admin.securityPrices.sent.ip',
  ] as const;

  readonly enabled = input.required<boolean>();
  /** Whether a key is set on the server; without one, there is nothing to turn on. */
  readonly configured = input.required<boolean>();
  /** The host, from the server's environment. */
  readonly source = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly savedOn = input<boolean | null>(null);

  readonly toggled = output<boolean>();
}
