import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { daysBetween, shiftDate } from '../../../core/period';
import { PayLinkComponent } from '../../../shared/components/pay-link.component';
import { Bill } from '../../bills/data/bills.models';

/** How far ahead Coming up looks: today and the thirteen days after it. */
export const COMING_UP_DAYS = 14;
const MOST = 5;

interface Row {
  key: string;
  name: string;
  dueDate: string;
  amount: string;
  currency: string;
  overdue: boolean;
  when: { key: MessageKey; params?: MessageParams };
  payAtUrl: string | null;
  payAtHost: string | null;
}

/**
 * Bills still due: overdue ones first, then the next two weeks by date, at most five.
 *
 * Reads the occurrences the bills endpoint projected for the month (and the next one when the
 * window crosses month end). `overdue` is the server's flag; nothing here decides it.
 */
@Component({
  selector: 'app-coming-up-card',
  imports: [DateOnlyPipe, MoneyPipe, TranslatePipe, PayLinkComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (rows().length === 0) {
      <p class="card-note">{{ 'home.comingUp.empty' | t }}</p>
    } @else {
      <ul class="rows">
        @for (row of rows(); track row.key) {
          <li class="row">
            <div class="row-main">
              <span class="row-title" dir="auto">{{ row.name }}</span>
              <span class="row-sub">
                @if (row.overdue) {
                  {{ row.dueDate | dateOnly }}
                } @else {
                  {{ row.when.key | t: row.when.params }}
                }
              </span>
              @if (row.payAtUrl) {
                <span class="row-sub">
                  <app-pay-link [url]="row.payAtUrl" [host]="row.payAtHost" />
                </span>
              }
            </div>
            <div class="cluster figure">
              @if (row.overdue) {
                <span class="tag tag-negative">{{ 'bills.overdue' | t }}</span>
              }
              <span class="amount">{{ row.amount | money: row.currency }}</span>
            </div>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    .row {
      padding-block: var(--space-3);
    }

    .row-main {
      flex-basis: 10rem;
    }

    .amount {
      font-variant-numeric: tabular-nums;
      font-weight: 600;
    }
  `,
})
export class ComingUpCardComponent {
  /** This month's bills, and next month's when the window reaches into it. */
  readonly bills = input.required<readonly Bill[]>();
  /** `YYYY-MM-DD`, the device's own today. */
  readonly today = input.required<string>();

  protected readonly rows = computed<Row[]>(() => {
    const today = this.today();
    const last = shiftDate(today, COMING_UP_DAYS - 1);
    const rows: Row[] = [];
    for (const bill of this.bills()) {
      for (const occurrence of bill.occurrences) {
        const soon = occurrence.dueDate >= today && occurrence.dueDate <= last;
        if (occurrence.status !== 'DUE' || !(occurrence.overdue || soon)) {
          continue;
        }
        rows.push({
          key: `${bill.id}|${occurrence.dueDate}`,
          name: bill.name,
          dueDate: occurrence.dueDate,
          amount: occurrence.expectedAmount,
          currency: bill.currency,
          overdue: occurrence.overdue,
          when: when(daysBetween(today, occurrence.dueDate)),
          payAtUrl: bill.payAtUrl ?? null,
          payAtHost: bill.payAtHost ?? null,
        });
      }
    }
    return rows
      .sort(
        (a, b) =>
          Number(b.overdue) - Number(a.overdue) ||
          a.dueDate.localeCompare(b.dueDate) ||
          a.name.localeCompare(b.name),
      )
      .slice(0, MOST);
  });
}

function when(days: number): Row['when'] {
  if (days <= 0) {
    return { key: 'home.comingUp.today' };
  }
  if (days === 1) {
    return { key: 'home.comingUp.tomorrow' };
  }
  return { key: 'home.comingUp.inDays', params: { count: days } };
}
