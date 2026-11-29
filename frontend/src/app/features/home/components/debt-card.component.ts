import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Plan } from '../../debt/data/debt.models';

interface Said {
  key: MessageKey;
  params?: MessageParams;
}

/**
 * The debt plan's own figures for the plan currency: what is owed, how many debts, and the
 * selected strategy's debt-free month. Other currencies are named, never added in (ADR-0022).
 * Below its minimums a plan has no debt-free month, so the card says what is owed and points to
 * the plan. The page hides this card for a household with no debts.
 */
@Component({
  selector: 'app-debt-card',
  imports: [MoneyPipe, PeriodPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (group(); as group) {
      <p class="headline">
        <span class="headline-amount">{{ group.owed | money: group.currency }}</span>
        <span class="muted"
          >{{ 'home.debt.owed' | t }} · {{ count().key | t: count().params }}</span
        >
      </p>
      @if (debtFree(); as month) {
        <p class="card-note">{{ 'debt.card.debtFree' | t: { month: month | period } }}</p>
      } @else {
        <p class="card-note">
          <a class="link" routerLink="/debt-plan">{{ 'home.debt.seePlan' | t }}</a>
        </p>
      }
      @if (others(); as others) {
        <p class="card-note">{{ others.key | t: others.params }}</p>
      }
    }
  `,
  styles: `
    .headline {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--space-2);
      margin: 0 0 var(--space-3);
    }

    .headline-amount {
      font-size: 1.5rem;
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class DebtCardComponent {
  readonly plan = input.required<Plan>();

  protected readonly group = computed(() => {
    const groups = this.plan().currencies;
    return groups.find((candidate) => candidate.planCurrency) ?? groups[0] ?? null;
  });

  protected readonly count = computed<Said>(() => {
    const count = this.plan().debtCount;
    return count === 1
      ? { key: 'home.debt.countOne' }
      : { key: 'home.debt.count', params: { count } };
  });

  /** `YYYY-MM`, or `null` when the plan does not clear (below its minimums). */
  protected readonly debtFree = computed(() => this.group()?.selected.debtFreeMonth ?? null);

  protected readonly others = computed<Said | null>(() => {
    const plan = this.plan();
    const count = plan.currencies.length - 1;
    if (!plan.mixedCurrency || count < 1) {
      return null;
    }
    return count === 1
      ? { key: 'home.debt.otherCurrencyOne' }
      : { key: 'home.debt.otherCurrencies', params: { count } };
  });
}
