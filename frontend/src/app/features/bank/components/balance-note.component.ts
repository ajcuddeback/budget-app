import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DateOnlyPipe, DateTimePipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts } from '../../../core/money';
import type { AccountBank } from '../../accounts/data/account.models';

/**
 * What the bank says about a linked account (rule 32). When it differs from Budget Owl, both
 * figures and the difference show, all of them the server's, and Correct balance is offered.
 * Nothing is ever corrected on its own.
 */
@Component({
  selector: 'app-bank-balance-note',
  imports: [RouterLink, TranslatePipe, MoneyPipe, DateOnlyPipe, DateTimePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="bank-note">
      @if (bank().balance !== undefined) {
        <p class="small">
          {{
            'bank.note.balance'
              | t: { amount: (bank().balance | money: currency()), date: (asOfDay() | dateOnly) }
          }}
        </p>
      }
      <p class="small muted">
        @if (bank().lastSyncedAt; as at) {
          {{ 'bank.note.synced' | t: { when: (at | dateTime) } }}
        } @else {
          {{ 'bank.note.neverSynced' | t }}
        }
      </p>
      @if (differs()) {
        <p class="small difference">
          {{
            'bank.note.difference'
              | t
                : {
                    ours: (bank().ledgerBalance | money: currency()),
                    difference: (bank().difference | money: currency()),
                  }
          }}
        </p>
      }
      @if (bank().openQuestions > 0) {
        <p class="small">
          <a class="link" routerLink="/bank-connections/questions">
            {{ (differs() ? 'bank.note.answerFirst' : 'bank.note.questions') | t }}
          </a>
        </p>
      } @else if (differs() && canWrite()) {
        <p>
          <button
            type="button"
            class="btn btn-secondary btn-small"
            [disabled]="busy()"
            (click)="correctRequested.emit()"
          >
            {{ 'bank.note.correct' | t }}
            <span class="visually-hidden">{{ name() }}</span>
          </button>
        </p>
      }
    </div>
  `,
  styles: `
    .bank-note p {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .bank-note p + p {
      margin-block-start: var(--space-1);
    }
    .difference {
      color: var(--color-accent-text);
      font-weight: 600;
    }
  `,
})
export class BankBalanceNoteComponent {
  readonly bank = input.required<AccountBank>();
  readonly currency = input.required<string>();
  readonly name = input.required<string>();
  readonly canWrite = input(false);
  readonly busy = input(false);

  readonly correctRequested = output<void>();

  protected readonly asOfDay = computed(() => this.bank().asOfDate ?? this.bank().asOf);
  protected readonly differs = computed(() => {
    const difference = this.bank().difference;
    return difference !== undefined && compareAmounts(difference, '0') !== 0;
  });
}
