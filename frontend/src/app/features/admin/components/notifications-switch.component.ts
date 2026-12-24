import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/** A change to one of the two notification switches. */
export interface NotificationsSwitchChange {
  notificationsEnabled?: boolean;
  notificationsLanAllowed?: boolean;
}

/**
 * The notifications switches (ADR-0074). Presentational, as the price switches: it says what is on,
 * **exactly what is sent, to whom and who chooses**, and asks for the change. Without the instance
 * key it says how to add one and offers no switch. The home network switch has its own button and
 * its own explanation, because it widens where the server will connect.
 */
@Component({
  selector: 'app-notifications-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note" data-testid="notifications-state">
        {{ (enabled() ? 'admin.notifications.on' : 'admin.notifications.off') | t }}
      </p>
      <ul class="sent" data-testid="notifications-sent">
        @for (key of sentKeys; track key) {
          <li>{{ key | t }}</li>
        }
      </ul>
      <app-error-alert [error]="error()" />
      @if (saved()) {
        <div class="alert alert-success" role="status">
          <p>{{ 'admin.notifications.saved' | t }}</p>
        </div>
      }
      @if (configured() || enabled()) {
        <div>
          <button
            type="button"
            [class]="enabled() ? 'btn btn-secondary' : 'btn btn-primary'"
            [disabled]="busy()"
            (click)="changed.emit({ notificationsEnabled: !enabled() })"
          >
            {{ (enabled() ? 'admin.notifications.turnOff' : 'admin.notifications.turnOn') | t }}
          </button>
        </div>
      } @else {
        <p class="card-note" data-testid="notifications-no-key">
          {{ 'admin.notifications.noKey' | t }}
        </p>
      }
      <div class="stack lan">
        <p class="card-note" data-testid="notifications-lan-state">
          {{ (lanAllowed() ? 'admin.notifications.lanOn' : 'admin.notifications.lanOff') | t }}
        </p>
        <p class="card-note">{{ 'admin.notifications.lanHint' | t }}</p>
        <p class="card-note">{{ 'admin.notifications.lanNever' | t }}</p>
        <div>
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="changed.emit({ notificationsLanAllowed: !lanAllowed() })"
          >
            {{
              (lanAllowed() ? 'admin.notifications.lanTurnOff' : 'admin.notifications.lanTurnOn')
                | t
            }}
          </button>
        </div>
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
    .lan {
      border-block-start: 1px solid var(--color-divider);
      padding-block-start: var(--space-4);
    }
  `,
})
export class NotificationsSwitchComponent {
  /** What is sent, to whom, and who decides: one plain sentence each. */
  protected readonly sentKeys = [
    'admin.notifications.sent.who',
    'admin.notifications.sent.where',
    'admin.notifications.sent.what',
    'admin.notifications.sent.sealed',
  ] as const;

  readonly enabled = input.required<boolean>();
  readonly lanAllowed = input.required<boolean>();
  /** Whether the instance key is set on the server; without it, there is nothing to turn on. */
  readonly configured = input.required<boolean>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly saved = input(false);

  readonly changed = output<NotificationsSwitchChange>();
}
