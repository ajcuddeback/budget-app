import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../core/i18n/format.pipes';
import { MessageKey, MessageParams } from '../../core/i18n/messages';
import { TranslatePipe } from '../../core/i18n/t.pipe';
import { amountFraction, compareAmounts, sameAmount } from '../../core/money';
import { CategorySpending, SpendingByCategory } from '../../features/insights/data/reports.models';

/** How many categories Home draws; "All categories" opens the rest in Insights. */
export const SPENDING_ROWS = 6;

interface Said {
  key: MessageKey;
  params?: MessageParams;
}

interface Bar {
  readonly row: CategorySpending;
  /** The row's spending as a fraction of the first row's: a dimensionless ratio, 0 to 1. */
  readonly fraction: number;
}

/**
 * This month's spending by top-level category, drawn as bars: a window onto Insights' *Where {month}
 * went*, from the same endpoint. Every figure is the server's own string. The only arithmetic is
 * the bar's length, a ratio through `amountFraction`; nothing is ever summed, and other currencies
 * are named, never added in (ADR-0022).
 */
@Component({
  selector: 'app-spending-card',
  imports: [MoneyPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (group(); as group) {
      @if (bars().length === 0 && group.uncategorised.count === 0) {
        <!-- Empty tracks where the bars will be: the card says what will fill it, not a blank. -->
        <div class="ghosts" aria-hidden="true">
          <span class="track ghost"></span>
          <span class="track ghost"></span>
        </div>
        <p class="card-note">{{ 'home.spending.empty' | t: { month: monthName() } }}</p>
      } @else {
        <p class="headline">
          {{
            'home.spending.soFar'
              | t: { amount: group.spending | money: group.currency, month: monthName() }
          }}
        </p>
        @if (hasLastMonth()) {
          <p class="card-note">
            {{
              'home.spending.lastMonth'
                | t
                  : {
                      month: lastMonthName(),
                      amount: group.comparedSpending | money: group.currency,
                    }
            }}
          </p>
          <!-- This month against last: two bars on one scale. The words above carry both figures,
               so the drawing is hidden from assistive tech rather than read twice. -->
          @if (versus(); as versus) {
            <div class="versus" aria-hidden="true" data-testid="spending-versus">
              <span class="versus-name">{{ monthName() }}</span>
              <span class="versus-track"
                ><span class="versus-fill this" [style.width.%]="versus.now * 100"></span
              ></span>
              <span class="versus-name">{{ lastMonthName() }}</span>
              <span class="versus-track"
                ><span class="versus-fill last" [style.width.%]="versus.before * 100"></span
              ></span>
            </div>
          }
        }
        @if (bars().length > 0) {
          <ul class="bars" [attr.aria-label]="'home.spending.list' | t: { month: monthName() }">
            @for (bar of shown(); track bar.row.categoryId) {
              <li class="bar">
                <span class="bar-text">
                  <span class="bar-name" dir="auto">{{ bar.row.name }}</span>
                  <span class="bar-amount">{{ bar.row.spending | money: group.currency }}</span>
                </span>
                <span class="track" aria-hidden="true">
                  <span class="fill" [style.width.%]="percent(bar)"></span>
                </span>
              </li>
            }
          </ul>
        }
        @if (bars().length > shown().length) {
          <p class="card-note">
            <a class="link" routerLink="/insights">{{
              'home.spending.all' | t: { count: bars().length }
            }}</a>
          </p>
        }
        @if (group.uncategorised.count > 0) {
          <p class="card-note">
            <a
              class="link"
              routerLink="/transactions"
              [queryParams]="{ filter: 'uncategorised' }"
              >{{
                'home.spending.needsCategory'
                  | t
                    : {
                        amount: group.uncategorised.spending | money: group.currency,
                        count: group.uncategorised.count,
                      }
              }}</a
            >
          </p>
        }
      }
      @if (others(); as others) {
        <p class="card-note">{{ others.key | t: others.params }}</p>
      }
    }
  `,
  styles: `
    .headline {
      margin: 0 0 var(--space-2);
      font-size: 1.125rem;
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }

    .versus {
      display: grid;
      grid-template-columns: max-content minmax(0, 1fr);
      align-items: center;
      gap: var(--space-2) var(--space-3);
      margin: var(--space-3) 0 var(--space-4);
      font-size: var(--text-small);
      color: var(--ink-2);
    }

    .versus-track {
      display: block;
      height: var(--space-3);
      background: var(--bar-track);
      border-radius: var(--radius-sm);
    }

    .versus-fill {
      display: block;
      height: 100%;
      min-width: 2px;
      border-radius: var(--radius-sm);
    }

    /* Two series side by side: --chart-2 and --chart-4 pass the dataviz validator in both themes
       (--chart-1 beside --chart-3 did not in dark). Each is named by its month beside it. */
    .versus-fill.this {
      background: var(--chart-2);
    }

    .versus-fill.last {
      background: var(--chart-4);
    }

    .bars {
      display: grid;
      gap: var(--space-3);
      margin: var(--space-3) 0;
      padding: 0;
      list-style: none;
    }

    .bar-text {
      display: flex;
      justify-content: space-between;
      gap: var(--space-3);
    }

    .bar-name {
      min-width: 0;
      overflow-wrap: anywhere;
    }

    .bar-amount {
      font-variant-numeric: tabular-nums;
      white-space: nowrap;
    }

    .track {
      display: block;
      height: var(--space-2);
      background: var(--bar-track);
      border-radius: var(--radius-sm);
    }

    .ghosts {
      display: grid;
      gap: var(--space-4);
      margin-block-end: var(--space-4);
    }

    .track.ghost {
      height: var(--space-3);
      background: transparent;
      border: 1px solid var(--line-strong);
    }

    .fill {
      display: block;
      height: 100%;
      min-width: 2px;
      background: var(--brand);
      border-radius: var(--radius-sm);
    }
  `,
})
export class SpendingCardComponent {
  readonly report = input.required<SpendingByCategory>();
  /** "December 2026" and "November 2026", already in the viewer's locale. */
  readonly monthName = input.required<string>();
  readonly lastMonthName = input.required<string>();

  /** The base currency's group, else the first. */
  protected readonly group = computed(() => {
    const report = this.report();
    return (
      report.currencies.find((candidate) => candidate.currency === report.baseCurrency) ??
      report.currencies[0] ??
      null
    );
  });

  /** Top-level rows with a share (positive spending), in the server's order. */
  protected readonly bars = computed<readonly Bar[]>(() => {
    const rows = (this.group()?.categories ?? []).filter((row) => row.share !== null);
    const largest = rows[0]?.spending ?? '0';
    return rows.map((row) => ({ row, fraction: amountFraction(row.spending, largest) ?? 0 }));
  });
  protected readonly shown = computed(() => this.bars().slice(0, SPENDING_ROWS));

  protected readonly hasLastMonth = computed(() => {
    const group = this.group();
    return group !== null && !sameAmount(group.comparedSpending, '0');
  });

  /**
   * This month so far and last month in all, each as a fraction of the larger: two ratios through
   * `amountFraction`, so the bars share one scale and no money is summed.
   */
  protected readonly versus = computed<{ now: number; before: number } | null>(() => {
    const group = this.group();
    if (group === null || !this.hasLastMonth()) {
      return null;
    }
    const larger =
      (compareAmounts(group.spending, group.comparedSpending) ?? 0) >= 0
        ? group.spending
        : group.comparedSpending;
    const clamp = (value: number | null) => Math.min(1, Math.max(0, value ?? 0));
    return {
      now: clamp(amountFraction(group.spending, larger)),
      before: clamp(amountFraction(group.comparedSpending, larger)),
    };
  });

  protected readonly others = computed<Said | null>(() => {
    const count = this.report().currencies.length - 1;
    if (count < 1) {
      return null;
    }
    return count === 1
      ? { key: 'home.spending.otherCurrencyOne' }
      : { key: 'home.spending.otherCurrencies', params: { count } };
  });

  protected percent(bar: Bar): number {
    return Math.min(1, Math.max(0, bar.fraction)) * 100;
  }
}
