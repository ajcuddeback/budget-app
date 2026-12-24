import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { OverByLine, Tip } from '../data/advice.models';
import { MoneyTipsComponent } from './money-tips.component';

/**
 * A card's own Over by line and tips, on its page (docs/features/money-flow.md, "Over by", "Tips").
 * A section of its own, beside the card's figures. Nothing here moves money: **Pay** asks the page
 * to open its Pay from dialog, which records the payment.
 */
@Component({
  selector: 'app-card-advice',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe, MoneyTipsComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (shown()) {
      <section class="card stack" aria-labelledby="card-tips-heading">
        <h2 class="card-title" id="card-tips-heading">{{ 'advice.tips.heading' | t }}</h2>
        @if (line(); as over) {
          <p>
            @if (over.dueDate) {
              {{
                'advice.overBy.cardDue'
                  | t
                    : {
                        amount: over.amount | money: currency(),
                        account: over.accountName,
                        date: over.dueDate | dateOnly,
                      }
              }}
            } @else {
              {{
                'advice.overBy.card'
                  | t: { amount: over.amount | money: currency(), account: over.accountName }
              }}
            }
            @if (over.incomeCovers === false && over.dueDate && over.owed) {
              <strong class="flag">
                {{
                  'advice.overBy.cardShort'
                    | t: { date: over.dueDate | dateOnly, owed: over.owed | money: currency() }
                }}
              </strong>
            }
          </p>
          <p class="card-note">{{ 'advice.overBy.note' | t }}</p>
        }
        @if (tips().length > 0) {
          <app-money-tips
            [tips]="tips()"
            [currency]="currency()"
            [canWrite]="canWrite()"
            [canDismiss]="canWrite()"
            [busyKey]="busyKey()"
            [payHere]="true"
            (pay)="pay.emit($event)"
            (dismissed)="dismissed.emit($event)"
          />
        }
      </section>
    }
  `,
  styles: `
    .flag {
      display: block;
      color: var(--color-accent-text);
    }
  `,
})
export class CardAdviceComponent {
  readonly tips = input<readonly Tip[]>([]);
  /** This card's share of the month's Over by, or `null`. */
  readonly line = input<OverByLine | null>(null);
  readonly currency = input.required<string>();
  readonly canWrite = input(false);
  readonly busyKey = input<string | null>(null);

  readonly pay = output<Tip>();
  readonly dismissed = output<string>();

  protected readonly shown = computed(() => this.tips().length > 0 || this.line() !== null);
}
