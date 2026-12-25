import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/i18n/i18n.service';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { sameAmount } from '../../../core/money';
import { currentPeriod } from '../../../core/period';
import {
  CommittedBreakdown,
  CommittedLine,
  DebtPaymentItem,
  NotCountedItem,
  NotInPlanLine,
  OverPlanLine,
} from '../data/bills.models';

type PartKey = 'bills' | 'envelopes' | 'debtPayments' | 'goals';
type ExtraKey = 'overPlan' | 'notInPlan';

interface PlannedExtraRow {
  readonly id: string;
  readonly counted: string;
  /** The plan can spend none of it: no debt can take the money. */
  readonly uncounted: boolean;
  readonly label: string;
}

interface Part {
  readonly key: PartKey;
  readonly label: MessageKey;
  readonly line: CommittedLine;
}

const LABELS: Record<PartKey, MessageKey> = {
  bills: 'bills.committed.bills',
  envelopes: 'bills.committed.envelopes',
  debtPayments: 'bills.committed.debtPayments',
  goals: 'bills.committed.goals',
};

const REASONS: Record<string, MessageKey> = {
  NOTHING_THIS_MONTH: 'bills.committed.reason.NOTHING_THIS_MONTH',
  OTHER_CURRENCY: 'bills.committed.reason.OTHER_CURRENCY',
  ARCHIVED: 'bills.committed.reason.ARCHIVED',
  PAID_OFF_BY_PLAN: 'bills.committed.reason.PAID_OFF_BY_PLAN',
};

/**
 * **Committed this month** and its four parts (ADR-0049), each opening the items it adds up. A part
 * at zero with items behind it says why, each item linked to where it is changed. Every figure is
 * the server's; nothing is added up here.
 */
