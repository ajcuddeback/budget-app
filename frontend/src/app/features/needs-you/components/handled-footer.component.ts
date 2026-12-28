import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate } from '../../../core/period';
import { IconComponent } from '../../../shared/components/icon.component';

/**
 * "Everything else is handled." (recommendation 3), with the last bank check and, once the server
 * sends it, the next. The bank lines are left out where bank connections are not in use.
 */
@Component({
  selector: 'app-handled-footer',
  imports: [IconComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="handled" [class.short]="short()">
      <span class="tick"><app-icon name="check" /></span>
      <div>
        <p class="handled-title">{{ 'needsYou.handled' | t }}</p>
        @if (checked(); as said) {
          <p class="small muted">{{ said }}</p>
        }
        @if (next(); as said) {
          <p class="small muted">{{ said }}</p>
        }
      </div>
    </div>
  `,
  styles: `
    .handled {
      display: flex;
      gap: var(--space-3);
      align-items: flex-start;
      padding: var(--space-4);
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }
    .handled.short {
      padding: var(--space-3) 0 0;
      background: none;
    }
    .handled p {
      margin: 0;
    }
    .handled-title {
      font-weight: var(--weight-medium);
    }
    .tick {
      display: inline-grid;
      place-items: center;
      inline-size: var(--space-6);
      block-size: var(--space-6);
      border-radius: var(--radius-pill);
      background: var(--positive-soft);
      color: var(--positive);
    }
  `,
})
export class HandledFooterComponent {
  private readonly i18n = inject(I18nService);

  /** The newest `lastSyncAt`; null where bank connections are not in use. */
  readonly lastCheck = input<string | null>(null);
  /** The soonest `nextCheckAt`; null when none is scheduled, or from an older server. */
  readonly nextCheck = input<string | null>(null);
  /** Home's footer: one short line each, no box. */
  readonly short = input(false);

  protected readonly checked = computed(() => {
    const last = this.lastCheck();
    if (!last) {
      return null;
    }
    const time = this.i18n.formatTime(last);
    if (this.short()) {
      return this.i18n.t('needsYou.home.checked', { time });
    }
    return localDate(last) === currentDate()
      ? this.i18n.t('needsYou.checkedToday', { time })
      : this.i18n.t('needsYou.checkedOn', { date: this.i18n.formatDate(localDate(last)), time });
  });

  protected readonly next = computed(() => {
    const next = this.nextCheck();
    if (!next) {
      return null;
    }
    const time = this.i18n.formatTime(next);
    return this.i18n.t(this.short() ? 'needsYou.home.next' : 'needsYou.nextCheck', { time });
  });
}

/** The device's own date of an instant, as `YYYY-MM-DD`. */
function localDate(iso: string): string {
  return currentDate(new Date(iso));
}
