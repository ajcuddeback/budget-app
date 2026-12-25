import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { BankMatchedListComponent } from '../components/matched-list.component';
import { BankPairInboxComponent } from '../components/pair-inbox.component';
import { BankQuestionListComponent } from '../components/question-list.component';
import { BankQuestionsStore } from '../data/bank-questions.store';

/**
 * "Needs you": every unanswered "Same one?" (rules 22 to 25), whatever its date, the matcher's
 * questions (ADR-0082), and a review of what it matched on its own, with Undo.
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
  ],
  providers: [BankQuestionsStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="stack">
      <a class="link" routerLink="/bank-connections">{{ 'bank.back' | t }}</a>
      <div>
        <h1 class="page-title">{{ 'bank.questions.title' | t }}</h1>
        <p class="page-lede">{{ 'bank.questions.lede' | t }}</p>
      </div>

      <app-error-alert [error]="store.answerError()" />
      @if (store.notice(); as said) {
        <div class="alert alert-success" role="status">
          <p>{{ said | t }}</p>
        </div>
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
        @if (store.pairs().paired.length > 0) {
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
          </section>
        }
        @if (store.needsYou() === 0) {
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

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });

  constructor() {
    void this.auth.ensureLoaded().then(() => this.store.load());
  }
}