@Component({
  selector: 'app-committed-parts',
  imports: [MoneyPipe, DateOnlyPipe, TranslatePipe, RouterLink, NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="parts">
      @for (part of parts(); track part.key) {
        <li class="part">
          <button
            type="button"
            class="part-toggle"
            [attr.aria-expanded]="open() === part.key"
            [attr.aria-controls]="'committed-' + part.key"
            (click)="toggle(part.key)"
          >
            <span class="part-name">
              <span class="chevron" aria-hidden="true">{{ open() === part.key ? '▾' : '▸' }}</span>
              {{ part.label | t }}
            </span>
            <span class="part-amount">{{ part.line.amount | money: currency() }}</span>
          </button>
          @if (part.key === 'envelopes' && zero(part.line) && part.line.notCounted.length > 0) {
            <!-- "No envelopes for December. Groceries repeats from January", or "… — add one". -->
            <div class="why">
              <p class="card-note">
                {{ 'bills.committed.noEnvelopes' | t: { month: monthName() } }}
                <a class="link" routerLink="/envelopes" [queryParams]="{ period: period() }">{{
                  'bills.committed.addEnvelope' | t
                }}</a>
              </p>
              <ng-container
                *ngTemplateOutlet="notCountedList; context: { $implicit: part }"
              ></ng-container>
            </div>
          } @else if (zero(part.line) && part.line.notCounted.length > 0) {
            <div class="why">
              <p class="card-note">{{ 'bills.committed.zeroWhy' | t }}</p>
              <ng-container
                *ngTemplateOutlet="notCountedList; context: { $implicit: part }"
              ></ng-container>
            </div>
          }
          @if (open() === part.key) {
            <div class="detail" [id]="'committed-' + part.key">
              @if (
                part.line.items.length === 0 &&
                !planExtra(part.key) &&
                plannedExtras(part.key).length === 0
              ) {
                <p class="card-note">{{ 'bills.committed.none' | t }}</p>
              } @else {
                <ul class="items">
                  @for (item of part.line.items; track item.id) {
                    <li class="item">
                      @if (billName(item); as bill) {
                        <span>{{ 'bills.committed.paidBy' | t: { debt: item.name, bill } }}</span>
                      } @else {
                        <span>{{ item.name }}</span>
                      }
                      <span class="item-amount">{{ item.amount | money: currency() }}</span>
                    </li>
                  }
                  @if (planExtra(part.key); as extra) {
                    <li class="item">
                      <span>{{ 'bills.committed.planExtra' | t }}</span>
                      <span class="item-amount">{{ extra | money: currency() }}</span>
                    </li>
                  }
                  <!-- #68: each planned extra in this month is its own row, counted whether or not
                       it is paid yet. What the plan cannot spend is said, not hidden. -->
                  @for (planned of plannedExtras(part.key); track planned.id) {
                    <li class="item">
                      <span>
                        {{ planned.label }}
                        @if (planned.uncounted) {
                          <span class="reason">{{
                            'bills.committed.plannedExtraNotCounted' | t
                          }}</span>
                        }
                      </span>
                      <span class="item-amount">{{ planned.counted | money: currency() }}</span>
                      @if (canWrite()) {
                        <span class="item-buttons">
                          @if (!pastMonth()) {
                            <button
                              type="button"
                              class="btn btn-secondary btn-small"
                              [disabled]="extrasBusy()"
                              [attr.aria-label]="
                                'bills.committed.plannedExtraEdit' | t: { label: planned.label }
                              "
                              (click)="extraEdited.emit(planned.id)"
                            >
                              {{ 'common.edit' | t }}
                            </button>
                          }
                          <button
                            type="button"
                            class="btn btn-secondary btn-small"
                            [disabled]="extrasBusy()"
                            [attr.aria-label]="
                              'bills.committed.plannedExtraDelete' | t: { label: planned.label }
                            "
                            (click)="extraRemoved.emit(planned.id)"
                          >
                            {{ 'common.delete' | t }}
                          </button>
                        </span>
                      }
                    </li>
                  }
                </ul>
              }
              @if (!zero(part.line) && part.line.notCounted.length > 0) {
                <p class="card-note">{{ 'bills.committed.notCounted' | t }}</p>
                <ng-container
                  *ngTemplateOutlet="notCountedList; context: { $implicit: part }"
                ></ng-container>
              }
              @if (part.key === 'envelopes') {
                <p class="card-note">
                  <a class="link" routerLink="/envelopes" [queryParams]="{ period: period() }">{{
                    'bills.committed.envelopesFor' | t: { month: monthName() }
                  }}</a>
                </p>
              }
            </div>
          }
        </li>
      }
      @if (overPlan(); as over) {
        <li class="part">
          <button
            type="button"
            class="part-toggle"
            [attr.aria-expanded]="open() === 'overPlan'"
            aria-controls="committed-overPlan"
            (click)="toggle('overPlan')"
          >
            <span class="part-name">
              <span class="chevron" aria-hidden="true">{{
                open() === 'overPlan' ? '▾' : '▸'
              }}</span>
              {{ 'bills.committed.overPlan' | t }}
            </span>
            <span class="part-amount">{{ over.amount | money: currency() }}</span>
          </button>
          @if (open() === 'overPlan') {
            <div class="detail" id="committed-overPlan">
              <ul class="items">
                @for (item of over.items; track item.id) {
                  <li class="item">
                    <span>
                      {{ item.name }}
                      @if (item.archived) {
                        <span class="reason aside"
                          >({{ 'bills.committed.overPlan.archived' | t }})</span
                        >
                      }
                      <span class="reason aside">{{
                        'bills.committed.overPlan.item'
                          | t
                            : {
                                spent: item.spent | money: currency(),
                                allocated: item.allocated | money: currency(),
                              }
                      }}</span>
                    </span>
                    <span class="item-amount">{{ item.amount | money: currency() }}</span>
                  </li>
                }
              </ul>
            </div>
          }
        </li>
      }
      @if (nonZero(movedToInvestments())) {
        <!-- #161: not spending, but it left the accounts, so it is part of what is committed. -->
        <li class="part" data-testid="committed-moved">
          <span class="part-toggle">
            <span class="part-name">{{ 'bills.summary.movedToInvestments' | t }}</span>
            <span class="part-amount">{{ movedToInvestments() | money: currency() }}</span>
          </span>
        </li>
      }
      @if (notInPlan(); as outside) {
        <li class="part">
          <button
            type="button"
            class="part-toggle"
            [attr.aria-expanded]="open() === 'notInPlan'"
            aria-controls="committed-notInPlan"
            (click)="toggle('notInPlan')"
          >
            <span class="part-name">
              <span class="chevron" aria-hidden="true">{{
                open() === 'notInPlan' ? '▾' : '▸'
              }}</span>
              {{ 'bills.committed.notInPlan' | t }}
            </span>
            <span class="part-amount">{{ outside.amount | money: currency() }}</span>
          </button>
          @if (open() === 'notInPlan') {
            <div class="detail" id="committed-notInPlan">
              <ul class="items">
                @for (item of outside.items; track item.transactionId) {
                  <li class="item">
                    <span>
                      <a
                        class="link"
                        routerLink="/transactions"
                        [queryParams]="{ transaction: item.transactionId }"
                        >{{ item.payeeName || ('bills.committed.notInPlan.noPayee' | t) }}</a
                      >
                      <span class="reason aside"
                        >{{ item.date | dateOnly }} · {{ item.accountName }}</span
                      >
                    </span>
                    <span class="item-amount">{{ item.amount | money: currency() }}</span>
                  </li>
                }
                @if (moreItems(outside); as more) {
                  <li class="item">
                    <span class="reason">{{
                      'bills.committed.notInPlan.more' | t: { count: more }
                    }}</span>
                  </li>
                }
                @if (nonZero(outside.goalWithdrawals)) {
                  <li class="item">
                    <span>{{ 'bills.committed.notInPlan.goalWithdrawals' | t }}</span>
                    <span class="item-amount">{{
                      outside.goalWithdrawals | money: currency()
                    }}</span>
                  </li>
                }
              </ul>
            </div>
          }
        </li>
      }
    </ul>

    <ng-template #notCountedList let-part>
      <ul class="items">
        @for (item of part.line.notCounted; track item.id) {
          <li class="item">
            @if (item.repeatsFrom) {
              <a
                class="link"
                routerLink="/envelopes"
                [queryParams]="{ period: item.repeatsFrom }"
                >{{
                  'bills.committed.repeatsFrom'
                    | t: { name: item.name, month: formatMonth(item.repeatsFrom) }
                }}</a
              >
            } @else {
              <a
                class="link"
                [routerLink]="link(part.key, item).path"
                [queryParams]="link(part.key, item).query"
                [fragment]="link(part.key, item).fragment"
                >{{ item.name }}</a
              >
              @if (reason(item); as why) {
                &ngsp;<span class="reason">{{ why | t }}</span>
              }
            }
          </li>
        }
      </ul>
    </ng-template>
  `,
  styles: `
    .parts,
    .items {
      list-style: none;
      margin: 0;
      padding: 0;
    }

    .part {
      border-top: 1px solid var(--color-divider);
    }

    .part-toggle {
      display: flex;
      justify-content: space-between;
      gap: var(--space-3);
      width: 100%;
      padding: var(--space-2) 0;
      border: 0;
      background: none;
      color: inherit;
      font: inherit;
      text-align: start;
      cursor: pointer;
    }

    .chevron {
      display: inline-block;
      width: 1em;
      color: var(--color-muted);
    }

    .part-amount,
    .item-amount {
      font-variant-numeric: tabular-nums;
      white-space: nowrap;
    }

    .why,
    .detail {
      padding: 0 0 var(--space-2) var(--space-4);
    }

    .item {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      gap: var(--space-1) var(--space-3);
      padding: var(--space-1) 0;
    }

    .item-buttons {
      display: flex;
      gap: var(--space-2);
      flex-basis: 100%;
      justify-content: flex-end;
    }

    .reason {
      color: var(--color-muted);
    }

    .list-label {
      margin-block: var(--space-2) 0;
    }

    .aside {
      margin-inline-start: var(--space-2);
    }
  `,
})
export class CommittedPartsComponent {
  private readonly i18n = inject(I18nService);

  readonly breakdown = input.required<CommittedBreakdown>();
  /** #161: money moved into investments this month. A plain line, shown when there is some. */
  readonly movedToInvestments = input<string | undefined>(undefined);
  readonly currency = input.required<string>();
  /** The month on screen, `YYYY-MM`: the Envelopes part links to that month's envelopes. */
  readonly period = input.required<string>();
  /** A member may change a planned extra; a viewer sees the rows and no control (#124). */
  readonly canWrite = input(false);
  /** A request for one of the rows is in flight. */
  readonly extrasBusy = input(false);

  /** Edit asks the page for the row's full data; Delete asks it to confirm. By the row's id. */
  readonly extraEdited = output<string>();
  readonly extraRemoved = output<string>();

  /** A month that has passed is history: a planned extra in it is deleted, never changed. */
  protected readonly pastMonth = computed(() => this.period() < currentPeriod());

  protected readonly monthName = computed(() => this.i18n.formatMonth(this.period()));

  protected formatMonth(period: string): string {
    return this.i18n.formatMonth(period);
  }

  protected readonly open = signal<PartKey | ExtraKey | null>(null);

  protected readonly parts = computed<readonly Part[]>(() => {
    const breakdown = this.breakdown();
    return (['bills', 'envelopes', 'debtPayments', 'goals'] as const).map((key) => ({
      key,
      label: LABELS[key],
      line: breakdown[key],
    }));
  });

  protected toggle(key: PartKey | ExtraKey): void {
    this.open.update((current) => (current === key ? null : key));
  }

  /** Each shows only when the server sent it and it is more than nothing (ADR-0064). */
  protected readonly overPlan = computed<OverPlanLine | null>(() => {
    const line = this.breakdown().overPlan;
    return line && !sameAmount(line.amount, '0') ? line : null;
  });

  protected readonly notInPlan = computed<NotInPlanLine | null>(() => {
    const line = this.breakdown().notInPlan;
    return line && !sameAmount(line.amount, '0') ? line : null;
  });

  /** How many outflows the list leaves out, for "and 12 more". */
  protected moreItems(line: NotInPlanLine): number {
    return line.truncated ? Math.max(0, line.itemCount - line.items.length) : 0;
  }

  protected nonZero(amount: string | undefined): boolean {
    return amount !== undefined && !sameAmount(amount, '0');
  }

  protected zero(line: CommittedLine): boolean {
    return sameAmount(line.amount, '0');
  }

  /** The payoff plan's monthly extra, shown as its own row of the debt payments (ADR-0052). */
  protected planExtra(key: PartKey): string | null {
    return key === 'debtPayments' ? (this.breakdown().debtPayments.planExtra ?? null) : null;
  }

  /** This month's planned extras (#68), each worded; empty for any other part or an older server. */
  protected plannedExtras(key: PartKey): readonly PlannedExtraRow[] {
    if (key !== 'debtPayments') {
      return [];
    }
    return (this.breakdown().debtPayments.plannedExtras ?? []).map((extra) => ({
      id: extra.id,
      counted: extra.counted,
      uncounted: sameAmount(extra.counted, '0'),
      label:
        extra.debtId !== null
          ? this.i18n.t('bills.committed.plannedExtraFor', { name: extra.debtName ?? '' })
          : extra.target?.debtId && extra.target.name
            ? this.period() > currentPeriod()
              ? this.i18n.t('plannedExtra.letThePlanDecideIn', {
                  name: extra.target.name,
                  month: this.monthName(),
                })
              : this.i18n.t('bills.committed.plannedExtraPlanNow', { name: extra.target.name })
            : this.i18n.t('bills.committed.plannedExtraPlan'),
    }));
  }

  /** The bill a debt payment is made by, for a debt payment that has one. */
  protected billName(item: CommittedLine['items'][number]): string | null {
    return (item as Partial<DebtPaymentItem>).billName ?? null;
  }

  protected reason(item: NotCountedItem): MessageKey | null {
    return REASONS[item.reason] ?? null;
  }

  /** Where an item that counts nothing is changed. A bill is on this page. */
  protected link(
    key: PartKey,
    item: NotCountedItem,
  ): { path: string; fragment?: string; query?: Record<string, string> } {
    switch (key) {
      case 'bills':
        return { path: '/bills', fragment: 'bill-' + item.id };
      case 'envelopes':
        return { path: '/envelopes', query: { period: this.period() } };
      case 'debtPayments':
        return { path: '/debt-plan/' + item.id };
      case 'goals':
        return { path: '/goals/' + item.id };
    }
  }
}
