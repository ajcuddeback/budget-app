import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { InboxItemComponent } from '../../../shared/components/inbox-item.component';
import { BankPairNotice } from '../data/bank-pairs.models';

/**
 * Review of what the matcher paired on its own (ADR-0082): one line each, with Undo. Reached from
 * Home's one "matched" line; a `VIEWER` reads it and undoes nothing.
 */
@Component({
  selector: 'app-bank-matched-list',
  imports: [InboxItemComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="inbox">
      @for (notice of notices(); track notice.id) {
        <li
          app-inbox-item
          [title]="line(notice)"
          [actions]="[{ id: 'undo', label: 'bank.pairs.undo' | t }]"
          [canAnswer]="canAnswer()"
          [busy]="busyId() !== null"
          (acted)="undone.emit(notice.id)"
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
export class BankMatchedListComponent {
  private readonly i18n = inject(I18nService);

  readonly notices = input<readonly BankPairNotice[]>([]);
  readonly canAnswer = input(false);
  readonly busyId = input<string | null>(null);

  readonly undone = output<string>();

  /** "Paired the $500.00 card payment from Checking (Nov 3 → Nov 5)". */
  protected line(notice: BankPairNotice): string {
    return this.i18n.t(
      notice.cardPayment ? 'bank.pairs.paired.card' : 'bank.pairs.paired.transfer',
      {
        amount: this.i18n.formatMoney(notice.amount, notice.currency),
        from: notice.from.accountName,
        to: notice.to.accountName,
        fromDate: this.i18n.formatDate(notice.from.date),
        toDate: this.i18n.formatDate(notice.to.date),
      },
    );
  }
}
