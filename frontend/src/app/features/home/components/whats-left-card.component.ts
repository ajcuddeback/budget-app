import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { sameAmount } from '../../../core/money';
import { PeriodSummary, isNegative } from '../../bills/data/bills.models';

/**
 * The month's **What's left**, exactly as Bills & Income leads with it: the summary's `left`, never
 * re-derived, negative shown negative, and the income and committed figures it is the difference
 * of (ADR-0049). Every term zero is a month with nothing planned yet.
 */
@Component({
  selector: 'app-whats-left-card',
  imports: [MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let sums = summary();
    @if (empty()) {
      <p class="card-note">{{ 'home.left.empty' | t: { month: monthName() } }}</p>
    } @else {
      <p class="headline" [class.is-short]="short()">
        <span class="headline-amount">{{ sums.left | money: sums.currency }}</span>
        <span class="headline-label">{{ (short() ? 'bills.short' : 'bills.left') | t }}</span>
      </p>
      @if (sums.committed; as committed) {
        <p class="card-note">
          {{
            'bills.committed.leftIs'
              | t
                : {
                    income: sums.income | money: sums.currency,
                    committed: committed | money: sums.currency,
                  }
          }}
        </p>
      }
      @if (!noBills()) {
        <p class="card-note">
          {{
            'home.left.stillToPay'
              | t
                : {
                    outstanding: sums.billsOutstanding | money: sums.currency,
                    bills: sums.bills | money: sums.currency,
                  }
          }}
        </p>
      }
    }
  `,
  styles: `
    /* Bills & Income's What's left headline, so the same figure looks the same in both places. */
    .headline {
      margin: 0 0 var(--space-3);
    }

    .headline-amount {
      font-size: 2.5rem;
      font-weight: 700;
      font-variant-numeric: tabular-nums;
      line-height: 1.1;
    }

    .headline-label {
      display: block;
      color: var(--color-muted);
    }

    /* The olive accent reads as success, so being short uses the token .btn-danger does. */
    .headline.is-short .headline-amount {
      color: var(--color-accent-text);
    }

    @media (max-width: 40rem) {
      .headline-amount {
        font-size: 2rem;
      }
    }
  `,
})
export class WhatsLeftCardComponent {
  readonly summary = input.required<PeriodSummary>();
  /** "November 2026", already in the viewer's locale. */
  readonly monthName = input.required<string>();

  protected readonly short = computed(() => isNegative(this.summary().left));
  protected readonly noBills = computed(() => sameAmount(this.summary().bills, '0'));

  /** Every term of the subtraction is zero: there is no plan to report on yet. */
  protected readonly empty = computed(() => {
    const sums = this.summary();
    return [
      sums.income,
      sums.bills,
      sums.envelopesAllocated,
      sums.debtMinimumsNotInBills,
      sums.goalsSetAside,
    ].every((term) => sameAmount(term, '0'));
  });
}
