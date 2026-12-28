import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { MessageKey } from '../../../core/i18n/messages';
import { AmountHold, BankAnswer, BankQuestion } from '../data/bank.models';

export interface Answered {
  question: BankQuestion;
  answer: BankAnswer;
}

let nextId = 0;

/**
 * "Same one?": each held bank row beside the entry it resembles. Same one is offered only when the
 * server says so (rule 23). When the bank's row is already in the ledger (rule 28a) the answers
 * say what they keep and remove. A `VIEWER` reads and answers nothing.
 */
@Component({
  selector: 'app-bank-question-list',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (canAnswer() && anyHeld()) {
      <p class="field-hint" [id]="hintId">{{ 'bank.question.skipHint' | t }}</p>
    }
    <ul class="questions">
      @for (question of questions(); track question.id) {
        <li class="question" [attr.aria-labelledby]="'bank-question-' + question.id">
          @if (question.bankRowId) {
            <p class="field-hint">{{ 'bank.question.afterLede' | t }}</p>
          }
          <!-- Two compact boxes, one line each: no title above them repeating the bank's row. The
               bank's line names the question for the buttons and the list item. -->
          <dl class="sides">
            <div class="side">
              <dt class="small muted">
                {{ 'bank.question.fromBank' | t: { account: question.accountName } }}
              </dt>
              <dd class="side-line" [id]="'bank-question-' + question.id">
                <bdi class="payee">{{ question.payeeName || ('transactions.noPayee' | t) }}</bdi>
                <span class="small muted">· {{ question.date | dateOnly }}</span>
                @if (question.note) {
                  <span class="small muted" dir="auto">· {{ question.note }}</span>
                }
                <span class="amount">{{ question.amount | money: question.currency }}</span>
              </dd>
            </div>
            <div class="side">
              <dt class="small muted">
                {{ (question.bankRowId ? 'bank.question.recorded' : 'bank.question.yours') | t }}
              </dt>
              <dd class="side-line">
                @if (question.match; as match) {
                  <bdi class="payee">{{ match.payeeName || ('transactions.noPayee' | t) }}</bdi>
                  <span class="small muted">· {{ match.date | dateOnly }}</span>
                  <span class="amount">{{ match.amount | money: question.currency }}</span>
                } @else {
                  <span class="small">{{ 'bank.question.gone' | t }}</span>
                }
              </dd>
            </div>
          </dl>
          @if (question.match; as match) {
            @if (match.adoptsAmount || match.amountHeldBy) {
              <!-- Rule 22a: the bank's amount is not the one typed, so the change is shown. -->
              <p class="amount-change">
                {{
                  'bank.question.amountChange'
                    | t
                      : {
                          yours: (unsigned(match.amount) | money: question.currency),
                          bank: (unsigned(question.amount) | money: question.currency),
                        }
                }}
              </p>
            }
            @if (match.amountHeldBy; as held) {
              <p class="field-hint">{{ heldKey(held) | t }}</p>
            } @else if (!match.sameOffered) {
              <p class="field-hint">
                {{
                  (question.bankRowId
                    ? 'bank.question.afterFromFile'
                    : 'bank.question.notAdoptable'
                  ) | t
                }}
              </p>
            }
          }
          @if (canAnswer()) {
            <div class="cluster">
              @if (question.match?.sameOffered) {
                <button
                  type="button"
                  class="btn btn-primary btn-small"
                  [disabled]="busyId() !== null"
                  [attr.aria-describedby]="
                    'bank-question-' + question.id + ' bank-question-note-' + question.id
                  "
                  (click)="answered.emit({ question, answer: 'SAME' })"
                >
                  {{ (question.bankRowId ? 'bank.answer.after.SAME' : 'bank.answer.SAME') | t }}
                </button>
              }
              <button
                type="button"
                class="btn btn-secondary btn-small"
                [disabled]="busyId() !== null"
                [attr.aria-describedby]="'bank-question-' + question.id"
                (click)="answered.emit({ question, answer: 'NEW' })"
              >
                {{ (question.bankRowId ? 'bank.answer.after.NEW' : 'bank.answer.NEW') | t }}
              </button>
              @if (!question.bankRowId || question.match) {
                @if (skipping() === question.id) {
                  <!-- Skip is for good, so it is asked once more before it is sent. -->
                  <span
                    class="cluster"
                    role="group"
                    [attr.aria-label]="'bank.question.skipAsk' | t"
                  >
                    <button
                      type="button"
                      class="btn btn-secondary btn-small"
                      [disabled]="busyId() !== null"
                      (click)="answered.emit({ question, answer: 'SKIP' })"
                    >
                      {{ 'bank.question.skipConfirm' | t }}
                    </button>
                    <button
                      type="button"
                      class="btn btn-ghost btn-small"
                      (click)="skipping.set(null)"
                    >
                      {{ 'common.cancel' | t }}
                    </button>
                  </span>
                } @else {
                  <button
                    type="button"
                    class="btn btn-ghost btn-small"
                    [disabled]="busyId() !== null"
                    [attr.aria-describedby]="
                      'bank-question-' + question.id + (question.bankRowId ? '' : ' ' + hintId)
                    "
                    (click)="skipping.set(question.id)"
                  >
                    {{ (question.bankRowId ? 'bank.answer.after.SKIP' : 'bank.answer.SKIP') | t }}
                  </button>
                }
              }
            </div>
            @if (question.match?.sameOffered) {
              <p class="small muted note" [id]="'bank-question-note-' + question.id">
                {{ 'needsYou.note.sameOne' | t }}
              </p>
            }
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
    .sides {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr));
      gap: var(--space-2);
      margin: 0;
    }
    .side {
      padding: var(--space-2) var(--space-3);
      border: 1px solid var(--color-divider);
      border-radius: var(--radius-sm);
    }
    .side-line {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: 0 var(--space-1);
      margin: 0;
      overflow-wrap: anywhere;
    }
    .payee {
      font-weight: 600;
    }
    /* The amount at the end of the line, where a figure is looked for; on a narrow screen it
       wraps to the end of the next line rather than leaving a dangling separator. */
    .side-line .amount {
      margin-inline-start: auto;
    }
    .amount {
      font-variant-numeric: tabular-nums;
      font-weight: 700;
    }
    .note {
      margin: 0;
    }
    .amount-change {
      margin: 0;
      font-weight: 600;
      font-variant-numeric: tabular-nums;
      overflow-wrap: anywhere;
    }
  `,
})
export class BankQuestionListComponent {
  readonly questions = input.required<readonly BankQuestion[]>();
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly answered = output<Answered>();

  /** The question whose Skip is waiting for its second tap. */
  protected readonly skipping = signal<string | null>(null);

  /** The Skip hint is about held rows; a row already in the ledger is removed, in its words. */
  protected readonly anyHeld = computed(() => this.questions().some((one) => !one.bankRowId));
  protected readonly hintId = `bank-skip-hint-${nextId++}`;

  /** Why Same one cannot take the bank's amount, in one line. */
  protected heldKey(held: AmountHold): MessageKey {
    return `bank.question.amountHeld.${held}`;
  }

  /** "Your $40.00 → bank's $48.00": both sides go the same way, so the sign says nothing. */
  protected unsigned(amount: string): string {
    return amount.replace(/^-/, '');
  }
}
