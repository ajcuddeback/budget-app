import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { plotValue } from '../../../core/money';

/** The drawing's own coordinate space; the SVG stretches it to the card. */
const WIDTH = 100;
const HEIGHT = 40;

/**
 * A small line with a soft area under it: the debt plan's balance falling to zero, or net worth
 * over time (`dashboard.md`, *Goals and debt*, *Accounts*). Presentational.
 *
 * Each amount becomes a height through `plotValue`, the charts' one conversion; nothing is summed.
 * With [label] it is an image named by that sentence, its text equivalent; without, it is hidden
 * from assistive tech because the words beside it already say it.
 */
@Component({
  selector: 'app-sparkline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[attr.role]': "label() ? 'img' : null",
    '[attr.aria-label]': 'label()',
    '[attr.aria-hidden]': "label() ? null : 'true'",
    '[attr.data-tone]': 'tone()',
  },
  template: `
    @if (paths(); as drawn) {
      <svg [attr.viewBox]="viewBox" preserveAspectRatio="none" focusable="false">
        <path class="area" [attr.d]="drawn.area" />
        <path class="line" [attr.d]="drawn.line" vector-effect="non-scaling-stroke" />
      </svg>
    }
  `,
  styles: `
    :host {
      display: block;
      block-size: var(--spark-h, var(--space-14));
      --spark-colour: var(--chart-1);
    }
    :host([data-tone='out']) {
      --spark-colour: var(--chart-2);
    }
    svg {
      display: block;
      inline-size: 100%;
      block-size: 100%;
      overflow: visible;
    }
    .line {
      fill: none;
      stroke: var(--spark-colour);
      stroke-width: 2px;
      stroke-linejoin: round;
      stroke-linecap: round;
    }
    .area {
      fill: var(--spark-colour);
      opacity: 0.14;
    }
  `,
})
export class SparklineComponent {
  /** Decimal strings as the API sent them, oldest first. */
  readonly amounts = input.required<readonly string[]>();
  /** Measure from zero (a balance falling to nothing) rather than from the lowest point. */
  readonly fromZero = input(false);
  readonly tone = input<'brand' | 'out'>('brand');
  /** The sentence that says what the line shows, or null when the text beside it does. */
  readonly label = input<string | null>(null);

  protected readonly viewBox = `0 0 ${WIDTH} ${HEIGHT}`;

  protected readonly paths = computed(() => {
    const values = this.amounts()
      .map((amount) => plotValue(amount))
      .filter((value): value is number => value !== null);
    if (values.length < 2) {
      return null;
    }
    const top = Math.max(...values);
    const bottom = this.fromZero() ? Math.min(0, ...values) : Math.min(...values);
    const span = top - bottom || 1;
    const step = WIDTH / (values.length - 1);
    const points = values.map((value, index) => {
      const x = round(index * step);
      const y = round(HEIGHT - ((value - bottom) / span) * HEIGHT);
      return `${x} ${y}`;
    });
    const line = `M ${points.join(' L ')}`;
    return { line, area: `${line} L ${WIDTH} ${HEIGHT} L 0 ${HEIGHT} Z` };
  });
}

function round(value: number): number {
  return Math.round(value * 100) / 100;
}
