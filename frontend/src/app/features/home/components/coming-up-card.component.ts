import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { daysBetween, shiftDate } from '../../../core/period';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { PayLinkComponent } from '../../../shared/components/pay-link.component';
import { Bill, IncomeSource } from '../../bills/data/bills.models';

/** How far ahead Coming up looks: today and the thirteen days after it. */
export const COMING_UP_DAYS = 14;
const MOST = 5;

/** One bill occurrence or paycheck in the window, before it is put into words. */
export interface ComingUp {
  key: string;
  kind: 'bill' | 'pay';
  name: string;
  date: string;
  amount: string;
  currency: string;
  overdue: boolean;
  /** The account a paycheck goes into. */
  account: string | null;
  category: string | null;
  parentCategory: string | null;
  payAtUrl: string | null;
  payAtHost: string | null;
}

interface Row extends ComingUp {
  meta: string;
  /** Signed for reading: a true minus out, a plus in (`design/README.md`). */
  shown: string;
}

/**
 * Bills still due and paychecks still to come (`dashboard.md`, *Coming up*): overdue bills first,
 * then the next two weeks by date, bills before pay on the same day, at most five.
 *
 * Reads the occurrences and paychecks the bills and income endpoints projected for the month (and
 * the next one when the window crosses month end). `overdue` and `received` are the server's.
 */
@Component({
  selector: 'app-coming-up-card',
  imports: [AvatarComponent, ChipComponent, PayLinkComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (rows().length === 0) {
      <p class="card-note">{{ 'home.comingUp.empty' | t }}</p>
    } @else {
      <ul class="rows">
        @for (row of rows(); track row.key) {
          <li class="row">
            @if (row.kind === 'pay') {
              <app-avatar size="sm" icon="briefcase" [name]="row.name" />
            } @else {
              <app-avatar
                size="sm"
                [name]="row.name"
                [category]="row.category"
                [parentCategory]="row.parentCategory"
              />
            }
            <div class="row-main">
              <span class="row-title" dir="auto">{{ row.name }}</span>
              <span class="row-sub">{{ row.meta }}</span>
              @if (row.payAtUrl) {
                <span class="row-sub">
                  <app-pay-link [url]="row.payAtUrl" [host]="row.payAtHost" />
                </span>
              }
            </div>
            <div class="cluster figure">
              @if (row.overdue) {
                <app-chip tone="negative" icon="alert">{{ 'home.comingUp.overdue' | t }}</app-chip>
              }
              <span class="amount" [class.in]="row.kind === 'pay'">{{ row.shown }}</span>
            </div>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    .row {
      gap: var(--space-3);
      padding-block: var(--space-3);
    }
    .row-main {
      flex: 1 1 10rem;
    }
    .amount {
      font-variant-numeric: var(--numeric);
      color: var(--ink);
    }
    .amount.in {
      font-weight: var(--weight-bold);
    }
  `,
})
export class ComingUpCardComponent {
  private readonly i18n = inject(I18nService);

  /** This month's bills, and next month's when the window reaches into it. */
  readonly bills = input.required<readonly Bill[]>();
  /** This month's income sources, and next month's likewise; none when they could not be read. */
  readonly income = input<readonly IncomeSource[]>([]);
  /** `YYYY-MM-DD`, the device's own today. */
  readonly today = input.required<string>();

  protected readonly rows = computed<Row[]>(() =>
    comingUp(this.bills(), this.income(), this.today()).map((row) => ({
      ...row,
      meta: this.meta(row),
      shown: `${row.kind === 'pay' ? '+' : '\u2212'}${this.i18n.formatMoney(row.amount, row.currency)}`,
    })),
  );

  private meta(row: ComingUp): string {
    if (row.overdue) {
      return this.i18n.t('home.comingUp.wasDue', { date: this.i18n.formatDate(row.date) });
    }
    const days = daysBetween(this.today(), row.date);
    const when =
      days <= 0
        ? this.i18n.t('home.comingUp.today')
        : days === 1
          ? this.i18n.t('home.comingUp.tomorrow')
          : this.i18n.t('home.comingUp.inDays', { count: days });
    return row.account ? this.i18n.t('home.comingUp.into', { when, account: row.account }) : when;
  }
}

/** What Coming up lists, in its order, before it is put into words. */
export function comingUp(
  bills: readonly Bill[],
  income: readonly IncomeSource[],
  today: string,
): ComingUp[] {
  const last = shiftDate(today, COMING_UP_DAYS - 1);
  const soon = (date: string) => date >= today && date <= last;
  const rows: ComingUp[] = [];
  for (const bill of bills) {
    for (const occurrence of bill.occurrences) {
      if (occurrence.status === 'DUE' && (occurrence.overdue || soon(occurrence.dueDate))) {
        rows.push({
          key: `bill|${bill.id}|${occurrence.dueDate}`,
          kind: 'bill',
          name: bill.name,
          date: occurrence.dueDate,
          amount: occurrence.expectedAmount,
          currency: bill.currency,
          overdue: occurrence.overdue,
          account: null,
          category: bill.categoryName,
          parentCategory: bill.categoryParentName,
          payAtUrl: bill.payAtUrl ?? null,
          payAtHost: bill.payAtHost ?? null,
        });
      }
    }
  }
  for (const source of income) {
    for (const paycheck of source.paychecks) {
      if (!paycheck.received && soon(paycheck.payDate)) {
        rows.push({
          key: `pay|${source.id}|${paycheck.payDate}`,
          kind: 'pay',
          name: source.name,
          date: paycheck.payDate,
          amount: paycheck.plannedAmount,
          currency: paycheck.currency,
          overdue: false,
          account: source.accountName,
          category: null,
          parentCategory: null,
          payAtUrl: null,
          payAtHost: null,
        });
      }
    }
  }
  const seen = new Set<string>();
  return rows
    .filter((row) => !seen.has(row.key) && !!seen.add(row.key))
    .sort(
      (a, b) =>
        Number(b.overdue) - Number(a.overdue) ||
        a.date.localeCompare(b.date) ||
        Number(a.kind === 'pay') - Number(b.kind === 'pay') ||
        a.name.localeCompare(b.name),
    )
    .slice(0, MOST);
}
