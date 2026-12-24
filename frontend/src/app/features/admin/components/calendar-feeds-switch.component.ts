import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';

/**
 * The calendar links switch (ADR-0075). Presentational, as the price switches are: it says what
 * is on, what a link lets anyone who holds it read, and that turning it off ends every link.
 */
@Component({
  selector: 'app-calendar-feeds-switch',
  imports: [TranslatePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <p class="card-note" data-testid="calendar-feeds-state">
        {{ (enabled() ? 'admin.calendarFeeds.on' : 'admin.calendarFeeds.off') | t }}
      </p>
      <ul class="what">
        @for (key of whatKeys; track key) {
          <li>{{ key | t }}</li>
        }
      </ul>
      <app-error-alert [error]="error()" />
      @if (savedOn() !== null) {
        <div class="alert alert-success" role="status">
          <p>
            {{ (savedOn() ? 'admin.calendarFeeds.savedOn' : 'admin.calendarFeeds.savedOff') | t }}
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
          {{ (enabled() ? 'admin.calendarFeeds.turnOff' : 'admin.calendarFeeds.turnOn') | t }}
        </button>
      </div>
    </div>
  `,
  styles: `
    p {
      margin: 0;
    }
    .what {
      margin: 0;
      padding-inline-start: var(--space-4);
    }
  `,
})
export class CalendarFeedsSwitchComponent {
  protected readonly whatKeys = [
    'admin.calendarFeeds.what.link',
    'admin.calendarFeeds.what.anyone',
    'admin.calendarFeeds.what.content',
    'admin.calendarFeeds.what.off',
  ] as const;

  readonly enabled = input.required<boolean>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  readonly savedOn = input<boolean | null>(null);

  readonly toggled = output<boolean>();
}
