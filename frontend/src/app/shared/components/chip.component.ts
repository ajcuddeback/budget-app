import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from './icon.component';
import { IconName } from './icons.generated';

/**
 * What a chip says, by colour and by icon together: no meaning by colour alone (design/README.md).
 * `accent` is the Needs-you colour, for a question waiting on this row (transactions.md).
 */
export type ChipTone =
  'positive' | 'negative' | 'warning' | 'info' | 'bank' | 'by-hand' | 'brand' | 'accent';

const TONE_ICON: Record<ChipTone, IconName | null> = {
  positive: 'check',
  negative: 'alert',
  warning: 'clock',
  info: 'info',
  bank: 'link',
  'by-hand': 'pencil',
  brand: null,
  accent: 'sparkle',
};

/**
 * A short status in words, on its tone's soft ground with its icon: *Paid*, *Over by $11.20*,
 * *Bank · 6:00 AM*. The words are the content. Not a control: a chip that filters is a button.
 */
@Component({
  selector: 'app-chip',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[attr.data-tone]': 'tone()' },
  template: `
    @if (shownIcon(); as name) {
      <app-icon [name]="name" />
    }
    <span class="chip-text" dir="auto"><ng-content /></span>
  `,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      max-inline-size: 100%;
      min-block-size: var(--chip-h);
      padding-inline: var(--chip-pad-x);
      border-radius: var(--radius-pill);
      background: var(--chip-bg);
      color: var(--chip-ink);
      font-size: var(--text-small);
      font-weight: var(--weight-medium);
      line-height: var(--leading-snug);
      font-variant-numeric: var(--numeric);
      vertical-align: middle;
    }
    app-icon {
      font-size: var(--chip-icon);
    }
    .chip-text {
      overflow-wrap: anywhere;
    }
    :host([data-tone='positive']) {
      --chip-bg: var(--positive-soft);
      --chip-ink: var(--positive);
    }
    :host([data-tone='negative']) {
      --chip-bg: var(--negative-soft);
      --chip-ink: var(--negative);
    }
    :host([data-tone='warning']) {
      --chip-bg: var(--warning-soft);
      --chip-ink: var(--warning);
    }
    :host([data-tone='info']) {
      --chip-bg: var(--info-soft);
      --chip-ink: var(--info);
    }
    :host([data-tone='bank']) {
      --chip-bg: var(--bank-soft);
      --chip-ink: var(--bank);
    }
    :host([data-tone='by-hand']) {
      --chip-bg: var(--by-hand-soft);
      --chip-ink: var(--by-hand);
    }
    :host([data-tone='brand']) {
      --chip-bg: var(--brand-soft);
      --chip-ink: var(--brand);
    }
    :host([data-tone='accent']) {
      --chip-bg: var(--accent-soft);
      --chip-ink: var(--accent-ink);
    }
  `,
})
export class ChipComponent {
  readonly tone = input.required<ChipTone>();
  /** Another icon than the tone's (a `repeat` for *Every month*). */
  readonly icon = input<IconName | null>(null);

  protected readonly shownIcon = computed(() => this.icon() ?? TONE_ICON[this.tone()]);
}
