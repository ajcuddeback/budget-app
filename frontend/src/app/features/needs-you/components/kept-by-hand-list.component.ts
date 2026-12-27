import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { InboxAction, InboxItemComponent } from '../../../shared/components/inbox-item.component';
import { KeptByHand, keptKey } from '../data/kept-by-hand';

export interface KeptAnswer {
  item: KeptByHand;
  paid: boolean;
}

/**
 * *Kept by hand* (recommendation 1): a bill due from an account the bank cannot see, so no
 * statement will settle it. **It's paid** records the payment as Mark paid does; **Not yet** waits.
 */
@Component({
  selector: 'app-kept-by-hand-list',
  imports: [AvatarComponent, ChipComponent, InboxItemComponent, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="inbox">
      @for (item of items(); track key(item)) {
        <li
          app-inbox-item
          [title]="title(item)"
          [detail]="detail(item)"
          [note]="note(item)"
          [actions]="actions"
          [canAnswer]="canAnswer()"
          [busy]="busy()"
          (acted)="answered.emit({ item, paid: $event === 'paid' })"
        >
          <app-avatar
            inboxLead
            source="hand"
            [name]="item.bill.name"
            [category]="item.bill.categoryName"
            [parentCategory]="item.bill.categoryParentName"
          />
          <app-chip class="kept-chip" tone="by-hand" icon="pencil">
            {{ 'needsYou.kept.chip' | t: { bill: item.bill.name } }}
          </app-chip>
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
    /* Above the question, as the design shows it; projected into the item's own column. */
    .kept-chip {
      order: -1;
      align-self: flex-start;
    }
  `,
})
export class KeptByHandListComponent {
  private readonly i18n = inject(I18nService);

  readonly items = input.required<readonly KeptByHand[]>();
  readonly canAnswer = input(false);
  readonly busy = input(false);

  readonly answered = output<KeptAnswer>();

  protected readonly key = keptKey;
  protected readonly actions: readonly InboxAction[] = [
    { id: 'paid', label: this.i18n.t('needsYou.kept.paid'), primary: true },
    { id: 'notYet', label: this.i18n.t('needsYou.kept.notYet') },
  ];

  protected title(item: KeptByHand): string {
    return this.i18n.t('needsYou.kept.title', {
      amount: this.i18n.formatMoney(item.occurrence.expectedAmount, item.bill.currency),
    });
  }

  /** "Your bank can't see this loan. Due Aug 25." */
  protected detail(item: KeptByHand): string {
    const date = this.i18n.formatDate(item.occurrence.dueDate);
    const due = this.i18n.t(
      item.occurrence.overdue ? 'needsYou.kept.wasDue' : 'needsYou.kept.due',
      {
        date,
      },
    );
    const account = item.bill.paidFromAccountName;
    if (item.bill.debtId) {
      return `${this.i18n.t('needsYou.kept.loan')} ${due}`;
    }
    return account ? `${this.i18n.t('needsYou.kept.account', { account })} ${due}` : due;
  }

  /** The account and amount the tap records, as the server will; never an estimate. */
  protected note(item: KeptByHand): string {
    if (item.bill.debtId) {
      return this.i18n.t('needsYou.note.keptDebt', { debt: item.bill.debtName ?? item.bill.name });
    }
    if (!item.account) {
      return this.i18n.t('needsYou.note.keptChoose');
    }
    const said = {
      amount: this.i18n.formatMoney(item.occurrence.expectedAmount, item.bill.currency),
      account: item.account.name,
    };
    return this.i18n.t('needsYou.note.keptPaid', said);
  }
}
