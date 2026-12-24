import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/** A change to the notifications switch, or the whole new list of home-network hosts. */
export interface NotificationsSwitchChange {
  notificationsEnabled?: boolean;
  notificationsLanHosts?: string[];
}

/** The most hosts the server keeps (`LanHosts.MAXIMUM`). */
export const MAXIMUM_LAN_HOSTS = 10;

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
      <section class="stack lan" aria-labelledby="notifications-lan-heading">
        <h4 class="lan-title" id="notifications-lan-heading">
          {{ 'admin.notifications.lanHeading' | t }}
        </h4>
        <p class="card-note">{{ 'admin.notifications.lanHelp' | t }}</p>
        @if (lanHosts().length === 0) {
          <p class="card-note" data-testid="notifications-lan-none">
            {{ 'admin.notifications.lanNone' | t }}
          </p>
        } @else {
          <ul class="hosts" data-testid="notifications-lan-hosts">
            @for (host of lanHosts(); track host) {
              <li>
                <span class="host">{{ host }}</span>
                <button
                  type="button"
                  class="btn btn-secondary"
                  [disabled]="busy()"
                  [attr.aria-label]="'admin.notifications.lanRemove' | t: { host }"
                  (click)="remove(host)"
                >
                  {{ 'notifications.remove' | t }}
                </button>
              </li>
            }
          </ul>
        }
        @if (lanHosts().length < maximum) {
          <form class="add" (submit)="add($event)">
            <div class="field">
              <label for="notifications-lan-entry">{{ 'admin.notifications.lanEntry' | t }}</label>
              <input
                id="notifications-lan-entry"
                class="input"
                autocomplete="off"
                spellcheck="false"
                maxlength="260"
                placeholder="ntfy.lan or 192.168.1.20:8080"
                aria-describedby="notifications-lan-format notifications-lan-dns"
                [value]="typed()"
                (input)="typed.set($any($event.target).value)"
              />
              <p class="field-hint" id="notifications-lan-format">
                {{ 'admin.notifications.lanFormat' | t }}
              </p>
              <p class="field-hint" id="notifications-lan-dns">
                {{ 'admin.notifications.lanDns' | t }}
              </p>
            </div>
            <div>
              <button type="submit" class="btn btn-secondary" [disabled]="busy()">
                {{ 'admin.notifications.lanAdd' | t }}
              </button>
            </div>
          </form>
        }
        <p class="card-note">{{ 'admin.notifications.lanNever' | t }}</p>
      </section>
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
    .lan-title {
      margin: 0;
      font-size: 1rem;
    }
    .hosts {
      display: grid;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .hosts li {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
    }
    .host {
      overflow-wrap: anywhere;
    }
    .add {
      display: grid;
      gap: var(--space-2);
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

  protected readonly maximum = MAXIMUM_LAN_HOSTS;
  protected readonly typed = signal('');

  readonly enabled = input.required<boolean>();
  /** The home-network hosts as the server saved them. */
  readonly lanHosts = input.required<readonly string[]>();
  /** Whether the instance key is set on the server; without it, there is nothing to turn on. */
  readonly configured = input.required<boolean>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly saved = input(false);

  readonly changed = output<NotificationsSwitchChange>();

  /** Sends the list with the typed host added; the server checks it and answers with its own. */
  protected add(event: Event): void {
    event.preventDefault();
    const host = this.typed().trim();
    if (!host || this.busy()) {
      return;
    }
    this.changed.emit({ notificationsLanHosts: [...this.lanHosts(), host] });
    this.typed.set('');
  }

  protected remove(host: string): void {
    this.changed.emit({ notificationsLanHosts: this.lanHosts().filter((entry) => entry !== host) });
  }
}
