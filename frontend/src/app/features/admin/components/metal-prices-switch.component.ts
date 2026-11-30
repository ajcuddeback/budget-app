import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/**
 * The live metal prices switch (ADR-0050). Presentational: it says what is on, **exactly what the
 * server would send and to whom**, and asks for the change. The sentence is shown whether the
 * switch is on or off, so nobody turns it on without having read it.
 */
@Component({
  selector: 'app-metal-prices-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note">
        {{ (enabled() ? 'admin.metalPrices.on' : 'admin.metalPrices.off') | t }}
      </p>
      <p>{{ 'admin.metalPrices.whatIsSent' | t: { host: source() } }}</p>
      <p class="card-note">{{ 'admin.metalPrices.whenOff' | t }}</p>
      <app-error-alert [error]="error()" />
      @if (savedOn() !== null) {
        <div class="alert alert-success" role="status">
          <p>{{ (savedOn() ? 'admin.metalPrices.savedOn' : 'admin.metalPrices.savedOff') | t }}</p>
        </div>
      }
      <div>
        <button
          type="button"
          [class]="enabled() ? 'btn btn-secondary' : 'btn btn-primary'"
          [disabled]="busy()"
          (click)="toggled.emit(!enabled())"
        >
          {{ (enabled() ? 'admin.metalPrices.turnOff' : 'admin.metalPrices.turnOn') | t }}
        </button>
      </div>
    </div>
  `,
  styles: `
    p {
      margin: 0;
    }
  `,
})
export class MetalPricesSwitchComponent {
  readonly enabled = input.required<boolean>();
  /** The host, from the server's environment. */
  readonly source = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** What the last save left the switch at, for the notice; `null` before any save. */
  readonly savedOn = input<boolean | null>(null);

  readonly toggled = output<boolean>();
}
