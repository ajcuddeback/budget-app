import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { directionOf, magnitude } from '../data/planner-logic';
import { Comparison } from '../data/planner.models';

const SIGNED: Readonly<Record<'more' | 'less' | 'same', MessageKey>> = {
  more: 'planner.side.differenceMore',
  less: 'planner.side.differenceLess',
  same: 'planner.side.differenceSame',
};

/**
 * One month's *still free*, real beside scenario, and the server's difference between them.
 * Presentational. The difference is the comparison's own `difference.left`: nothing here
 * subtracts. Its sign is a character and a word, never colour alone.
 */
@Component({
  selector: 'app-side-by-side',
  imports: [TranslatePipe, MoneyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dl class="sides">
      <div class="side">
        <dt>{{ 'planner.side.real' | t }}</dt>
        <dd class="side-figure">{{ comparison().real.left | money: comparison().currency }}</dd>
        <dd class="side-note">{{ 'planner.side.stillFree' | t }}</dd>
      </div>
      <div class="side">
        <dt>{{ 'planner.side.scenario' | t }}</dt>
        <dd class="side-figure">{{ comparison().scenario.left | money: comparison().currency }}</dd>
        <dd class="side-note">{{ 'planner.side.stillFree' | t }}</dd>
      </div>
      <div class="side difference" [class.is-better]="difference().direction === 'more'">
        <dt>{{ 'planner.side.difference' | t }}</dt>
        <dd class="side-figure">
          {{
            difference().key | t: { amount: (difference().amount | money: comparison().currency) }
          }}
        </dd>
        <dd class="side-note">{{ difference().note | t }}</dd>
      </div>
    </dl>
  `,
  styles: `
    /* Every value here is a design token (design/README.md). */
    .sides {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--space-3);
      margin: 0;
    }

    .side {
      display: grid;
      gap: var(--space-1);
      padding: var(--space-4);
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }

    .side.is-better {
      background: var(--positive-soft);
    }

    dt {
      font-size: var(--text-small);
      font-weight: var(--weight-bold);
      color: var(--ink-2);
    }

    dd {
      margin: 0;
    }

    .side-figure {
      font-family: var(--font-display);
      font-size: var(--text-title);
      font-weight: var(--weight-display);
      line-height: var(--leading-tight);
      color: var(--ink);
    }

    .side-note {
      font-size: var(--text-small);
      color: var(--ink-2);
    }

    .is-better .side-figure,
    .is-better .side-note {
      color: var(--positive);
    }
  `,
})
export class SideBySideComponent {
  readonly comparison = input.required<Comparison>();

  protected readonly difference = computed(() => {
    const left = this.comparison().difference.left;
    const direction = directionOf(left);
    return {
      direction,
      key: SIGNED[direction],
      amount: magnitude(left),
      note: (direction === 'more'
        ? 'planner.side.moreFree'
        : direction === 'less'
          ? 'planner.side.lessFree'
          : 'planner.side.sameFree') as MessageKey,
    };
  });
}
