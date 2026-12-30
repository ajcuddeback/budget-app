import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { InboxAction, InboxItemComponent } from '../../../shared/components/inbox-item.component';
import {
  BankPairAnswer,
  BankPairQuestion,
  BankPairRow,
  BankPairWaiting,
  isTransferQuestion,
} from '../data/bank-pairs.models';

export interface PairAnswered {
  transactionId: string;
  answer: BankPairAnswer;
  withTransactionId: string | null;
}

/**
 * The matcher's part of "Needs you" (ADR-0082): "Which account paid this?" and "Paid from an
 * account Nightjar Budget doesn't track?", each one inbox item with two answers. Choosing an
 * account opens the short list of candidates in place.
 */
@Component({
  selector: 'app-bank-pair-inbox',
  imports: [InboxItemComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="inbox">
      @for (question of questions(); track question.row.transactionId) {
        @if (isTransfer(question)) {
          <li
            app-inbox-item
            data-testid="transfer-question"
            [title]="
              'bank.pairs.question.transfer' | t: { account: question.candidates[0].accountName }
            "
            [detail]="rowLine(question.row)"
            [note]="'needsYou.note.pair' | t"
            [actions]="transferActions"
            [canAnswer]="canAnswer()"
            [busy]="busyId() !== null"
            (acted)="onTransfer(question, $event)"
          ></li>
        } @else {
          <li
            app-inbox-item
            [title]="
              (question.row.amount.startsWith('-')
                ? 'bank.pairs.question.out'
                : 'bank.pairs.question.in'
              ) | t
            "
            [detail]="rowLine(question.row)"
            [note]="'needsYou.note.pair' | t"
            [actions]="chooseActions"
            [canAnswer]="canAnswer()"
            [busy]="busyId() !== null"
            (acted)="onQuestion(question, $event)"
          >
            @if (open() === question.row.transactionId && canAnswer()) {
              <div class="cluster" role="group" [attr.aria-label]="'bank.pairs.choose' | t">
                @for (candidate of question.candidates; track candidate.transactionId) {
                  <button
                    type="button"
                    class="btn btn-secondary btn-small"
                    [disabled]="busyId() !== null"
                    (click)="
                      answered.emit({
                        transactionId: question.row.transactionId,
                        answer: 'PAIR',
                        withTransactionId: candidate.transactionId,
                      })
                    "
                  >
                    {{ candidateLine(candidate) }}
                  </button>
                }
              </div>
            }
          </li>
        }
      }
      @for (ask of asks(); track ask.row.transactionId) {
        <li
          app-inbox-item
          [title]="'bank.pairs.ask.title' | t"
          [detail]="rowLine(ask.row)"
          [note]="'needsYou.note.outside' | t"
          [actions]="askActions"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="
            answered.emit({
              transactionId: ask.row.transactionId,
              answer: $event === 'yes' ? 'OUTSIDE' : 'NONE',
              withTransactionId: null,
            })
          "
        ></li>
      }
    </ul>
  `,
  styles: `
    .inbox {
      margin: 0;
      padding: 0;
      list-style: none;
    }
  `,
})
export class BankPairInboxComponent {
  private readonly i18n = inject(I18nService);

  readonly questions = input<readonly BankPairQuestion[]>([]);
  readonly asks = input<readonly BankPairWaiting[]>([]);
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly answered = output<PairAnswered>();

  /** The question whose candidates are showing. */
  protected readonly open = signal<string | null>(null);

  protected readonly chooseActions: readonly InboxAction[] = [
    { id: 'choose', label: this.i18n.t('bank.pairs.choose'), primary: true },
    { id: 'none', label: this.i18n.t('bank.pairs.none') },
  ];
  /** "Is this a transfer to {account}?": one candidate, so one tap pairs it. */
  protected readonly transferActions: readonly InboxAction[] = [
    { id: 'yes', label: this.i18n.t('bank.pairs.transferYes'), primary: true },
    { id: 'no', label: this.i18n.t('bank.pairs.transferNo') },
  ];
  protected readonly askActions: readonly InboxAction[] = [
    { id: 'yes', label: this.i18n.t('bank.pairs.ask.yes'), primary: true },
    { id: 'no', label: this.i18n.t('bank.pairs.ask.no') },
  ];

  protected isTransfer(question: BankPairQuestion): boolean {
    return isTransferQuestion(question);
  }

  /** Yes pairs it with its one candidate; No is None of these, remembered. */
  protected onTransfer(question: BankPairQuestion, action: string): void {
    const id = question.row.transactionId;
    this.answered.emit(
      action === 'yes'
        ? {
            transactionId: id,
            answer: 'PAIR',
            withTransactionId: question.candidates[0].transactionId,
          }
        : { transactionId: id, answer: 'NONE', withTransactionId: null },
    );
  }

  protected onQuestion(question: BankPairQuestion, action: string): void {
    const id = question.row.transactionId;
    if (action === 'choose') {
      this.open.set(this.open() === id ? null : id);
      return;
    }
    this.answered.emit({ transactionId: id, answer: 'NONE', withTransactionId: null });
  }

  /** "$500.00 into Citi · Nov 5" or "$500.00 from Checking · Nov 5". */
  protected rowLine(row: BankPairRow): string {
    return this.i18n.t(row.amount.startsWith('-') ? 'bank.pairs.rowOut' : 'bank.pairs.rowIn', {
      amount: this.i18n.formatMoney(unsigned(row.amount), row.currency),
      account: row.accountName,
      date: this.i18n.formatDate(row.date),
    });
  }

  /** "Checking · Nov 3". */
  protected candidateLine(row: BankPairRow): string {
    return this.i18n.t('bank.pairs.candidate', {
      account: row.accountName,
      date: this.i18n.formatDate(row.date),
    });
  }
}

export function unsigned(amount: string): string {
  return amount.startsWith('-') ? amount.slice(1) : amount;
}
