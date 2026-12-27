import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { InboxAction, InboxItemComponent } from '../../../shared/components/inbox-item.component';
import {
  AskChoice,
  BillAsk,
  CardExtraAsk,
  CardPaymentAsk,
  ClaimAsk,
  HeldAsk,
} from '../data/statement-names';

export interface BillAnswer {
  ask: BillAsk;
  /** Mark paid with this choice; null is "Not this bill". */
  choice: AskChoice | null;
  /**
   * The answer to "Count the extra?" (#170), set only on that question: both mark the bill paid
   * and record the debt payment, and `true` also counts the extra toward the planned extra.
   */
  countExtra?: boolean;
}

/** The answer to a card payment's "Count the extra?" (#172). */
export interface CardExtraAnswer {
  ask: CardExtraAsk;
  count: boolean;
}

/** The answer to "Was your payment on the 3rd the 19th's?" (#176). */
export interface ClaimAnswer {
  ask: ClaimAsk;
  same: boolean;
}

/** The answer to "Your bank paid … Record it on {debt}?" (#176): Yes records it, No leaves it. */
export interface HeldAnswer {
  ask: HeldAsk;
  record: boolean;
}

/** The answer to "Was this a payment to {card}?" (#176): the card it paid, or null for No. */
export interface CardPaymentAnswer {
  ask: CardPaymentAsk;
  cardId: string | null;
}

/**
 * The bill questions in the one Needs you list (#163, ADR-0083): a row whose statement name
 * matched, but whose amount, date or bill was not certain. Each is one shared inbox item
 * ({@link InboxItemComponent}, as the bank matcher's are) with two answers: Mark paid and Not this
 * bill. When the name fits several bills, Mark paid opens the short list of them in place. A
 * `VIEWER` reads and answers nothing.
 *
 * A debt's bill paid above its range, in a month with a planned extra left, asks instead "Count the
 * extra $X toward December's planned extra?" (#170): Yes and No, with Not this bill one tap further
 * in, so the item still has two answers.
 *
 * A card payment that landed any other way than Pay a card, on a card whose debt has a planned extra
 * open that month, asks the same question in the same list (#172): *Yes, count it* and *No*. A
 * planning figure; nothing moves either way.
 *
 * A bank row that reads as a card payment for a card kept by hand asks "Was this a payment to
 * {card}?" (#176, G11): Yes records it as Pay a card would, with the bank's row as the money that
 * left; with several such cards, Yes shows them to choose from. No stops asking.
 */
