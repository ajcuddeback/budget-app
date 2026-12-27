import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { amountFraction } from '../../core/money';
import { IconComponent } from './icon.component';

export type JarSize = 'sm' | 'lg';

/** `full` down to `low` by what is left; `over` past the plan; `unset` with no amount. */
export type JarState = 'full' | 'part' | 'low' | 'empty' | 'over' | 'unset';

/** Under a fifth left is low: the liquid turns `--jar-low`, a second cue beside the figure. */
const LOW = 0.2;

/** What the jar draws for an envelope's `remaining` of its `amount`. */
export function jarLevel(remaining: string, amount: string): { state: JarState; fill: number } {
  const fraction = amountFraction(remaining, amount);
  if (fraction === null) {
    return { state: 'unset', fill: 0 };
  }
  if (fraction < 0) {
    return { state: 'over', fill: 0 };
  }
  const fill = Math.min(fraction, 1);
  const state = fill === 0 ? 'empty' : fill >= 1 ? 'full' : fill < LOW ? 'low' : 'part';
  return { state, fill };
}

/**
 * An envelope as a jar (envelopes.md, *The jar*): full means untouched, empty means spent. Over
 * the plan it holds no liquid and shows an outline and the alert icon; with no amount it is an
 * empty glass with a dashed edge. The liquid rises once, when the jar is first drawn (never on a
 * later change, and not at all under reduced motion, where every duration is 0). Decorative: the
 * figure beside it carries the meaning.
 */
@Component({
  selector: 'app-jar',
  imports: [IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    'aria-hidden': 'true',
    '[attr.data-size]': 'size()',
    '[attr.data-state]': 'level().state',
    '[style.--jar-level]': 'level().fill',
  },
  template: `
    @if (level().state === 'over') {
      <app-icon name="alert" />
    } @else if (level().fill > 0) {
      <span class="liquid"></span>
    }
  `,
  styles: `
    :host {
      position: relative;
      display: inline-grid;
      place-items: center;
      flex: none;
      overflow: hidden;
      inline-size: var(--jar-w);
      block-size: var(--jar-h);
      border-radius: var(--radius-md);
      background: var(--jar-track);
    }
    :host([data-size='sm']) {
      --jar-w: var(--jar-sm-w);
      --jar-h: var(--jar-sm-h);
    }
    :host([data-size='lg']) {
      --jar-w: var(--jar-lg-w);
      --jar-h: var(--jar-lg-h);
    }
    .liquid {
      position: absolute;
      inset-inline: 0;
      inset-block-end: 0;
      block-size: calc(var(--jar-level) * 100%);
      background: var(--jar-fill);
      border-block-start: var(--space-1) solid var(--jar-fill-top);
      transform-origin: bottom;
      animation: rise var(--dur-slow) var(--ease-gentle);
    }
    :host([data-state='low']) .liquid {
      background: var(--jar-low);
      border-block-start-color: var(--jar-low);
    }
    :host([data-state='over']) {
      background: var(--negative-soft);
      box-shadow: inset 0 0 0 var(--jar-edge) var(--jar-over);
      color: var(--jar-over);
      font-size: calc(var(--jar-w) / 2.5);
    }
    :host([data-state='unset']) {
      background: transparent;
      outline: var(--jar-edge) dashed var(--line-strong);
      outline-offset: calc(var(--jar-edge) * -1);
    }
    @keyframes rise {
      from {
        transform: scaleY(0);
      }
    }
  `,
})
export class JarComponent {
  /** The envelope's `remaining`, a decimal string. */
  readonly remaining = input.required<string>();
  /** The envelope's `amount`, a decimal string. */
  readonly amount = input.required<string>();
  readonly size = input<JarSize>('lg');

  protected readonly level = computed(() => jarLevel(this.remaining(), this.amount()));
}
