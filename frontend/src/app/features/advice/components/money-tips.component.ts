import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DateOnlyPipe, MoneyPipe, RatePipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { HelpToggleComponent } from '../../../shared/components/help-toggle.component';
import { Tip, knownTips } from '../data/advice.models';

/**
 * The rule-based **tips** (docs/features/money-flow.md, "Tips"; #31): each one with the arithmetic
 * that made it, a way to act and a way to dismiss it. A tip never moves money; **Pay** opens the
 * existing Pay a card flow, which records the payment (CLAUDE.md #13).
 *
 * Presentational: the tips in, the person's choices out. With `payHere` the Pay button asks the
 * page to open its own Pay from dialog (the card's page); without it, it links to the card's page,
 * which opens the dialog itself.
 */
@Component({
  selector: 'app-money-tips',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe, RatePipe, RouterLink, HelpToggleComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="tips">
      @for (tip of shown(); track tip.key) {
        <li class="tip">
          @switch (tip.kind) {
            @case ('PAY_CARD_TO_AVOID_INTEREST') {
              <p class="tip-lead">
                {{
                  'advice.tips.payCard'
                    | t
                      : {
                          card: tip.accountName ?? '',
                          amount: tip.amount | money: currency(),
                          account: tip.fromAccountName ?? '',
                          date: tip.dueDate | dateOnly,
                          interest: tip.interest | money: currency(),
                        }
                }}
              </p>
              <ul class="tip-math">
                <li>
                  {{
                    'advice.tips.payCardMath'
                      | t
                        : {
                            amount: tip.amount | money: currency(),
                            apr: tip.apr | rate,
                            days: tip.days ?? 0,
                            interest: tip.interest | money: currency(),
                          }
                  }}
                </li>
                <li>
                  {{
                    'advice.tips.runwayHas'
                      | t
                        : {
                            account: tip.fromAccountName ?? '',
                            balance: tip.fromBalance | money: currency(),
                          }
                  }}
                  {{
                    'advice.tips.runwayBefore'
                      | t
                        : {
                            date: tip.dueDate | dateOnly,
                            bills: tip.billsBefore | money: currency(),
                            income: tip.incomeBefore | money: currency(),
                          }
                  }}
                </li>
                <li>
                  {{
                    'advice.tips.runwayLowest'
                      | t: { lowest: tip.lowestBalance | money: currency() }
                  }}
                </li>
              </ul>
              <div class="cluster tip-actions">
                @if (canWrite() && tip.accountId) {
                  @if (payHere()) {
                    <button type="button" class="btn btn-primary btn-small" (click)="pay.emit(tip)">
                      {{ 'advice.tips.payButton' | t: { card: tip.accountName ?? '' } }}
                    </button>
                  } @else {
                    <a
                      class="btn btn-primary btn-small"
                      [routerLink]="['/accounts', tip.accountId, 'card']"
                      [queryParams]="{ pay: tip.fromAccountId }"
                    >
                      {{ 'advice.tips.payButton' | t: { card: tip.accountName ?? '' } }}
                    </a>
                  }
                }
                @if (canDismiss()) {
                  <button
                    type="button"
                    class="btn btn-ghost btn-small"
                    [disabled]="busyKey() !== null"
                    [attr.aria-label]="'advice.tips.dismissLabel' | t"
                    (click)="dismissed.emit(tip.key)"
                  >
                    {{ 'advice.tips.dismiss' | t }}
                  </button>
                }
              </div>
            }
            @case ('CARD_SPENDING_PAST_LEFT') {
              <p class="tip-lead">
                {{
                  'advice.tips.cardSpending'
                    | t
                      : {
                          amount: tip.amount | money: currency(),
                          left: tip.left | money: currency(),
                        }
                }}
              </p>
              <ul class="tip-math">
                @for (share of tip.cards; track share.accountId) {
                  <li>
                    {{
                      'advice.tips.cardSpendingShare'
                        | t: { card: share.accountName, amount: share.amount | money: currency() }
                    }}
                  </li>
                }
              </ul>
              <div class="cluster tip-actions">
                <a class="btn btn-secondary btn-small" routerLink="/bills" fragment="left-heading">
                  {{ 'advice.tips.cardSpendingSee' | t }}
                </a>
                @if (canDismiss()) {
                  <button
                    type="button"
                    class="btn btn-ghost btn-small"
                    [disabled]="busyKey() !== null"
                    [attr.aria-label]="'advice.tips.dismissLabel' | t"
                    (click)="dismissed.emit(tip.key)"
                  >
                    {{ 'advice.tips.dismiss' | t }}
                  </button>
                }
              </div>
            }
          }
        </li>
      }
    </ul>
    <p class="card-note">
      {{ 'advice.tips.note' | t }}
      <app-help-toggle key="advice.tips.help" />
    </p>
  `,
  styles: `
    .tips {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--space-4);
    }

    .tip + .tip {
      padding-block-start: var(--space-4);
      border-block-start: 1px solid var(--color-divider);
    }

    .tip-lead {
      margin: 0 0 var(--space-2);
      font-weight: 600;
    }

    .tip-math {
      margin: 0 0 var(--space-3);
      padding-inline-start: var(--space-5);
      color: var(--color-muted);
      font-size: 0.875rem;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class MoneyTipsComponent {
  readonly tips = input.required<readonly Tip[]>();
  readonly currency = input.required<string>();
  /** May this person pay a card? A `VIEWER` may not, so the button is not offered. */
  readonly canWrite = input(false);
  /** Dismiss is offered where the page can say it worked; Home writes nothing. */
  readonly canDismiss = input(false);
  /** The key being dismissed, while the request is in flight. */
  readonly busyKey = input<string | null>(null);
  /** On the card's own page: Pay opens its dialog rather than linking to it. */
  readonly payHere = input(false);

  readonly dismissed = output<string>();
  readonly pay = output<Tip>();

  protected readonly shown = computed(() => knownTips(this.tips()));
}
