import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ReactiveFormsModule } from '@angular/forms';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { BalanceFieldComponent } from '../../accounts/components/balance-field.component';
import { ACCOUNT_TYPES, accountTypeKey } from '../../accounts/data/account.models';
import { MessageKey } from '../../../core/i18n/messages';
import {
  LinkableAccount,
  LinkableDebt,
  LinkableInvestment,
  ProviderAccount,
} from '../data/bank.models';
import { LOAN_TYPES, LinkForm } from '../data/link-form';

/** One bank account and what to do with it (rules 6 to 8). The form is the page's. */
@Component({
  selector: 'app-bank-link-card',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    FieldErrorComponent,
    BalanceFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './link-card.component.html',
  styleUrl: './link-card.component.css',
})
export class BankLinkCardComponent {
  readonly account = input.required<ProviderAccount>();
  readonly form = input.required<LinkForm>();
  readonly index = input.required<number>();
  /** Accounts this card may link: same currency and not taken by another (rule 7). */
  readonly options = input.required<readonly LinkableAccount[]>();
  /** Investments this card may be tracked as: same currency, not chosen elsewhere (#99). */
  readonly investments = input<readonly LinkableInvestment[]>([]);
  /** The chosen investment, `''` for a new one. */
  readonly chosenAsset = input('');
  /** Debts this card may keep as a loan: same currency, not chosen elsewhere (#165). */
  readonly debts = input<readonly LinkableDebt[]>([]);
  /** The chosen debt, `''` for a new one. */
  readonly chosenDebt = input('');
  /** The selected action, as a signal the page keeps current. */
  readonly action = input.required<string>();
  /** The chosen account id. */
  readonly chosen = input.required<string>();
  readonly chosenDate = input.required<string>();
  /** The account type chosen for a new account, `''` until one is. */
  readonly accountType = input('');
  /** The earliest date the server allows, after it refused the chosen one; `''` otherwise. */
  readonly tooEarly = input('');
  /** Linked already through a different connection: nothing can be chosen here. */
  readonly elsewhereLinked = input(false);
  /** The link's account was created by it, so its date is not editable. */
  readonly createdLink = input(false);

  protected readonly types = ACCOUNT_TYPES;
  protected readonly loanTypes = LOAN_TYPES;
  protected readonly loanTypeKey = (type: string): MessageKey => `debt.type.${type}` as MessageKey;
  protected readonly typeKey = accountTypeKey;
  protected readonly id = computed(() => `bank-link-${this.index()}`);
  /** A new card is asked what it owes, as the bank shows it (#147). */
  protected readonly card = computed(() => this.accountType() === 'CREDIT_CARD');
  protected readonly suggested = computed(() => {
    const id = this.account().suggestedAccountId;
    return this.options().find((one) => one.accountId === id) ?? null;
  });
  private readonly option = computed(
    () => this.options().find((one) => one.accountId === this.chosen()) ?? null,
  );
  protected readonly chosenName = computed(() => this.option()?.name ?? '');
  /** Moving makes sense only onto another account than the one the rows are in now. */
  protected readonly canMove = computed(() => {
    const account = this.account();
    const chosen = this.chosen();
    return (
      this.action() === 'LINK' &&
      chosen !== '' &&
      chosen !== account.linkedAccountId &&
      !this.option()?.openedFromBank &&
      (account.linkedAccountId !== null || account.syncedElsewhere > 0)
    );
  });
  /** The day the chosen account's opening balance is from, when the bank set it. */
  protected readonly openedOn = computed(() => this.option()?.openedFromBankOn ?? null);
  /** Choosing an earlier date than the default can bring in rows the opening balance holds. */
  protected readonly movedEarlier = computed(() => {
    const option = this.option();
    const date = this.chosenDate();
    // An account opened with the bank's balance takes nothing older, so there is nothing to warn of.
    return (
      option !== null && !option.openedFromBankOn && date !== '' && date < option.defaultSyncFrom
    );
  });
  protected readonly showDate = computed(
    () => !(this.createdLink() && this.chosen() === this.account().linkedAccountId),
  );
}
