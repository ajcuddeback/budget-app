import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { BankAnswer, BankQuestion } from '../data/bank.models';

export interface Answered {
  question: BankQuestion;
  answer: BankAnswer;
}

let nextId = 0;

/**
 * "Same one?": each held bank row beside the entry it resembles. Same one is offered only when the
 * server says so (rule 23). A `VIEWER` reads and answers nothing.
 */
@Component({
  selector: 'app-bank-question-list',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (canAnswer() && questions().length > 0) {
      <p class="field-hint" [id]="hintId">{{ 'bank.question.skipHint' | t }}</p>
    }
    <ul class="questions">
      @for (question of questions(); track question.id) {
        <li class="question" [attr.aria-labelledby]="'bank-question-' + question.id">
          <p class="question-title" [id]="'bank-question-' + question.id">
            <bdi>{{ question.payeeName || ('transactions.noPayee' | t) }}</bdi>
            · {{ question.amount | money: question.currency }} · {{ question.date | dateOnly }}
          </p>
          <dl class="sides">
            <div class="side">
              <dt class="small muted">
                {{ 'bank.question.fromBank' | t: { account: question.accountName } }}
              </dt>
              <dd>
                <bdi>{{ question.payeeName || ('transactions.noPayee' | t) }}</bdi>
                <span class="small muted">{{ question.date | dateOnly }}</span>
                <span class="amount">{{ question.amount | money: question.currency }}</span>
                @if (question.note) {
                  <span class="small muted" dir="auto">{{ question.note }}</span>
                }
              </dd>
            </div>
            <div class="side">
              <dt class="small muted">{{ 'bank.question.yours' | t }}</dt>
              <dd>
                @if (question.match; as match) {
                  <bdi>{{ match.payeeName || ('transactions.noPayee' | t) }}</bdi>
                  <span class="small muted">{{ match.date | dateOnly }}</span>
                  <span class="amount">{{ match.amount | money: question.currency }}</span>
                } @else {
                  <span class="small">{{ 'bank.question.gone' | t }}</span>
                }
              </dd>
            </div>
          </dl>
          @if (question.match && !question.match.sameOffered) {
            <p class="field-hint">{{ 'bank.question.notAdoptable' | t }}</p>
          }
          @if (canAnswer()) {
            <div class="cluster">
              @if (question.match?.sameOffered) {
                <button
                  type="button"
                  class="btn btn-primary btn-small"
                  [disabled]="busyId() !== null"
                  [attr.aria-describedby]="'bank-question-' + question.id"
                  (click)="answered.emit({ question, answer: 'SAME' })"
                >
                  {{ 'bank.answer.SAME' | t }}
                </button>
              }
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busyId() !== null"
                [attr.aria-describedby]="'bank-question-' + question.id"
                (click)="answered.emit({ question, answer: 'NEW' })"
              >
                {{ 'bank.answer.NEW' | t }}
              </button>
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busyId() !== null"
                [attr.aria-describedby]="'bank-question-' + question.id + ' ' + hintId"
                (click)="answered.emit({ question, answer: 'SKIP' })"
              >
                {{ 'bank.answer.SKIP' | t }}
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
      gap: var(--space-3);
      padding-block: var(--space-4);
      border-block-end: 1px solid var(--color-divider);
    }
    .question:last-child {
      border-block-end: 0;
    }
    .question-title {
      margin: 0;
      font-weight: 700;
      overflow-wrap: anywhere;
    }
    .sides {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr));
      gap: var(--space-3);
      margin: 0;
    }
    .side {
      padding: var(--space-3);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
    }
    .side dd {
      display: flex;
      flex-direction: column;
      margin: 0;
      overflow-wrap: anywhere;
    }
    .amount {
      font-variant-numeric: tabular-nums;
      font-weight: 700;
    }
  `,
})
export class BankQuestionListComponent {
  readonly questions = input.required<readonly BankQuestion[]>();
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly answered = output<Answered>();

  protected readonly hintId = `bank-skip-hint-${nextId++}`;
}
