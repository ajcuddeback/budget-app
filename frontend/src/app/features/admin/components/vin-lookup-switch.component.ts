import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/**
 * The VIN lookup switch (ADR-0073). Presentational, as the price switches are: it says what is on,
 * **exactly what the server would send, to whom, and when**, and asks for the change.
 */
@Component({
  selector: 'app-vin-lookup-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note" data-testid="vin-lookup-state">
        {{ (enabled() ? 'admin.vinLookup.on' : 'admin.vinLookup.off') | t }}
      </p>
      <ul class="sent" data-testid="vin-lookup-sent">
        @for (key of sentKeys; track key) {
          <li>{{ key | t: { host: source() } }}</li>
        }
      </ul>
      <p class="card-note">{{ 'admin.vinLookup.whenOff' | t }}</p>
      <app-error-alert [error]="error()" />
      @if (savedOn() !== null) {
        <div class="alert alert-success" role="status">
          <p>{{ (savedOn() ? 'admin.vinLookup.savedOn' : 'admin.vinLookup.savedOff') | t }}</p>
        </div>
      }
      <div>
        <button
          type="button"
          [class]="enabled() ? 'btn btn-secondary' : 'btn btn-primary'"
          [disabled]="busy()"
          (click)="toggled.emit(!enabled())"
        >
          {{ (enabled() ? 'admin.vinLookup.turnOff' : 'admin.vinLookup.turnOn') | t }}
        </button>
      </div>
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
export class VinLookupSwitchComponent {
  /** When, what, to whom, and what they see: one plain sentence each. */
  protected readonly sentKeys = [
    'admin.vinLookup.sent.when',
    'admin.vinLookup.sent.who',
    'admin.vinLookup.sent.only',
    'admin.vinLookup.sent.ip',
  ] as const;

  readonly enabled = input.required<boolean>();
  /** The host, from the server's environment. */
  readonly source = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly savedOn = input<boolean | null>(null);

  readonly toggled = output<boolean>();
}
