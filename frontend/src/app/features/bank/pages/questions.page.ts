import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { BankMatchedListComponent } from '../components/matched-list.component';
import { BankPairInboxComponent } from '../components/pair-inbox.component';
import { BankQuestionListComponent } from '../components/question-list.component';
import { BankQuestionsStore } from '../data/bank-questions.store';
import { BillAnswerNoticeComponent } from '../../bills/components/answer-notice.component';
import { BillMarksListComponent } from '../../bills/components/bill-marks-list.component';
import {
  BillAnswer,
  BillQuestionListComponent,
} from '../../bills/components/bill-question-list.component';
import { BillMatchesStore } from '../../bills/data/bill-matches.store';

/**
 * "Needs you": every unanswered "Same one?" (rules 22 to 25), whatever its date, the matcher's
 * questions (ADR-0082), the bill questions (#163, ADR-0083), and a review of what was matched on
 * its own, transfers, card payments and bills alike, each with Undo. Home's one line links here.
 */
@Component({
  selector: 'app-bank-questions-page',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    BankMatchedListComponent,
    BankPairInboxComponent,
    BankQuestionListComponent,
    BillAnswerNoticeComponent,
    BillMarksListComponent,
    BillQuestionListComponent,
  ],
  providers: [BankQuestionsStore, BillMatchesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <a class="link" routerLink="/bank-connections">{{ 'bank.back' | t }}</a>
      <div>
        <h1 class="page-title">{{ 'bank.questions.title' | t }}</h1>
        <p class="page-lede">{{ 'bank.questions.lede' | t }}</p>
      </div>

      <!-- Each only when it has something to say: an empty one is still a gap in the stack. -->
      @if (store.answerError(); as failure) {
        <app-error-alert [error]="failure" />
      }
      @if (bills.answerError(); as failure) {
        <app-error-alert [error]="failure" />
      }
      @if (store.notice(); as said) {
        <div class="alert alert-success" role="status">
          <p>{{ said | t }}</p>
        </div>
      }
      @if (bills.notice(); as said) {
        <app-bill-answer-notice
          [notice]="said"
          [busy]="bills.busyId() !== null"
          (undone)="bills.undoAnswer()"
        />
      }

      @if (store.loadError(); as failure) {
        <app-error-alert [error]="failure" />
        <div>
          <button type="button" class="btn btn-secondary" (click)="store.load()">
            {{ 'common.retry' | t }}
          </button>
        </div>
      } @else if (!store.loaded()) {
        <p role="status">{{ 'common.loading' | t }}</p>
      } @else {
        @if (store.pairs().paired.length > 0 || bills.marked().length > 0) {
          <section class="card" aria-labelledby="bank-matched-heading">
            <h2 class="card-title" id="bank-matched-heading">
              {{ 'bank.pairs.matchedTitle' | t }}
            </h2>
            <app-bank-matched-list
              [notices]="store.pairs().paired"
              [canAnswer]="canWrite()"
              [busyId]="store.busyId()"
              (undone)="store.undoPair($event)"
            />
            <app-bill-marks-list
              [marks]="bills.marked()"
              [currency]="bills.currency()"
              [canAnswer]="canWrite()"
              [busyId]="bills.busyId()"
              (undone)="bills.undo($event)"
            />
          </section>
        }
        @if (store.needsYou() === 0 && bills.asksTotal() === 0) {
          <p class="card-note">{{ 'bank.questions.empty' | t }}</p>
        } @else {
          @if (!canWrite()) {
            <p class="card-note">{{ 'bank.questions.readOnly' | t }}</p>
          }
          <section class="card" [attr.aria-label]="'bank.questions.title' | t">
            <app-bank-pair-inbox
              [questions]="store.pairQuestions()"
              [asks]="store.asks()"
              [canAnswer]="canWrite()"
              [busyId]="store.busyId()"
              (answered)="
                store.answerPair($event.transactionId, $event.answer, $event.withTransactionId)
              "
            />
            <app-bank-question-list
              [questions]="store.questions()"
              [canAnswer]="canWrite()"
              [busyId]="store.busyId()"
              (answered)="store.answer($event.question, $event.answer)"
            />
            <app-bill-question-list
              [asks]="bills.asks()"
              [cardAsks]="bills.cardAsks()"
              [currency]="bills.currency()"
              [canAnswer]="canWrite()"
              [busyId]="bills.busyId()"
              (answered)="answerBill($event)"
              [cardPaymentAsks]="bills.cardPaymentAsks()"
              [claimAsks]="bills.claimAsks()"
              (claimAnswered)="bills.answerClaim($event.ask, $event.same)"
              [heldAsks]="bills.heldAsks()"
              (heldAnswered)="bills.answerHeld($event.ask, $event.record)"
              (cardAnswered)="bills.countCardExtra($event.ask, $event.count)"
              (cardPaymentAnswered)="bills.answerCardPayment($event.ask, $event.cardId)"
            />
          </section>
          @if (store.hidden() > 0) {
            <p class="field-hint">{{ 'bank.questions.more' | t: { count: store.hidden() } }}</p>
          }
        }
      }
    </div>
  `,
})
export class BankQuestionsPage {
  private readonly auth = inject(AuthService);
  protected readonly store = inject(BankQuestionsStore);
  protected readonly bills = inject(BillMatchesStore);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  constructor() {
    void this.auth.ensureLoaded().then(() => Promise.all([this.store.load(), this.bills.load()]));
  }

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
}