@Component({
  selector: 'app-bill-question-list',
  imports: [InboxItemComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="inbox">
      @for (ask of asks(); track ask.id) {
        <li
          app-inbox-item
          [title]="title(ask)"
          [detail]="detail(ask)"
          [note]="note(ask)"
          [actions]="actionsFor(ask)"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="onAction(ask, $event)"
        >
          @if (countsExtra(ask) && canAnswer()) {
            <details class="more">
              <summary>{{ 'billMatch.ask.otherAnswers' | t }}</summary>
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busyId() !== null"
                (click)="answered.emit({ ask, choice: null })"
              >
                {{ 'billMatch.action.notThisBill' | t }}
              </button>
            </details>
          }
          @if (open() === ask.id && canAnswer()) {
            <div class="cluster" role="group" [attr.aria-label]="'billMatch.action.markPaid' | t">
              @for (choice of payable(ask); track choice.billId) {
                <button
                  type="button"
                  class="btn btn-secondary btn-small"
                  [disabled]="busyId() !== null"
                  (click)="answered.emit({ ask, choice })"
                >
                  {{ 'billMatch.action.markBill' | t: { bill: choice.billName } }}
                </button>
              }
            </div>
          }
        </li>
      }
      @for (ask of cardAsks(); track ask.transferGroupId) {
        <li
          app-inbox-item
          [title]="cardTitle(ask)"
          [detail]="cardDetail(ask)"
          [note]="'needsYou.note.cardExtra' | t"
          [actions]="cardActions()"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="cardAnswered.emit({ ask, count: $event === 'count' })"
        ></li>
      }
      @for (ask of claimAsks(); track ask.occurrenceId) {
        <li
          app-inbox-item
          [title]="claimTitle(ask)"
          [detail]="claimDetail(ask)"
          [note]="'needsYou.note.claim' | t: { debt: ask.debtName }"
          [actions]="claimActions()"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="claimAnswered.emit({ ask, same: $event === 'same' })"
        ></li>
      }
      @for (ask of heldAsks(); track ask.occurrenceId) {
        <li
          app-inbox-item
          [title]="heldTitle(ask)"
          [detail]="heldDetail(ask)"
          [note]="'needsYou.note.held' | t: { debt: ask.debtName }"
          [actions]="heldActions()"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="heldAnswered.emit({ ask, record: $event === 'record' })"
        ></li>
      }
      @for (ask of cardPaymentAsks(); track ask.transactionId) {
        <li
          app-inbox-item
          [title]="cardPaymentTitle(ask)"
          [detail]="cardPaymentDetail(ask)"
          [note]="cardPaymentNote(ask)"
          [actions]="cardPaymentActions(ask)"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="onCardPayment(ask, $event)"
        >
          @if (open() === ask.transactionId && canAnswer()) {
            <div class="cluster" role="group" [attr.aria-label]="'billMatch.cardPayment.which' | t">
              @for (card of ask.cards; track card.cardId) {
                <button
                  type="button"
                  class="btn btn-secondary btn-small"
                  [disabled]="busyId() !== null"
                  (click)="cardPaymentAnswered.emit({ ask, cardId: card.cardId })"
                >
                  {{ card.cardName }}
                </button>
              }
            </div>
          }
        </li>
      }
    </ul>
  `,
  styles: `
    .inbox {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .more summary {
      cursor: pointer;
      color: var(--color-accent-text);
      padding-block: var(--space-2);
    }
  `,
})
export class BillQuestionListComponent {
  private readonly i18n = inject(I18nService);

  readonly asks = input.required<readonly BillAsk[]>();
  /** Card payments asked about (#172); none from a server a release behind. */
  readonly cardAsks = input<readonly CardExtraAsk[]>([]);
  /** "Was this a payment to {card}?" (#176); none from a server a release behind. */
  readonly cardPaymentAsks = input<readonly CardPaymentAsk[]>([]);
  /** "Was your payment on the 3rd the 19th's?" (#176); none from a server a release behind. */
  readonly claimAsks = input<readonly ClaimAsk[]>([]);
  /** "Your bank paid … Record it on {debt}?" (#176); none from a server a release behind. */
  readonly heldAsks = input<readonly HeldAsk[]>([]);
  readonly currency = input.required<string>();
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly answered = output<BillAnswer>();
  readonly cardAnswered = output<CardExtraAnswer>();
  readonly cardPaymentAnswered = output<CardPaymentAnswer>();
  readonly claimAnswered = output<ClaimAnswer>();
  readonly heldAnswered = output<HeldAnswer>();

  /** The question whose bills are showing (several bills share the name). */
  protected readonly open = signal<string | null>(null);

  /** Yes counts the extra toward the planned extra; No stops asking. */
  protected cardActions(): readonly InboxAction[] {
    return [
      { id: 'count', label: this.i18n.t('billMatch.action.countExtra'), primary: true },
      { id: 'no', label: this.i18n.t('billMatch.action.dontCountCard') },
    ];
  }

  protected cardTitle(ask: CardExtraAsk): string {
    return this.i18n.t('billMatch.ask.countExtra', {
      amount: this.i18n.formatMoney(ask.countExtra.amount, ask.currency),
      month: this.i18n.formatMonth(ask.countExtra.month),
    });
  }

  protected cardDetail(ask: CardExtraAsk): string {
    return this.i18n.t('billMatch.ask.cardExtra', {
      card: ask.cardName,
      amount: this.i18n.formatMoney(ask.amount, ask.currency),
      account: ask.fromAccountName,
      date: this.i18n.formatDate(ask.date),
    });
  }

  protected claimTitle(ask: ClaimAsk): string {
    return this.i18n.t('billMatch.claim.title', {
      amount: this.i18n.formatMoney(ask.paymentAmount, ask.currency),
      date: this.i18n.formatDate(ask.paymentDate),
      due: this.i18n.formatDate(ask.dueDate),
      debt: ask.debtName,
    });
  }

  protected claimDetail(ask: ClaimAsk): string {
    return this.i18n.t('billMatch.claim.detail', {
      bill: ask.billName,
      amount: this.i18n.formatMoney(ask.rowAmount, ask.currency),
      date: this.i18n.formatDate(ask.rowDate),
    });
  }

  /** Yes: it was this date's, nothing new is logged. No: the bank's payment is logged too. */
  protected claimActions(): readonly InboxAction[] {
    return [
      { id: 'same', label: this.i18n.t('billMatch.claim.same'), primary: true },
      { id: 'another', label: this.i18n.t('billMatch.claim.another') },
    ];
  }

  protected heldTitle(ask: HeldAsk): string {
    return this.i18n.t('billMatch.held.title', {
      bill: ask.billName,
      amount: this.i18n.formatMoney(ask.rowAmount, ask.currency),
      date: this.i18n.formatDate(ask.rowDate),
      debt: ask.debtName,
    });
  }

  protected heldDetail(ask: HeldAsk): string {
    return this.i18n.t('billMatch.held.detail', { debt: ask.debtName });
  }

  /** Yes: the bank's payment is recorded on the debt. No: nothing is, and it is not asked again. */
  protected heldActions(): readonly InboxAction[] {
    return [
      { id: 'record', label: this.i18n.t('billMatch.held.record'), primary: true },
      { id: 'leave', label: this.i18n.t('billMatch.held.leave') },
    ];
  }

  /** One card: "Was this a payment to Amex?". Several: "Was this a card payment?". */
  protected cardPaymentTitle(ask: CardPaymentAsk): string {
    return ask.cards.length === 1
      ? this.i18n.t('billMatch.cardPayment.titleOne', { card: ask.cards[0].cardName })
      : this.i18n.t('billMatch.cardPayment.titleMany');
  }

  protected cardPaymentDetail(ask: CardPaymentAsk): string {
    return this.i18n.t('billMatch.cardPayment.detail', {
      payee: ask.payeeName,
      amount: this.i18n.formatMoney(ask.amount, ask.currency),
      account: ask.accountName,
      date: this.i18n.formatDate(ask.date),
    });
  }

  /** Yes (it paid the card; which one, when there are several) and No. */
  protected cardPaymentActions(ask: CardPaymentAsk): readonly InboxAction[] {
    return [
      {
        id: 'yes',
        label:
          ask.cards.length === 1
            ? this.i18n.t('billMatch.cardPayment.yesOne', { card: ask.cards[0].cardName })
            : this.i18n.t('billMatch.cardPayment.yesMany'),
        primary: true,
      },
      { id: 'no', label: this.i18n.t('billMatch.cardPayment.no') },
    ];
  }

  protected onCardPayment(ask: CardPaymentAsk, action: string): void {
    if (action === 'no') {
      this.cardPaymentAnswered.emit({ ask, cardId: null });
      return;
    }
    if (ask.cards.length === 1) {
      this.cardPaymentAnswered.emit({ ask, cardId: ask.cards[0].cardId });
      return;
    }
    this.open.set(this.open() === ask.transactionId ? null : ask.transactionId);
  }

  /** Mark paid (when there is a bill with a date to link) and Not this bill: two at most. */
  protected actionsFor(ask: BillAsk): readonly InboxAction[] {
    if (this.countsExtra(ask)) {
      return [
        { id: 'count', label: this.i18n.t('billMatch.action.countExtra'), primary: true },
        { id: 'plain', label: this.i18n.t('billMatch.action.dontCount') },
      ];
    }
    const actions: InboxAction[] = [];
    if (this.payable(ask).length > 0) {
      actions.push({ id: 'mark', label: this.i18n.t('billMatch.action.markPaid'), primary: true });
    }
    actions.push({ id: 'not', label: this.i18n.t('billMatch.action.notThisBill') });
    return actions;
  }

  protected onAction(ask: BillAsk, action: string): void {
    if (action === 'count' || action === 'plain') {
      this.answered.emit({ ask, choice: this.payable(ask)[0], countExtra: action === 'count' });
      return;
    }
    if (action === 'not') {
      this.answered.emit({ ask, choice: null });
      return;
    }
    const payable = this.payable(ask);
    if (payable.length === 1) {
      this.answered.emit({ ask, choice: payable[0] });
      return;
    }
    this.open.set(this.open() === ask.id ? null : ask.id);
  }

  /** The choices Mark paid can act on: a bill with a date to link. */
  protected payable(ask: BillAsk): AskChoice[] {
    return ask.choices.filter((choice) => choice.dueDate !== null);
  }

  /** "Count the extra?" is asked only with one bill and a date to mark it paid on. */
  protected countsExtra(ask: BillAsk): boolean {
    return !!ask.countExtra && ask.reason === 'OUT_OF_RANGE' && this.payable(ask).length === 1;
  }

  /** What the primary answer moves: the bill is marked paid by this charge, nothing new. */
  protected note(ask: BillAsk): string {
    const payable = this.payable(ask);
    if (payable.length === 0) {
      return this.i18n.t('needsYou.note.notThisBill');
    }
    return payable.length === 1
      ? this.i18n.t('needsYou.note.billMark', { bill: payable[0].billName })
      : this.i18n.t('needsYou.note.billChoose');
  }

  protected cardPaymentNote(ask: CardPaymentAsk): string {
    return ask.cards.length === 1
      ? this.i18n.t('needsYou.note.cardPaymentOne', { card: ask.cards[0].cardName })
      : this.i18n.t('needsYou.note.cardPaymentMany');
  }

  protected title(ask: BillAsk): string {
    if (ask.countExtra && this.countsExtra(ask)) {
      return this.i18n.t('billMatch.ask.countExtra', {
        amount: this.i18n.formatMoney(ask.countExtra.amount, this.currency()),
        month: this.i18n.formatMonth(ask.countExtra.month),
      });
    }
    const amount = this.i18n.formatMoney(ask.amount, this.currency());
    const date = this.i18n.formatDate(ask.date);
    const bill = ask.choices[0]?.billName;
    return ask.reason === 'SEVERAL_BILLS' || !bill
      ? this.i18n.t('billMatch.ask.titlePayee', { amount, payee: ask.payeeName, date })
      : this.i18n.t('billMatch.ask.title', { bill, amount, date });
  }

  protected detail(ask: BillAsk): string {
    const first = ask.choices[0];
    if (first && this.countsExtra(ask)) {
      const paid = {
        bill: first.billName,
        amount: this.i18n.formatMoney(ask.amount, this.currency()),
        date: this.i18n.formatDate(ask.date),
      };
      return first.low === first.high
        ? this.i18n.t('billMatch.ask.countExtraFixed', {
            ...paid,
            usual: this.i18n.formatMoney(first.low, this.currency()),
          })
        : this.i18n.t('billMatch.ask.countExtraRange', {
            ...paid,
            low: this.i18n.formatMoney(first.low, this.currency()),
            high: this.i18n.formatMoney(first.high, this.currency()),
          });
    }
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
