import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/**
 * The house price index switch (ADR-0072). Presentational: it says what is on, **exactly what the
 * server downloads, from whom, and that nothing is sent**, and asks for the change. The sentences
 * show whether the switch is on or off, so nobody turns it on without having read them.
 */
@Component({
  selector: 'app-house-price-index-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note">
        {{ (enabled() ? 'admin.housePriceIndex.on' : 'admin.housePriceIndex.off') | t }}
      </p>
      <ul class="facts">
        <li>{{ 'admin.housePriceIndex.whatIsSent' | t: { host: source() } }}</li>
        <li>{{ 'admin.housePriceIndex.public' | t }}</li>
        <li>{{ 'admin.housePriceIndex.ip' | t: { host: source() } }}</li>
      </ul>
      <p class="card-note">{{ 'admin.housePriceIndex.whenOff' | t }}</p>
      @if (enabled()) {
        <p class="card-note">
          @if (loadedAt(); as loaded) {
            {{ 'admin.housePriceIndex.loadedAt' | t: { date: loaded } }}
          } @else {
            {{ 'admin.housePriceIndex.notLoaded' | t }}
          }
        </p>
      }
      <app-error-alert [error]="error()" />
      @if (savedOn() !== null) {
        <div class="alert alert-success" role="status">
          <p>
            {{
              (savedOn() ? 'admin.housePriceIndex.savedOn' : 'admin.housePriceIndex.savedOff') | t
            }}
          </p>
        </div>
      }
      <div>
        <button
          type="button"
          [class]="enabled() ? 'btn btn-secondary' : 'btn btn-primary'"
          [disabled]="busy()"
          (click)="toggled.emit(!enabled())"
        >
          {{ (enabled() ? 'admin.housePriceIndex.turnOff' : 'admin.housePriceIndex.turnOn') | t }}
        </button>
      </div>
    </div>
  `,
  styles: `
    p {
      margin: 0;
    }

    .facts {
      margin: 0;
      padding-inline-start: var(--space-6);
      display: grid;
      gap: var(--space-1);
    }
  `,
})
export class HousePriceIndexSwitchComponent {
  readonly enabled = input.required<boolean>();
  /** The host, from the server's environment. */
  readonly source = input.required<string>();
  /** When the index was last stored, already formatted; `null` for never. */
  readonly loadedAt = input<string | null>(null);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** What the last save left the switch at, for the notice; `null` before any save. */
  readonly savedOn = input<boolean | null>(null);

  readonly toggled = output<boolean>();
}
