import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts } from '../../../core/money';
import { HelpToggleComponent } from '../../../shared/components/help-toggle.component';
import { OverBy, OverByLine } from '../data/advice.models';

/**
 * **Over by, named by account** (docs/features/money-flow.md, "Over by"; #30): where the month's
 * shortfall came from, by the account each charge past the plan was in, and the part the plan
 * itself needs beyond income. A planning figure: it says so, and it moves no money (CLAUDE.md #13).
 *
 * Presentational: the figures in, nothing out. A card is flagged only when the pay before its due
 * date won't cover what it owes; otherwise leaving it on the card is a choice and is said plainly.
 */
@Component({
  selector: 'app-over-by',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe, HelpToggleComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let over = overBy();
    <div class="over-by" role="group" [attr.aria-labelledby]="headingId()">
      <h3 class="over-by-title" [id]="headingId()">
        {{ 'advice.overBy.heading' | t: { amount: over.amount | money: currency() } }}
      </h3>
      <ul class="over-by-lines">
        @for (line of over.accounts; track line.accountId) {
          <li>
            @if (isCard(line)) {
              @if (line.dueDate) {
                {{
                  'advice.overBy.cardDue'
                    | t
                      : {
                          amount: line.amount | money: currency(),
                          account: line.accountName,
                          date: line.dueDate | dateOnly,
                        }
                }}
              } @else {
                {{
                  'advice.overBy.card'
                    | t: { amount: line.amount | money: currency(), account: line.accountName }
                }}
              }
              @if (line.incomeCovers === false && line.dueDate && line.owed) {
                <span class="over-by-flag">
                  {{
                    'advice.overBy.cardShort'
                      | t: { date: line.dueDate | dateOnly, owed: line.owed | money: currency() }
                  }}
                </span>
              }
            } @else {
              {{
                'advice.overBy.bank'
                  | t: { amount: line.amount | money: currency(), account: line.accountName }
              }}
              @if (line.coverFrom; as cover) {
                <span class="over-by-detail">
                  {{
                    'advice.overBy.coverFrom'
                      | t
                        : {
                            account: cover.accountName,
                            balance: cover.balance | money: currency(),
                          }
                  }}
                </span>
              }
            }
          </li>
        }
        @if (positive(over.notFromAnAccount)) {
          <li>
            {{
              'advice.overBy.noAccount' | t: { amount: over.notFromAnAccount | money: currency() }
            }}
          </li>
        }
        @if (positive(over.planned)) {
          <li>
            {{ 'advice.overBy.planned' | t: { amount: over.planned | money: currency() } }}
          </li>
        }
      </ul>
      <p class="card-note">
        {{ 'advice.overBy.note' | t }}
        <app-help-toggle key="advice.overBy.help" />
      </p>
    </div>
  `,
  styles: `
    .over-by {
      margin-block-start: var(--space-4);
      padding-block-start: var(--space-3);
      border-block-start: 1px solid var(--color-divider);
    }

    .over-by-title {
      margin: 0 0 var(--space-2);
      font-size: 1rem;
    }

    .over-by-lines {
      margin: 0 0 var(--space-2);
      padding-inline-start: var(--space-5);
      display: grid;
      gap: var(--space-2);
    }

    .over-by-detail,
    .over-by-flag {
      display: block;
      color: var(--color-muted);
    }

    /* The flag is the one thing here that asks for attention: the danger text colour, as the
       short headline uses, and bold so it does not rely on colour alone. */
    .over-by-flag {
      color: var(--color-accent-text);
      font-weight: 600;
    }
  `,
})
export class OverByComponent {
  readonly overBy = input.required<OverBy>();
  readonly currency = input.required<string>();
  /** Unique per page: Home and Bills & Income may both render one. */
  readonly headingId = input('over-by-heading');

  protected isCard(line: OverByLine): boolean {
    return line.accountType === 'CREDIT_CARD';
  }

  protected positive(amount: string): boolean {
    return compareAmounts(amount, '0') === 1;
  }
}
