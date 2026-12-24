import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { map } from 'rxjs';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { currentDate, shiftDate } from '../../../core/period';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { Asset } from '../data/asset.models';
import { HoldingFormValue, HoldingMode, accountsFor, weightText } from '../data/asset-sale';
import { shortfall } from '../data/asset-text';

type FieldName = 'quantity' | 'date' | 'amount' | 'accountId';

const QUANTITY = /^\d{1,9}(\.\d{1,6})?$/;
const ABOVE_ZERO = /[1-9]/;

/**
 * One dialog for the three things a person says about money and a holding (#103):
 *
 * - **sell**: how much (a metal only; blank is all), the date, what you got, and the account it
 *   went **Into**;
 * - **buy** (Add more): how much, the date, what you paid (optional) and the account it came
 *   **From**;
 * - **paid**: what you paid for what you owned before. It records a price and **moves no money**.
 *
 * Presentational: it takes the asset, the accounts and the failure, and emits what was typed. It
 * says so on screen whenever no account is chosen, because then no money moves (CLAUDE.md rule 13).
 * The server decides everything; these checks only save a round trip.
 */
@Component({
  selector: 'app-holding-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './holding-dialog.component.html',
  styles: `
    .holding-fields {
      align-items: flex-start;
    }

    .holding-fields > .field {
      flex: 1 1 10rem;
    }
  `,
})
export class HoldingDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly i18n = inject(I18nService);

  readonly mode = input.required<HoldingMode>();
  readonly asset = input.required<Asset>();
  /** Every account; the dialog offers the open ones in the asset's currency. */
  readonly accounts = input<readonly Account[]>([]);
  /** The holding now, as text ("62.2 g"), for the hint under a sale's weight. */
  readonly holdingText = input('');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<HoldingFormValue>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    quantity: [''],
    date: [currentDate(), [Validators.required]],
    amount: ['', [positiveAmount]],
    accountId: [''],
  });

  private readonly formValue = toSignal(
    this.form.valueChanges.pipe(map(() => this.form.getRawValue())),
    { initialValue: this.form.getRawValue() },
  );

  protected readonly isMetal = computed(() => this.asset().kind === 'PRECIOUS_METAL');
  protected readonly errorValues = computed(() =>
    shortfall(this.error(), (quantity) =>
      weightText(this.asset(), quantity, (key, params) => this.i18n.t(key, params)),
    ),
  );
  protected readonly showQuantity = computed(() => this.isMetal() && this.mode() !== 'paid');
  protected readonly showDate = computed(() => this.mode() !== 'paid');
  protected readonly showAccount = computed(() => this.mode() !== 'paid');
  protected readonly choosable = computed(() =>
    accountsFor(this.accounts(), this.asset().currency),
  );
  protected readonly hasAccount = computed(() => this.formValue().accountId !== '');

  protected readonly titleKey = computed<MessageKey>(() => {
    switch (this.mode()) {
      case 'sell':
        return 'assets.sell.title';
      case 'buy':
        return 'assets.buy.title';
      default:
        return 'assets.history2.paidTitle';
    }
  });

  /** The amount's label, with the currency inside its one bracket (#105). */
  protected readonly amountKey = computed<MessageKey>(() => {
    switch (this.mode()) {
      case 'sell':
        return 'assets.sell.amountIn';
      case 'buy':
        return 'assets.buy.paidIn';
      default:
        return 'assets.history2.paidIn';
    }
  });

  protected readonly accountKey = computed<MessageKey>(() =>
    this.mode() === 'sell' ? 'assets.sell.into' : 'assets.buy.from',
  );

  protected readonly noAccountKey = computed<MessageKey>(() =>
    this.mode() === 'sell' ? 'assets.sell.intoNone' : 'assets.buy.fromNone',
  );

  /** The line that says whether money moves. Always one of the two while an account is offered. */
  protected readonly moneyKey = computed<MessageKey>(() => {
    if (this.hasAccount()) {
      return this.mode() === 'sell' ? 'assets.sell.willAdd' : 'assets.buy.willTake';
    }
    return this.mode() === 'sell' ? 'assets.sell.noMoney' : 'assets.buy.noMoney';
  });

  protected readonly submitKey = computed<MessageKey>(() => {
    if (this.busy()) {
      return 'common.saving';
    }
    switch (this.mode()) {
      case 'sell':
        return 'assets.sell.submit';
      case 'buy':
        return 'assets.buy.submit';
      default:
        return 'common.save';
    }
  });

  /** A sale, or a purchase from an account, writes a ledger row: not later than today. */
  protected readonly latestDate = computed(() =>
    this.mode() === 'buy' && !this.hasAccount() ? shiftDate(currentDate(), 1) : currentDate(),
  );

  constructor() {
    effect(() => {
      this.mode();
      untracked(() =>
        this.form.reset({ quantity: '', date: currentDate(), amount: '', accountId: '' }),
      );
    });
    // Exactly one open account in the asset's currency is the obvious one: preselected (#105, as
    // the check-in's surplus is, #88). A sale always names an amount, so Into is chosen at once.
    // Add more's price is optional, so From follows it while the person has not touched From: a
    // price selects the account, a blank price is No account (so a blank price is never refused).
    // A choice the person made (including No account) is never overwritten, and the accounts may
    // arrive after the dialog opens.
    effect(() => {
      const mode = this.mode();
      const only = this.choosable();
      const amount = this.formValue().amount.trim();
      untracked(() => {
        const control = this.form.controls.accountId;
        if (mode === 'paid' || !control.pristine) {
          return;
        }
        const wanted = only.length === 1 && (mode === 'sell' || amount !== '') ? only[0].id : '';
        if (control.value !== wanted) {
          control.setValue(wanted);
        }
      });
    });
    effect(() => {
      const failure = this.error();
      // A refusal with a sentence of its own (an oversell) is said once, in the alert above; a
      // second "not accepted" under the field would say it twice (#105).
      if (failure && (failure.code === null || failure.code === 'validation-failed')) {
        applyServerFieldErrors(this.form, failure);
        if (failure.fields.includes('intoAccountId') || failure.fields.includes('fromAccountId')) {
          this.form.controls.accountId.setErrors({ server: true });
          this.form.controls.accountId.markAsTouched();
        }
      }
    });
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    const value = this.form.getRawValue();
    const mode = this.mode();
    const refuse = (name: FieldName, error: Record<string, boolean>) => {
      this.form.controls[name].setErrors(error);
      this.form.controls[name].markAsTouched();
    };
    if (this.showQuantity()) {
      const quantity = value.quantity.trim();
      if (quantity === '' && mode === 'buy') {
        refuse('quantity', { required: true });
      } else if (quantity !== '' && !(QUANTITY.test(quantity) && ABOVE_ZERO.test(quantity))) {
        refuse('quantity', { positiveAmount: true });
      }
    }
    const amount = value.amount.trim();
    if (amount === '') {
      // A sale and a price are always said; a purchase may leave it, unless an account is named.
      if (mode !== 'buy' || value.accountId !== '') {
        refuse('amount', { required: true });
      }
    } else if (value.accountId !== '' && aboveZero(this.form.controls.amount) !== null) {
      // Money that moves has to be more than nothing.
      refuse('amount', { positiveAmount: true });
    }
    if (this.showDate() && (value.date === '' || value.date > this.latestDate())) {
      refuse('date', value.date === '' ? { required: true } : { futureDate: true });
    }
    this.form.markAllAsTouched();
    if (this.form.invalid) {
      return;
    }
    this.submitted.emit(value);
  }
}
