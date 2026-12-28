import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate } from '../../../core/period';
import { debtBoxDebt } from '../../../core/debt-box';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { InboxItemComponent } from '../../../shared/components/inbox-item.component';
import { BankPairInboxComponent } from '../../bank/components/pair-inbox.component';
import { BankQuestionListComponent } from '../../bank/components/question-list.component';
import { BillAnswerNoticeComponent } from '../../bills/components/answer-notice.component';
import {
  BillAnswer,
  BillQuestionListComponent,
} from '../../bills/components/bill-question-list.component';
import { MarkPaidDialogComponent } from '../../bills/components/mark-paid-dialog.component';
import { KINDS, Kind, NeedsYouStore } from '../data/needs-you.store';
import { KeptAnswer, KeptByHandListComponent } from './kept-by-hand-list.component';
import { SuggestionAnswer, SuggestionListComponent } from './suggestion-list.component';

/**
 * The questions of *Needs you*, in one order: all of them on the page, the first `limit` on Home.
 * Each answer calls the same endpoint wherever it is tapped (ADR-0085), through the stores the
 * page provides. A reader who may not answer sees the questions and no buttons.
 */
@Component({
  selector: 'app-needs-you-list',
  imports: [
    BankPairInboxComponent,
    BankQuestionListComponent,
    BillAnswerNoticeComponent,
    BillQuestionListComponent,
    ErrorAlertComponent,
    InboxItemComponent,
    KeptByHandListComponent,
    MarkPaidDialogComponent,
    RouterLink,
    SuggestionListComponent,
    TranslatePipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="answers" aria-live="polite">
      @for (failure of errors(); track $index) {
        <app-error-alert [error]="failure" />
      }
      @if (bank.notice(); as said) {
        <p class="alert alert-success" role="status">{{ said | t }}</p>
      }
      @if (bills.notice(); as said) {
        <app-bill-answer-notice
          [notice]="said"
          [busy]="bills.busyId() !== null"
          (undone)="bills.undoAnswer()"
        />
      }
      @if (store.notice(); as said) {
        <div class="alert alert-success cluster" role="status">
          <p>{{ said.text }}</p>
          @if (said.undo && canWrite()) {
            <button
              type="button"
              class="btn btn-ghost btn-small"
              [disabled]="store.anyBusy()"
              (click)="store.undo()"
            >
              {{ 'needsYou.undo' | t }}
            </button>
          }
        </div>
      }
    </div>

    <app-bill-question-list
      [asks]="bills.asks().slice(0, shown().billAsk)"
      [cardAsks]="bills.cardAsks().slice(0, shown().cardExtra)"
      [claimAsks]="bills.claimAsks().slice(0, shown().claim)"
      [heldAsks]="bills.heldAsks().slice(0, shown().held)"
      [cardPaymentAsks]="bills.cardPaymentAsks().slice(0, shown().cardPayment)"
      [currency]="bills.currency()"
      [canAnswer]="canWrite()"
      [busyId]="bills.busyId()"
      (answered)="answerBill($event)"
      (cardAnswered)="bills.countCardExtra($event.ask, $event.count)"
      (claimAnswered)="bills.answerClaim($event.ask, $event.same)"
      (heldAnswered)="bills.answerHeld($event.ask, $event.record)"
      (cardPaymentAnswered)="bills.answerCardPayment($event.ask, $event.cardId)"
    />
    <app-bank-question-list
      [questions]="bank.questions().slice(0, shown().sameOne)"
      [canAnswer]="canWrite()"
      [busyId]="bank.busyId()"
      (answered)="bank.answer($event.question, $event.answer)"
    />
    <app-bank-pair-inbox
      [questions]="bank.pairQuestions().slice(0, shown().pairQuestion)"
      [asks]="bank.asks().slice(0, shown().pairAsk)"
      [canAnswer]="canWrite()"
      [busyId]="bank.busyId()"
      (answered)="bank.answerPair($event.transactionId, $event.answer, $event.withTransactionId)"
    />
    <app-kept-by-hand-list
      [class.follows]="follows('kept')"
      [items]="store.kept().slice(0, shown().kept)"
      [canAnswer]="canWrite()"
      [busy]="store.anyBusy()"
      (answered)="answerKept($event)"
    />
    <app-suggestion-list
      [class.follows]="follows('suggestion')"
      [suggestions]="store.suggestions().slice(0, shown().suggestion)"
      [bills]="store.activeBills()"
      [currency]="store.currency()"
      [canAnswer]="canWrite()"
      [busy]="store.anyBusy()"
      (answered)="answerSuggestion($event)"
    />
    @if (shown().uncategorised > 0) {
      <ul class="inbox" [class.follows]="follows('uncategorised')">
        <li app-inbox-item [title]="uncategorisedTitle()" [detail]="uncategorisedPayees()">
          <div>
            <a
              class="btn btn-secondary btn-small"
              routerLink="/transactions"
              [queryParams]="sortQuery"
            >
              {{ 'needsYou.uncategorised.sort' | t }}
            </a>
          </div>
        </li>
      </ul>
    }

    @if (store.markPaid(); as target) {
      <app-mark-paid-dialog
        [name]="target.item.bill.name"
        [dueDate]="target.item.occurrence.dueDate"
        [amount]="target.item.occurrence.expectedAmount"
        [currency]="target.item.bill.currency"
        [accounts]="store.payableAccounts()"
        [defaultAccountId]="store.defaultAccount(target.item)"
        [today]="today"
        [debtName]="debtBoxDebt(target.item.bill)"
        [existingPayment]="target.item.bill.existingPayment ?? null"
        [recorded]="target.recorded"
        [paysCard]="target.item.paysCard"
        [busy]="store.anyBusy()"
        [error]="store.error()"
        (paidFrom)="store.keptPaidFrom($event)"
        (recordedChosen)="store.keptRecordedChosen($event)"
        (useTransactionRequested)="openBills()"
        (payCardRequested)="openBills()"
        (closed)="store.markPaid.set(null)"
      />
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
    }
    .answers:empty {
      display: none;
    }
    .answers {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      margin-block-end: var(--space-3);
    }
    .inbox {
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .follows {
      margin-block-start: var(--space-3);
    }
  `,
})
export class NeedsYouListComponent {
  private readonly i18n = inject(I18nService);
  private readonly router = inject(Router);
  protected readonly store = inject(NeedsYouStore);
  protected readonly bank = this.store.bank;
  protected readonly bills = this.store.bills;

  /** How many questions to draw; every one when not set. */
  readonly limit = input<number | null>(null);
  readonly canWrite = input(false);

  protected readonly today = currentDate();
  protected readonly debtBoxDebt = debtBoxDebt;
  protected readonly sortQuery = { filter: 'uncategorised' };

  protected readonly shown = computed(() => {
    const limit = this.limit();
    return limit === null ? this.store.shownAll() : this.store.shown(limit);
  });

  /** Whether a kind drawn earlier sits above this one, so the two lists keep the items' gap. */
  protected follows(kind: Kind): boolean {
    const shown = this.shown();
    return KINDS.slice(0, KINDS.indexOf(kind)).some((earlier) => shown[earlier] > 0);
  }

  /** Each store's last refusal; the Mark paid dialog shows its own. */
  protected readonly errors = computed(() =>
    [
      this.bank.answerError(),
      this.bills.answerError(),
      this.store.markPaid() ? null : this.store.error(),
    ].filter((one) => one !== null),
  );

  protected readonly uncategorisedTitle = computed(() => {
    const count = this.store.uncategorised().count;
    return count === 1
      ? this.i18n.t('needsYou.uncategorised.titleOne')
      : this.i18n.t('needsYou.uncategorised.title', { count });
  });

  protected readonly uncategorisedPayees = computed(() =>
    this.store
      .uncategorised()
      .payees.map((payee) => payee || this.i18n.t('transactions.noPayee'))
      .join(', '),
  );

  protected async answerBill(answered: BillAnswer): Promise<void> {
    if (answered.choice?.dueDate) {
      await this.bills.markPaid(
        answered.ask,
        answered.choice.billId,
        answered.choice.dueDate,
        answered.countExtra,
      );
    } else {
      await this.bills.notThisBill(answered.ask);
    }
  }

  protected async answerKept(answered: KeptAnswer): Promise<void> {
    if (answered.paid) {
      await this.store.keptPaid(answered.item);
    } else {
      this.store.keptNotYet(answered.item);
    }
  }

  protected async answerSuggestion(answered: SuggestionAnswer): Promise<void> {
    switch (answered.kind) {
      case 'add':
        await this.router.navigate(['/bills'], {
          queryParams: {
            suggest: `${answered.suggestion.payeeId}:${answered.suggestion.accountId}`,
          },
        });
        return;
      case 'link':
        await this.store.linkSuggestion(answered.suggestion, answered.bill);
        return;
      case 'dismiss':
        await this.store.dismissSuggestion(answered.suggestion);
        return;
    }
  }

  /** Paying a card, or picking a transaction, is done on Bills & income. */
  protected async openBills(): Promise<void> {
    this.store.markPaid.set(null);
    await this.router.navigate(['/bills']);
  }
}
