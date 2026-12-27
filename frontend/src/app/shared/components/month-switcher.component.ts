import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { PeriodPipe } from '../../core/i18n/format.pipes';
import { TranslatePipe } from '../../core/i18n/t.pipe';
import { shiftPeriod } from '../../core/period';
import { IconComponent } from './icon.component';

/**
 * The month a page is showing, with a step back and forward: a pill, two named buttons and the
 * month between them in the display face. The month is a polite live label, so a screen reader
 * hears the new month after a step. The page owns the month and answers [periodChange].
 */
@Component({
  selector: 'app-month-switcher',
  imports: [IconComponent, PeriodPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      type="button"
      class="step"
      [attr.aria-label]="'common.previousMonth' | t"
      (click)="periodChange.emit(step(-1))"
    >
      <app-icon name="chev-l" />
    </button>
    <span class="month" aria-live="polite">{{ period() | period }}</span>
    <button
      type="button"
      class="step"
      [attr.aria-label]="'common.nextMonth' | t"
      (click)="periodChange.emit(step(1))"
    >
      <app-icon name="chev-r" />
    </button>
  `,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      padding: var(--space-1);
      border-radius: var(--radius-pill);
      background: var(--surface);
      box-shadow: var(--shadow-1), var(--ring-card);
    }
    .month {
      min-inline-size: 9ch;
      padding-inline: var(--space-2);
      font-family: var(--font-display);
      font-size: var(--text-heading);
      font-variation-settings: var(--display-axes);
      font-weight: var(--weight-display);
      text-align: center;
    }
    .step {
      display: inline-grid;
      place-items: center;
      inline-size: var(--touch);
      block-size: var(--touch);
      padding: 0;
      border: 0;
      border-radius: var(--radius-pill);
      background: transparent;
      color: var(--ink-2);
      font-size: var(--text-body-lg);
      cursor: pointer;
      transition: background var(--dur-base) var(--ease-out);
    }
    .step:dir(rtl) app-icon {
      transform: scaleX(-1);
    }
    .step:hover {
      background: var(--surface-sunk);
      color: var(--ink);
    }
  `,
})
export class MonthSwitcherComponent {
  /** `YYYY-MM`. */
  readonly period = input.required<string>();
  readonly periodChange = output<string>();

  protected step(by: number): string {
    return shiftPeriod(this.period(), by);
  }
}
