import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { amountFraction } from '../../../core/money';
import { Plan } from '../../debt/data/debt.models';
import { Goal, GoalPage } from '../../goals/data/goal.models';
import { CardState } from './home-card.component';
import { SparklineComponent } from './sparkline.component';

const MOST = 3;

interface Said {
  key: MessageKey;
  params?: MessageParams;
}

/**
 * Goals and debt (`dashboard.md`, *Goals and debt*): up to three open goals, not yet reached
 * first, then the debt plan's one line. Each read keeps its own state: a failed debt plan leaves
 * the goals standing. A household with no debts has no debt line.
 */
@Component({
  selector: 'app-goals-debt-card',
  imports: [AvatarComponent, ChipComponent, RouterLink, SparklineComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (goals().length === 0) {
      <span class="bar ghost" aria-hidden="true"></span>
      <p class="card-note">{{ 'home.goals.empty' | t }}</p>
    } @else {
      <ul class="rows">
        @for (goal of goals(); track goal.id) {
          <li class="row goal">
            <app-avatar size="sm" icon="target" [name]="goal.name" />
            <a class="row-link" [routerLink]="['/goals', goal.id]">
              <span class="row-head">
                <span class="row-title" dir="auto">{{ goal.name }}</span>
                @if (goal.reached) {
                  <app-chip tone="positive" icon="check">{{
                    'home.goalsDebt.reached' | t
                  }}</app-chip>
                }
              </span>
              <span class="row-sub">{{ line(goal) }}</span>
              <span class="bar" aria-hidden="true">
                <span class="bar-fill" [style.inline-size.%]="fill(goal)"></span>
              </span>
            </a>
          </li>
        }
      </ul>
    }
    @switch (debtState()) {
      @case ('failed') {
        <div class="cluster debt" role="alert">
          <p class="row-sub">{{ 'home.failed' | t }}</p>
          <button type="button" class="btn btn-secondary btn-small" (click)="retryDebt.emit()">
            {{ 'common.retry' | t }}
          </button>
        </div>
      }
      @case ('ready') {
        @if (debt(); as said) {
          <a class="row-link debt" routerLink="/debt-plan">
            <span class="debt-head">
              <span class="row-title">{{ said.title }}</span>
              <span class="row-sub">{{ said.owed }}</span>
            </span>
            @if (others(); as more) {
              <span class="row-sub">{{ more.key | t: more.params }}</span>
            }
            @if (payoff(); as line) {
              <app-sparkline
                class="payoff"
                tone="out"
                [amounts]="line.amounts"
                [fromZero]="true"
                [label]="line.label"
              />
              <span class="axis" aria-hidden="true">
                <span>{{ 'home.goalsDebt.now' | t }}</span>
                <span>{{ line.end }}</span>
              </span>
            }
          </a>
        }
      }
    }
  `,
  styles: `
    .row-link {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      flex: 1 1 100%;
      color: inherit;
      text-decoration: none;
    }
    .row-link:hover .row-title {
      text-decoration: underline;
    }
    .row-head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
    }
    .row {
      flex-wrap: nowrap;
      align-items: flex-start;
      gap: var(--space-3);
      padding-block: var(--space-3);
    }
    .bar.ghost {
      margin-block-end: var(--space-3);
      background: transparent;
      border: 1px solid var(--line-strong);
    }
    .debt-head {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      justify-content: space-between;
      gap: var(--space-1) var(--space-3);
    }
    .payoff {
      --spark-h: var(--space-14);
      margin-block-start: var(--space-3);
    }
    .axis {
      display: flex;
      justify-content: space-between;
      font-size: var(--text-micro);
      color: var(--ink-3);
    }
    .bar {
      display: block;
      block-size: var(--bar-h);
      border-radius: var(--radius-pill);
      background: var(--bar-track);
      overflow: hidden;
    }
    .bar-fill {
      display: block;
      block-size: 100%;
      background: var(--jar-fill);
    }
    .debt {
      padding-block-start: var(--space-3);
      border-block-start: 1px solid var(--line);
    }
    .debt p {
      margin: 0;
    }
  `,
})
export class GoalsDebtCardComponent {
  private readonly i18n = inject(I18nService);

  readonly page = input.required<GoalPage>();
  readonly plan = input<Plan | null>(null);
  readonly debtState = input.required<CardState>();

  readonly retryDebt = output();

  protected readonly goals = computed(() => {
    const open = this.page().content.filter((goal) => !goal.archived);
    return [...open.filter((goal) => !goal.reached), ...open.filter((goal) => goal.reached)].slice(
      0,
      MOST,
    );
  });

  /** The plan currency's group: other currencies are named, never added in (ADR-0022). */
  private readonly group = computed(() => {
    const groups = this.plan()?.currencies ?? [];
    return groups.find((candidate) => candidate.planCurrency) ?? groups[0] ?? null;
  });

  protected readonly debt = computed(() => {
    const plan = this.plan();
    const group = this.group();
    if (!plan || !group || plan.debtCount === 0) {
      return null;
    }
    const owed = this.i18n.formatMoney(group.owed, group.currency);
    const month = group.selected.debtFreeMonth;
    return {
      // Below its minimums a plan has no debt-free month: it says what is owed, and opens the plan.
      title: month
        ? this.i18n.t('home.goalsDebt.debtFree', { month: this.i18n.formatMonth(month) })
        : this.i18n.t('home.debt.seePlan'),
      owed:
        plan.debtCount === 1
          ? this.i18n.t('home.goalsDebt.owedOne', { owed })
          : this.i18n.t('home.goalsDebt.owed', { owed, count: plan.debtCount }),
    };
  });

  /**
   * The selected strategy's balance falling to zero, from the `series` the plan already sends.
   * Drawn only when the plan clears, so the line always ends at its debt-free month.
   */
  protected readonly payoff = computed(() => {
    const group = this.group();
    const month = group?.selected.debtFreeMonth;
    const series = group?.selected.series ?? [];
    if (!group || !month || series.length < 2 || (this.plan()?.debtCount ?? 0) === 0) {
      return null;
    }
    const end = this.i18n.formatMonth(month);
    return {
      amounts: series.map((point) => point.balance),
      end: this.i18n.formatMonthShort(month),
      label: this.i18n.t('home.goalsDebt.chart', {
        owed: this.i18n.formatMoney(series[0].balance, group.currency),
        month: end,
      }),
    };
  });

  protected readonly others = computed<Said | null>(() => {
    const plan = this.plan();
    const count = (plan?.currencies.length ?? 0) - 1;
    if (!plan?.mixedCurrency || count < 1) {
      return null;
    }
    return count === 1
      ? { key: 'home.debt.otherCurrencyOne' }
      : { key: 'home.debt.otherCurrencies', params: { count } };
  });

  /** "$890.00 of $3,500.00 · by Nov 2027". */
  protected line(goal: Goal): string {
    const saved = this.i18n.formatMoney(goal.saved, goal.currency);
    const target = this.i18n.formatMoney(goal.targetAmount, goal.currency);
    return goal.targetMonth
      ? this.i18n.t('home.goalsDebt.goalBy', {
          saved,
          target,
          month: this.i18n.formatMonthShort(goal.targetMonth),
        })
      : this.i18n.t('home.goalsDebt.goal', { saved, target });
  }

  protected fill(goal: Goal): number {
    return Math.round(
      Math.min(1, Math.max(0, amountFraction(goal.saved, goal.targetAmount) ?? 0)) * 100,
    );
  }
}
