import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { InboxAction, InboxItemComponent } from '../../../shared/components/inbox-item.component';
import { Bill, BillSuggestion } from '../../bills/data/bills.models';

export type SuggestionAnswer =
  | { suggestion: BillSuggestion; kind: 'add' }
  | { suggestion: BillSuggestion; kind: 'dismiss' }
  | { suggestion: BillSuggestion; kind: 'link'; bill: Bill };

/**
 * *Looks like a bill* (#98): a steady charge with no bill. **Add as a bill** opens the bill form
 * filled in, **It's a bill I have** picks the bill it pays, and *Not a bill* stops suggesting it.
 */
@Component({
  selector: 'app-suggestion-list',
  imports: [InboxItemComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="inbox">
      @for (suggestion of suggestions(); track key(suggestion)) {
        <li
          app-inbox-item
          [title]="title(suggestion)"
          [detail]="detail(suggestion)"
          [note]="note(suggestion)"
          [actions]="actions"
          [canAnswer]="canAnswer()"
          [busy]="busy()"
          (acted)="onAction(suggestion, $event)"
        >
          @if (canAnswer()) {
            @if (linking() === key(suggestion)) {
              <div class="cluster">
                <label class="field-inline">
                  <span class="small">{{ 'needsYou.suggest.which' | t }}</span>
                  <select class="input" (change)="billId.set(picked($event))">
                    @for (bill of bills(); track bill.id) {
                      <option [value]="bill.id" [selected]="bill.id === billId()">
                        {{ bill.name }}
                      </option>
                    }
                  </select>
                </label>
                <button
                  type="button"
                  class="btn btn-secondary btn-small"
                  [disabled]="busy() || billId() === ''"
                  (click)="link(suggestion)"
                >
                  {{ 'needsYou.suggest.link' | t }}
                </button>
              </div>
            }
            <div>
              <button
                type="button"
                class="btn btn-ghost btn-small"
                [disabled]="busy()"
                (click)="answered.emit({ suggestion, kind: 'dismiss' })"
              >
                {{ 'needsYou.suggest.notBill' | t }}
              </button>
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
    .field-inline {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
  `,
})
export class SuggestionListComponent {
  private readonly i18n = inject(I18nService);

  readonly suggestions = input.required<readonly BillSuggestion[]>();
  /** The bills "It's a bill I have" offers. */
  readonly bills = input<readonly Bill[]>([]);
  /** The household currency, which suggestions are in. */
  readonly currency = input.required<string>();
  readonly canAnswer = input(false);
  readonly busy = input(false);

  readonly answered = output<SuggestionAnswer>();

  protected readonly linking = signal<string | null>(null);
  protected readonly billId = signal('');

  protected readonly actions: readonly InboxAction[] = [
    { id: 'add', label: this.i18n.t('needsYou.suggest.add'), primary: true },
    { id: 'have', label: this.i18n.t('needsYou.suggest.have') },
  ];

  protected key(suggestion: BillSuggestion): string {
    return `${suggestion.payeeId}:${suggestion.accountId}`;
  }

  protected onAction(suggestion: BillSuggestion, action: string): void {
    if (action === 'add') {
      this.answered.emit({ suggestion, kind: 'add' });
      return;
    }
    const key = this.key(suggestion);
    this.linking.set(this.linking() === key ? null : key);
    this.billId.set(this.bills()[0]?.id ?? '');
  }

  protected link(suggestion: BillSuggestion): void {
    const bill = this.bills().find((one) => one.id === this.billId());
    if (bill) {
      this.answered.emit({ suggestion, kind: 'link', bill });
    }
  }

  protected title(suggestion: BillSuggestion): string {
    return this.i18n.t('needsYou.suggest.title', {
      payee: suggestion.payeeName,
      cadence: this.i18n.t(this.cadence(suggestion)),
    });
  }

  protected detail(suggestion: BillSuggestion): string {
    return this.i18n.t('needsYou.suggest.detail', {
      amount: this.i18n.formatMoney(suggestion.amount, this.currency()),
      date: this.i18n.formatDate(suggestion.nextDate),
      count: suggestion.occurrences,
    });
  }

  protected note(suggestion: BillSuggestion): string {
    return this.i18n.t('needsYou.note.suggestion', {
      amount: this.i18n.formatMoney(suggestion.amount, this.currency()),
      cadence: this.i18n.t(this.cadence(suggestion)),
    });
  }

  private cadence(suggestion: BillSuggestion): MessageKey {
    return `bills.suggest.cadence.${suggestion.cadence}`;
  }

  protected picked(event: Event): string {
    return (event.target as HTMLSelectElement).value;
  }
}
