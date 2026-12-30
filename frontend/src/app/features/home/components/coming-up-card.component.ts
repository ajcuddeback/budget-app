import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { shiftDate } from '../../../core/period';
import { ChipComponent } from '../../../shared/components/chip.component';
import { PayLinkComponent } from '../../../shared/components/pay-link.component';
import { Bill, IncomeSource } from '../../bills/data/bills.models';

/** How far ahead Coming up looks: today and the thirteen days after it. */
export const COMING_UP_DAYS = 14;
/** At most this many on one side of one day; the rest are counted ("+2 more"). */
export const PER_SIDE = 3;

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

interface Item extends ComingUp {
  /** Signed for reading: a true minus out, a plus in (`design/README.md`). */
  shown: string;
}

/** One stop on the timeline: the overdue bills, or one day of the fourteen. */
interface Column {
  key: string;
  kind: 'overdue' | 'today' | 'day';
  /** "21", or "Sep 1" where a month starts: the axis label. */
  short: string;
  /** "Friday, Aug 21": what a screen reader hears, and the label on a narrow screen. */
  long: string;
  /** Money in, drawn above the line. */
  ins: Item[];
  /** Money out, drawn below it. */
  outs: Item[];
  moreIns: number;
  moreOuts: number;
}

/**
 * Coming up as a two-week timeline (`dashboard.md`, *Coming up*): overdue bills at the start, then
 * today and the thirteen days after it, money in above the line and money out below. On a narrow
 * card the same list reads as a rail of dates, each with what falls on it.
 *
 * Reads the occurrences and paychecks the bills and income endpoints projected for the month (and
 * the next one when the window crosses month end). `overdue` and `received` are the server's.
 * Position, sign and words say in or out; the colours only repeat it.
 */
