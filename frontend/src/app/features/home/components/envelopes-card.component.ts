import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { IconComponent } from '../../../shared/components/icon.component';
import { amountFraction } from '../../../core/money';
import { isNegative } from '../../bills/data/bills.models';
import { Envelope, EnvelopePage } from '../../envelopes/data/envelope.models';

const MOST = 4;
/** Under a fifth left: the bar turns the low colour, the jar's own rule (`envelopes.md`). */
const LOW = 0.2;

/** How one envelope's bar is drawn. */
type Level = 'ok' | 'low' | 'over';

/**
 * The four envelopes with least left as a share of their amount, each a bar of what's left
 * (`dashboard.md`, *Envelopes*).
 *
 * The share is `amountFraction`: a ratio for ordering and for the bar's length, never a figure
 * shown. A zero amount has no share and sorts first; ties go by name. Each line restates the
 * envelope's own `remaining` and `amount`. An envelope over its amount says *Over by* with the
 * alert icon, so the outlined bar is never the only sign.
 */
@Component({
  selector: 'app-envelopes-card',
  imports: [IconComponent, MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (lowest().length === 0) {
      <div class="ghosts" aria-hidden="true">
        <span class="track ghost"></span>
        <span class="track ghost"></span>
        <span class="track ghost"></span>
      </div>
      <p class="card-note">{{ 'home.envelopes.empty' | t: { month: monthName() } }}</p>
    } @else {
      <ul class="meters">
        @for (envelope of lowest(); track envelope.id) {
          <li class="meter">
            <span class="head">
              <span class="name" dir="auto">{{ envelope.name }}</span>
              @if (envelope.overBy; as overBy) {
                <span class="figure is-over">
                  <app-icon name="alert" />
                  {{ 'home.envelopes.overBy' | t: { amount: overBy | money: envelope.currency } }}
                </span>
              } @else {
                <span class="figure">
                  {{
                    'home.envelopes.leftOf'
                      | t
                        : {
                            amount: envelope.remaining | money: envelope.currency,
                            total: envelope.amount | money: envelope.currency,
                          }
                  }}
                </span>
              }
            </span>
            <span class="track" [class]="'is-' + envelope.level" aria-hidden="true">
              <span class="fill" [style.inline-size.%]="envelope.percent"></span>
            </span>
          </li>
        }
      </ul>
      <p class="card-note foot">{{ 'home.envelopes.foot' | t }}</p>
    }
  `,
  styles: `
    .meters {
      display: grid;
      gap: var(--space-5);
      margin: 0 0 var(--space-4);
      padding: 0;
      list-style: none;
    }
    .meter {
      display: grid;
      gap: var(--space-2);
    }
    .head {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      justify-content: space-between;
      gap: var(--space-1) var(--space-3);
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
    .is-over.figure {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      font-weight: var(--weight-bold);
      color: var(--negative);
    }
    .track {
      display: block;
      block-size: var(--space-3);
      border-radius: var(--radius-pill);
      background: var(--bar-track);
      overflow: hidden;
    }
    .fill {
      display: block;
      block-size: 100%;
      border-radius: var(--radius-pill);
      background: var(--jar-fill);
    }
    .is-low .fill {
      background: var(--jar-low);
    }
    .track.is-over {
      background: transparent;
      border: var(--jar-edge) solid var(--jar-over);
    }
    .is-over .fill {
      display: none;
    }
    .ghosts {
      display: grid;
      gap: var(--space-4);
      margin-block-end: var(--space-4);
    }
    .track.ghost {
      background: transparent;
      border: 1px solid var(--line-strong);
    }
    .foot {
      font-size: var(--text-small);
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
      .map(({ envelope, share }) => {
        const over = overBy(envelope);
        const fraction = Math.min(1, Math.max(0, share ?? 0));
        const level: Level = over ? 'over' : fraction < LOW ? 'low' : 'ok';
        return { ...envelope, overBy: over, level, percent: Math.round(fraction * 1000) / 10 };
      }),
  );
}

/** `-18.0000` → `18.0000` for "Over by": the sign dropped from the server's own string. */
function overBy(envelope: Envelope): string | null {
  return isNegative(envelope.remaining) ? envelope.remaining.replace(/^\s*-/, '') : null;
}
