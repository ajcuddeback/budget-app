import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { AskChoice, BillAsk } from '../data/statement-names';

export interface BillAnswer {
  ask: BillAsk;
  /** Mark paid with this choice; null is "Not this bill". */
  choice: AskChoice | null;
}

/**
 * The bill questions in the one Needs you list (#163, ADR-0083): a row whose statement name
 * matched, but whose amount, date or bill was not certain. Each is one line of detail and at most
 * two taps. A `VIEWER` reads and answers nothing.
 */
@Component({
  selector: 'app-bill-question-list',
  imports: [TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="questions">
      @for (ask of asks(); track ask.id) {
        <li class="question" [attr.aria-labelledby]="'bill-ask-' + ask.id">
          <p class="question-title" [id]="'bill-ask-' + ask.id">{{ title(ask) }}</p>
          <p class="field-hint">{{ detail(ask) }}</p>
          @if (canAnswer()) {
            <div class="cluster">
              @for (choice of payable(ask); track choice.billId) {
                <button
                  type="button"
                  class="btn btn-primary btn-small"
                  [disabled]="busyId() !== null"
                  [attr.aria-describedby]="'bill-ask-' + ask.id"
                  (click)="answered.emit({ ask, choice })"
                >
                  {{
                    ask.reason === 'SEVERAL_BILLS'
                      ? ('billMatch.action.markBill' | t: { bill: choice.billName })
                      : ('billMatch.action.markPaid' | t)
                  }}
                </button>
              }
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busyId() !== null"
                [attr.aria-describedby]="'bill-ask-' + ask.id"
                (click)="answered.emit({ ask, choice: null })"
              >
                {{ 'billMatch.action.notThisBill' | t }}
              </button>
            </div>
          }
        </li>
      }
    </ul>
  `,
  styles: `
    .questions {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .question {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      padding-block: var(--space-4);
      border-block-end: 1px solid var(--color-divider);
    }
    .question:last-child {
      border-block-end: 0;
    }
    .question p {
      margin: 0;
    }
    .question-title {
      font-weight: 700;
      overflow-wrap: anywhere;
    }
  `,
})
export class BillQuestionListComponent {
  private readonly i18n = inject(I18nService);

  readonly asks = input.required<readonly BillAsk[]>();
  readonly currency = input.required<string>();
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly answered = output<BillAnswer>();

  /** The choices Mark paid can act on: a bill with a date to link. */
  protected payable(ask: BillAsk): AskChoice[] {
    return ask.choices.filter((choice) => choice.dueDate !== null);
  }

  protected title(ask: BillAsk): string {
    const amount = this.i18n.formatMoney(ask.amount, this.currency());
    const date = this.i18n.formatDate(ask.date);
    const bill = ask.choices[0]?.billName;
    return ask.reason === 'SEVERAL_BILLS' || !bill
      ? this.i18n.t('billMatch.ask.titlePayee', { amount, payee: ask.payeeName, date })
      : this.i18n.t('billMatch.ask.title', { bill, amount, date });
  }

  protected detail(ask: BillAsk): string {
    const first = ask.choices[0];
    switch (ask.reason) {
      case 'OUT_OF_RANGE':
        if (!first) {
          return '';
        }
        return first.low === first.high
          ? this.i18n.t('billMatch.ask.fixed', {
              amount: this.i18n.formatMoney(first.low, this.currency()),
            })
          : this.i18n.t('billMatch.ask.range', {
              low: this.i18n.formatMoney(first.low, this.currency()),
              high: this.i18n.formatMoney(first.high, this.currency()),
            });
      case 'TWO_DATES':
        return this.i18n.t('billMatch.ask.twoDates', { bill: first?.billName ?? '' });
      case 'NO_DATE':
        return this.i18n.t('billMatch.ask.noDate', { bill: first?.billName ?? '' });
      case 'SEVERAL_BILLS':
        return this.i18n.t('billMatch.ask.severalBills', {
          first: ask.choices[0]?.billName ?? '',
          second: ask.choices[1]?.billName ?? '',
        });
    }
  }
}