@Component({
  selector: 'app-coming-up-card',
  imports: [ChipComponent, PayLinkComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (any()) {
      <p class="legend" aria-hidden="true">
        <span><span class="swatch in"></span>{{ 'home.comingUp.moneyIn' | t }}</span>
        <span><span class="swatch out"></span>{{ 'home.comingUp.moneyOut' | t }}</span>
      </p>
    }
    <ol
      class="tl"
      [class.none]="!any()"
      [class.has-overdue]="hasOverdue()"
      [attr.aria-label]="'home.comingUp.list' | t"
    >
      @for (column of columns(); track column.key) {
        @let empty = column.ins.length === 0 && column.outs.length === 0;
        <li
          class="col"
          [class]="'is-' + column.kind"
          [class.empty]="empty"
          [attr.aria-hidden]="empty ? 'true' : null"
        >
          <span class="day">
            @switch (column.kind) {
              @case ('overdue') {
                <app-chip tone="negative">{{ 'home.comingUp.overdue' | t }}</app-chip>
              }
              @case ('today') {
                <span class="today">{{ column.short }}</span>
              }
              @default {
                <span class="short" aria-hidden="true">{{ column.short }}</span>
                <span class="long">{{ column.long }}</span>
              }
            }
          </span>
          @if (column.ins.length > 0) {
            <ul class="side ins">
              @for (item of column.ins; track item.key) {
                <li class="item in">
                  <span class="dot" aria-hidden="true"></span>
                  <span class="name" dir="auto">{{ item.name }}</span>
                  <span class="amount">{{ item.shown }}</span>
                </li>
              }
              @if (column.moreIns > 0) {
                <li class="more">{{ 'home.comingUp.more' | t: { count: column.moreIns } }}</li>
              }
            </ul>
          }
          @if (column.outs.length > 0) {
            <ul class="side outs">
              @for (item of column.outs; track item.key) {
                <li class="item out" [class.overdue]="item.overdue">
                  <span class="dot" aria-hidden="true"></span>
                  <span class="name" dir="auto">{{ item.name }}</span>
                  <span class="amount">{{ item.shown }}</span>
                  @if (item.payAtUrl) {
                    <span class="pay"
                      ><app-pay-link [url]="item.payAtUrl" [host]="item.payAtHost"
                    /></span>
                  }
                </li>
              }
              @if (column.moreOuts > 0) {
                <li class="more">{{ 'home.comingUp.more' | t: { count: column.moreOuts } }}</li>
              }
            </ul>
          }
        </li>
      }
    </ol>
    @if (!any()) {
      <p class="card-note">{{ 'home.comingUp.empty' | t }}</p>
    }
  `,
  styles: `
    :host {
      display: block;
      container-type: inline-size;
    }
    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1) var(--space-4);
      margin: 0 0 var(--space-3);
      font-size: var(--text-small);
      color: var(--ink-2);
    }
    .legend > span {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
    }
    .swatch {
      inline-size: var(--space-3);
      block-size: var(--space-3);
      border-radius: var(--radius-xs);
    }
    .swatch.in,
    .in .dot {
      background: var(--chart-3);
    }
    .swatch.out,
    .out .dot {
      background: var(--chart-2);
    }
    .out.overdue .dot {
      background: var(--negative);
    }
    .tl {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .side {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .name {
      overflow-wrap: anywhere;
    }
    .amount {
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
      white-space: nowrap;
    }
    .item.out .amount {
      font-weight: var(--weight-medium);
    }
    .more,
    .pay {
      font-size: var(--text-small);
      color: var(--ink-2);
    }
    .today {
      display: inline-block;
      padding: 0 var(--space-2);
      border-radius: var(--radius-pill);
      background: var(--ink);
      color: var(--surface);
      font-weight: var(--weight-bold);
    }
    .dot {
      flex: none;
      inline-size: var(--space-2);
      block-size: var(--space-2);
      border-radius: var(--radius-pill);
    }

    /* Narrow: a rail of dates, each with what falls on it. */
    .tl {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    .col {
      display: grid;
      grid-template-columns: minmax(6rem, auto) minmax(0, 1fr);
      gap: var(--space-1) var(--space-3);
      align-items: start;
    }
    .col.empty,
    .short {
      display: none;
    }
    .day {
      grid-row: 1 / span 2;
      font-size: var(--text-small);
      font-weight: var(--weight-bold);
      color: var(--ink-2);
    }
    .side {
      grid-column: 2;
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
    }
    .item {
      display: grid;
      grid-template-columns: auto minmax(0, 1fr) auto;
      align-items: center;
      gap: var(--space-1) var(--space-3);
    }
    .item .pay {
      grid-column: 2 / -1;
    }

    /* Wide, or nothing to list: the timeline, money in above the line and money out below. */
    @container (min-width: 40rem) {
      .tl {
        display: grid;
        grid-auto-flow: column;
        grid-auto-columns: minmax(0, 1fr);
        grid-template-rows: auto auto auto;
        gap: 0 var(--space-1);
      }
      .tl.has-overdue {
        grid-template-columns: minmax(max-content, 1.5fr);
      }
      .col,
      .col.empty {
        display: grid;
        grid-row: 1 / span 3;
        grid-template-rows: subgrid;
        grid-template-columns: minmax(0, 1fr);
        gap: 0;
        text-align: center;
      }
      .col.is-overdue {
        margin-inline-end: var(--space-3);
        padding-inline-end: var(--space-3);
        border-inline-end: 1px solid var(--line);
      }
      .day {
        grid-row: 2;
        grid-column: 1;
        padding-block: var(--space-1);
        background: linear-gradient(var(--line-strong), var(--line-strong)) center / 100% 1px
          no-repeat;
        font-size: var(--text-micro);
        white-space: nowrap;
      }
      .day > * {
        position: relative;
        padding-inline: var(--space-1);
        background: var(--surface);
      }
      .day > .today {
        padding-inline: var(--space-2);
        background: var(--ink);
      }
      .short {
        display: inline;
      }
      .long {
        position: absolute;
        inline-size: 1px;
        block-size: 1px;
        overflow: hidden;
        clip-path: inset(50%);
        white-space: nowrap;
      }
      .side {
        grid-column: 1;
        align-items: center;
        position: relative;
        gap: var(--space-1);
      }
      .ins {
        grid-row: 1;
        align-self: end;
        padding-block-end: calc(var(--space-6) + var(--space-2));
      }
      .outs {
        grid-row: 3;
        align-self: start;
        padding-block-start: calc(var(--space-6) + var(--space-2));
      }
      .ins::after,
      .outs::before {
        content: '';
        position: absolute;
        inset-inline-start: calc(50% - 1px);
        inline-size: 2px;
        block-size: var(--space-6);
        background: var(--chart-3);
      }
      .ins::after {
        inset-block-end: 0;
      }
      .outs::before {
        inset-block-start: 0;
        background: var(--chart-2);
      }
      .is-overdue .outs::before {
        background: var(--negative);
      }
      .item {
        display: flex;
        flex-direction: column;
        align-items: center;
        gap: 0;
        font-size: var(--text-small);
      }
      .dot {
        display: none;
      }
    }
    /* With nothing to list the axis still shows, at any width: a timeline waiting to fill. */
    .tl.none {
      display: grid;
      grid-auto-flow: column;
      grid-auto-columns: minmax(0, 1fr);
      gap: 0;
    }
    .tl.none .col {
      display: block;
      text-align: center;
    }
    .tl.none .day {
      display: block;
      background: linear-gradient(var(--line-strong), var(--line-strong)) center / 100% 1px
        no-repeat;
      font-size: var(--text-micro);
    }
    .tl.none .day > * {
      background: var(--surface);
    }
    .tl.none .day > .today {
      padding-inline: var(--space-2);
      background: var(--ink);
    }
    .tl.none .short {
      display: inline;
    }
    .tl.none .long {
      display: none;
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

  private readonly items = computed<Item[]>(() =>
    comingUp(this.bills(), this.income(), this.today()).map((row) => ({
      ...row,
      shown: `${row.kind === 'pay' ? '+' : '\u2212'}${this.i18n.formatMoney(row.amount, row.currency)}`,
    })),
  );

  protected readonly any = computed(() => this.items().length > 0);
  protected readonly hasOverdue = computed(() => this.items().some((item) => item.overdue));

  protected readonly columns = computed<Column[]>(() => {
    const today = this.today();
    const items = this.items();
    const columns: Column[] = [];
    const overdue = items.filter((item) => item.overdue);
    if (overdue.length > 0) {
      columns.push(column('overdue', 'overdue', '', '', [], overdue));
    }
    for (let step = 0; step < COMING_UP_DAYS; step++) {
      const date = shiftDate(today, step);
      const on = items.filter((item) => !item.overdue && item.date === date);
      const day = Number(date.slice(8));
      const short =
        step === 0
          ? this.i18n.t('home.comingUp.today')
          : day === 1
            ? this.i18n.formatShortDate(date)
            : this.i18n.formatCount(day);
      const long = step === 0 ? short : this.i18n.formatDayHeading(date);
      columns.push(
        column(
          date,
          step === 0 ? 'today' : 'day',
          short,
          long,
          on.filter((item) => item.kind === 'pay'),
          on.filter((item) => item.kind === 'bill'),
        ),
      );
    }
    return columns;
  });
}

function column(
  key: string,
  kind: Column['kind'],
  short: string,
  long: string,
  ins: Item[],
  outs: Item[],
): Column {
  return {
    key,
    kind,
    short,
    long,
    ins: ins.slice(0, PER_SIDE),
    outs: outs.slice(0, PER_SIDE),
    moreIns: Math.max(0, ins.length - PER_SIDE),
    moreOuts: Math.max(0, outs.length - PER_SIDE),
  };
}

/** Everything Coming up shows, in its order, before it is put into words. */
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
    );
}
