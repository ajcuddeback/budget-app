import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { amountFraction } from '../../../core/money';
import { isNegative } from '../../bills/data/bills.models';
import { Envelope, EnvelopePage } from '../../envelopes/data/envelope.models';

const MOST = 4;

/**
 * The four envelopes with least left as a share of their amount, and a link to the rest.
 *
 * The share is `amountFraction` — a ratio for ordering, never a figure shown. A zero amount has no
 * share and sorts first; ties go by name. Each line restates the envelope's own `remaining`.
 */
@Component({
  selector: 'app-envelopes-card',
  imports: [MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (lowest().length === 0) {
      <p class="card-note">{{ 'home.envelopes.empty' | t: { month: monthName() } }}</p>
    } @else {
      <ul class="jars">
        @for (envelope of lowest(); track envelope.id) {
          <li class="jar-tile">
            <span class="jar" aria-hidden="true">
              <span class="jar-fill" [style.block-size.%]="envelope.fill"></span>
            </span>
            <span class="name" dir="auto">{{ envelope.name }}</span>
            @if (envelope.overBy; as overBy) {
              <span class="figure is-over">
                {{ 'home.envelopes.overBy' | t: { amount: overBy | money: envelope.currency } }}
              </span>
            } @else {
              <span class="figure">
                {{ 'home.envelopes.left' | t: { amount: envelope.remaining | money: envelope.currency } }}
              </span>
            }
          </li>
        }
      </ul>
    }
  `,
  styles: `
    .jars {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--space-4);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    @media (min-width: 64rem) {
      .jars {
        grid-template-columns: repeat(4, minmax(0, 1fr));
      }
    }
    .jar-tile {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: var(--space-1);
      text-align: center;
    }
    .jar {
      position: relative;
      display: block;
      inline-size: var(--jar-sm-w);
      block-size: var(--jar-sm-h);
      overflow: hidden;
      border-radius: var(--radius-md);
      background: var(--bar-track);
    }
    .jar-fill {
      position: absolute;
      inset-inline: 0;
      inset-block-end: 0;
      background: var(--jar-fill);
    }
    .name {
      font-weight: var(--weight-medium);
      overflow-wrap: anywhere;
    }
    .figure {
      font-size: var(--text-small);
      font-variant-numeric: var(--numeric);
      color: var(--ink-2);
    }
    .is-over {
      color: var(--negative);
    }
  `,
})
export class EnvelopesCardComponent {
  readonly page = input.required<EnvelopePage>();
  readonly monthName = input.required<string>();

  private readonly open = computed(() => this.page().content.filter((e) => !e.archived));
  readonly count = computed(() => this.open().length);

  protected readonly lowest = computed(() =>
    this.open()
      .map((envelope) => ({ envelope, share: amountFraction(envelope.remaining, envelope.amount) }))
      .sort(
        (a, b) =>
          (a.share === null ? -Infinity : a.share) - (b.share === null ? -Infinity : b.share) ||
          a.envelope.name.localeCompare(b.envelope.name),
      )
      .slice(0, MOST)
      .map(({ envelope, share }) => ({
        ...envelope,
        overBy: overBy(envelope),
        fill: Math.round(Math.min(1, Math.max(0, share ?? 0)) * 100),
      })),
  );
}

/** `-18.0000` → `18.0000` for "Over by": the sign dropped from the server's own string. */
function overBy(envelope: Envelope): string | null {
  return isNegative(envelope.remaining) ? envelope.remaining.replace(/^\s*-/, '') : null;
}
