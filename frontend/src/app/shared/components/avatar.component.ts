import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IconComponent } from './icon.component';
import { IconName } from './icons.generated';
import { categoryLook, initials, monogramPair } from '../payee-look';

export type AvatarSize = 'sm' | 'md' | 'lg';

/** Where a row came from: the bank (a link badge) or typed by hand (a pencil). */
export type AvatarSource = 'bank' | 'hand';

/**
 * A payee's or member's round mark: the category's icon on its pair when the keyword table knows
 * the category, else the name's initials on the name's pair (design/README.md, "Monograms").
 * [icon] draws a fixed icon on a plain ground instead (`repeat` for a transfer, an account type).
 * Decorative: the name is always text beside it, and the row says the source in words.
 */
@Component({
  selector: 'app-avatar',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    'aria-hidden': 'true',
    '[attr.data-size]': 'size()',
    '[style.--avatar-bg]': 'ground()',
    '[style.--avatar-ink]': 'ink()',
  },
  template: `
    @if (look().icon; as icon) {
      <app-icon class="mark" [name]="icon" />
    } @else {
      <span class="mark letters">{{ letters() }}</span>
    }
    @if (source(); as from) {
      <span class="badge" [class.badge-bank]="from === 'bank'">
        <app-icon [name]="from === 'bank' ? 'link' : 'pencil'" />
      </span>
    }
  `,
  styles: `
    :host {
      position: relative;
      display: inline-grid;
      place-items: center;
      flex: none;
      inline-size: var(--avatar-size);
      block-size: var(--avatar-size);
      border-radius: var(--radius-sm);
      background: var(--avatar-bg);
      color: var(--avatar-ink);
      font-weight: var(--weight-bold);
      line-height: 1;
    }
    :host([data-size='sm']) {
      --avatar-size: var(--avatar-sm);
      font-size: var(--text-small);
    }
    :host([data-size='md']) {
      --avatar-size: var(--avatar-md);
      font-size: var(--text-body);
    }
    :host([data-size='lg']) {
      --avatar-size: var(--avatar-lg);
      font-size: var(--text-title);
    }
    app-icon.mark {
      font-size: calc(var(--avatar-size) / 2);
    }
    .badge {
      position: absolute;
      inset-block-end: calc(var(--avatar-badge) / -4);
      inset-inline-end: calc(var(--avatar-badge) / -4);
      display: grid;
      place-items: center;
      inline-size: var(--avatar-badge);
      block-size: var(--avatar-badge);
      border-radius: var(--radius-xs);
      background: var(--by-hand-soft);
      color: var(--by-hand);
      box-shadow: 0 0 0 2px var(--surface);
      font-size: calc(var(--avatar-badge) * 0.65);
    }
    .badge-bank {
      background: var(--bank-soft);
      color: var(--bank);
    }
  `,
})
export class AvatarComponent {
  /** The name as shown: the payee, or the account when there is none. */
  readonly name = input.required<string>();
  readonly category = input<string | null>(null);
  readonly parentCategory = input<string | null>(null);
  /** A fixed icon on a plain ground, instead of the category's or the initials. */
  readonly icon = input<IconName | null>(null);
  readonly size = input<AvatarSize>('md');
  readonly source = input<AvatarSource | null>(null);

  protected readonly look = computed(() => {
    const fixed = this.icon();
    if (fixed) {
      return { icon: fixed, pair: null };
    }
    const category = categoryLook(this.category(), this.parentCategory());
    return category ?? { icon: null, pair: monogramPair(this.name()) };
  });

  protected readonly letters = computed(() => initials(this.name()));
  protected readonly ground = computed(() => {
    const pair = this.look().pair;
    return pair ? `var(--mono-${pair}-bg)` : 'var(--surface-sunk)';
  });
  protected readonly ink = computed(() => {
    const pair = this.look().pair;
    return pair ? `var(--mono-${pair}-ink)` : 'var(--ink-2)';
  });
}
