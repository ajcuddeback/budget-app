import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { amountFraction, sameAmount } from '../../../core/money';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { BillsPage } from '../../bills/data/bills.models';
import { unpaidBills } from '../data/budget';

/**
 * **Bills this month** on Budget: what is still to pay of the month's bills, a bar of the paid
 * share, and the next three unpaid, overdue first. Every figure is the server's own.
 */
@Component({
  selector: 'app-bills-month-card',
  imports: [AvatarComponent, ChipComponent, MoneyPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let page = bills();
    @if (page.content.length === 0 || noneThisMonth()) {
      <p class="card-note">{{ 'budget.bills.none' | t }}</p>
    } @else {
      <p class="headline">
        {{
          'budget.bills.stillToPay'
            | t
              : {
                  outstanding: page.outstanding | money: page.currency,
                  total: page.total | money: page.currency,
                }
        }}
      </p>
      <span class="track" aria-hidden="true">
        <span class="fill" [style.width.%]="paidPercent()"></span>
      </span>
      @if (rows().length === 0) {
        <p class="card-note">{{ 'budget.bills.allPaid' | t }}</p>
      } @else {
        <ul class="rows">
          @for (row of rows(); track row.key) {
            <li class="row">
              <app-avatar
                class="mark"
                size="sm"
                [name]="row.name"
                [category]="row.categoryName"
                [parentCategory]="row.categoryParentName"
              />
              <span class="name" dir="auto">{{ row.name }}</span>
              <span class="meta">
                @if (row.overdue) {
                  <app-chip tone="negative">{{ 'bills.overdue' | t }}</app-chip>
                }
                {{ 'budget.bills.due' | t: { date: dueOn(row.dueDate) } }}
              </span>
              <span class="amount">{{ row.amount | money: row.currency }}</span>
            </li>
          }
        </ul>
      }
    }
    <p class="card-note">
      <a class="link" routerLink="/bills">{{ 'budget.bills.all' | t }}</a>
    </p>
  `,
  styles: `
    .headline {
      margin: 0 0 var(--space-3);
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
    }

    .track {
      display: block;
      block-size: var(--bar-h);
      background: var(--jar-track);
      border-radius: var(--radius-pill);
      overflow: hidden;
    }

    .fill {
      display: block;
      block-size: 100%;
      background: var(--brand);
      border-radius: var(--radius-pill);
    }

    .rows {
      display: grid;
      gap: var(--space-3);
      margin: var(--space-4) 0;
      padding: 0;
      list-style: none;
    }

    .row {
      display: grid;
      grid-template-columns: auto 1fr auto;
      align-items: center;
      gap: 0 var(--space-3);
    }

    .name {
      font-weight: var(--weight-medium);
      overflow-wrap: anywhere;
    }

    .mark {
      grid-row: 1 / span 2;
    }

    .meta {
      grid-row: 2;
      grid-column: 2;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-1) var(--space-2);
      font-size: var(--text-small);
      color: var(--ink-3);
    }

    .meta app-chip {
      flex: none;
      white-space: nowrap;
    }

    .amount {
      grid-row: 1 / span 2;
      grid-column: 3;
      font-variant-numeric: var(--numeric);
    }
  `,
})
export class BillsMonthCardComponent {
  private readonly i18n = inject(I18nService);
  readonly bills = input.required<BillsPage>();

  protected readonly rows = computed(() => unpaidBills(this.bills().content));
  protected readonly noneThisMonth = computed(() => sameAmount(this.bills().total, '0'));

  /** The paid share, for the bar's width only: `1 − outstanding ÷ total`. */
  protected readonly paidPercent = computed(() => {
    const { outstanding, total } = this.bills();
    const unpaid = amountFraction(outstanding, total) ?? 0;
    return Math.min(1, Math.max(0, 1 - unpaid)) * 100;
  });

  /** "August 10": the month and day, in the viewer's locale. */
  protected dueOn(date: string): string {
    return this.i18n.formatMonthDay(Number(date.slice(5, 7)), Number(date.slice(8, 10)));
  }
}
