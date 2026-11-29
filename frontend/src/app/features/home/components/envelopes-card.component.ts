import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { amountFraction } from '../../../core/money';
import { isNegative } from '../../bills/data/bills.models';
import { Envelope, EnvelopePage } from '../../envelopes/data/envelope.models';

const MOST = 3;

/**
 * The three envelopes with least left as a share of their amount, and a link to the rest.
 *
 * The share is `amountFraction` — a ratio for ordering, never a figure shown. A zero amount has no
 * share and sorts first; ties go by name. Each line restates the envelope's own `remaining`.
 */
@Component({
  selector: 'app-envelopes-card',
  imports: [MoneyPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (lowest().length === 0) {
      <p class="card-note">{{ 'home.envelopes.empty' | t: { month: monthName() } }}</p>
    } @else {
      <ul class="rows">
        @for (envelope of lowest(); track envelope.id) {
          <li class="row">
            <span class="row-title" dir="auto">{{ envelope.name }}</span>
            @if (envelope.overBy; as overBy) {
              <span class="figure is-over">
                {{ 'home.envelopes.overBy' | t: { amount: overBy | money: envelope.currency } }}
              </span>
            } @else {
              <span class="figure">
                {{
                  'home.envelopes.leftOf'
                    | t
                      : {
                          left: envelope.remaining | money: envelope.currency,
                          amount: envelope.amount | money: envelope.currency,
                        }
                }}
              </span>
            }
          </li>
        }
      </ul>
      <p class="more">
        <a class="link" routerLink="/envelopes">{{
          'home.envelopes.all' | t: { count: count() }
        }}</a>
      </p>
    }
  `,
  styles: `
    .row {
      padding-block: var(--space-3);
    }

    .figure {
      font-variant-numeric: tabular-nums;
    }

    /* The colour a negative "left" uses on Bills & Income: the olive accent reads as success. */
    .is-over {
      color: var(--color-accent-text);
    }

    .more {
      margin: var(--space-3) 0 0;
    }
  `,
})
export class EnvelopesCardComponent {
  readonly page = input.required<EnvelopePage>();
  readonly monthName = input.required<string>();

  private readonly open = computed(() => this.page().content.filter((e) => !e.archived));
  protected readonly count = computed(() => this.open().length);

  protected readonly lowest = computed(() =>
    this.open()
      .map((envelope) => ({ envelope, share: amountFraction(envelope.remaining, envelope.amount) }))
      .sort(
        (a, b) =>
          (a.share === null ? -Infinity : a.share) - (b.share === null ? -Infinity : b.share) ||
          a.envelope.name.localeCompare(b.envelope.name),
      )
      .slice(0, MOST)
      .map(({ envelope }) => ({ ...envelope, overBy: overBy(envelope) })),
  );
}

/** `-18.0000` → `18.0000` for "Over by": the sign dropped from the server's own string. */
function overBy(envelope: Envelope): string | null {
  return isNegative(envelope.remaining) ? envelope.remaining.replace(/^\s*-/, '') : null;
}
