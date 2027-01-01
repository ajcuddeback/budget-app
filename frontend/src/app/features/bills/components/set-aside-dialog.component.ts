import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { trimAmount } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { aboveZero, applyServerFieldErrors } from '../../../shared/forms/validators';
import { Account, isCard } from '../../accounts/data/account.models';
import { Transaction } from '../../transactions/data/transaction.models';
import { SaveUp, SetAsideRequest } from '../data/bills.models';

/** Unsigned, as every amount typed here is: the direction is "into savings". Zero is refused. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/**
 * **Set aside** for a bill saving up (#212, ADR-0093): the amount (this month's remainder, which
 * may be changed), from which account (never a card), and the date (this month). Or **Already moved
 * it? Link it**, which lists only money that came into the savings account, so no purchase can be
 * linked (D9). The server records the transfer, or links the row, and checks every rule again.
 *
 * Presentational: inputs in, outputs out.
 */
@Component({
  selector: 'app-set-aside-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './set-aside-dialog.component.html',
})
export class SetAsideDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly name = input.required<string>();
  readonly saveUp = input.required<SaveUp>();
  readonly currency = input.required<string>();
  /** Open accounts in the household's currency; cards are left out here. */
  readonly accounts = input.required<readonly Account[]>();
  /** The account to open on when it is not the savings account itself. `''` for none. */
  readonly defaultAccountId = input('');
  /** Today, `YYYY-MM-DD`: the date opens on it, and no later date is offered. */
  readonly today = input.required<string>();
  /** Money that came into the savings account lately, nothing else: what Link it offers. */
  readonly linkRows = input<readonly Transaction[] | null>(null);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<SetAsideRequest>();
  /** Link it was chosen: the page reads the rows it may offer. */
  readonly linkWanted = output<void>();
  readonly closed = output<void>();

  protected readonly fromAccounts = computed(() =>
    this.accounts().filter((account) => !isCard(account)),
  );
  /** The first of this month: a set-aside is dated in it (M4). */
  protected readonly firstOfMonth = computed(() => `${this.today().slice(0, 7)}-01`);
  protected readonly linking = signal(false);
  protected readonly picked = signal('');
  protected readonly submitKey = computed<MessageKey>(() =>
    this.busy()
      ? 'common.saving'
      : this.linking()
        ? 'bills.setAside.link'
        : 'bills.saveUp.setAside',
  );
  protected readonly held = computed(() => this.busy() || (this.linking() && this.picked() === ''));

  readonly form = this.fb.group({
    amount: ['', [Validators.required, Validators.pattern(AMOUNT), aboveZero]],
    fromAccountId: ['', [Validators.required]],
    date: ['', [Validators.required]],
  });

  /** Whether the amount and date were filled in, and whether From was: each once, never again. */
  private seeded = false;
  private fromSeeded = false;

  constructor() {
    // Filled in once, and From once there is an account to name. Never again: a list read again
    // while the dialog is open must not change what is shown, or move money from an account the
    // person did not see (review of #212, L3). What is sent is exactly what the form shows.
    effect(() => {
      const accounts = this.fromAccounts();
      untracked(() => this.seed(accounts));
    });
    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  private seed(accounts: readonly Account[]): void {
    if (!this.seeded) {
      this.seeded = true;
      this.form.reset({
        amount: trimAmount(this.saveUp().toSetAside),
        fromAccountId: '',
        date: this.today(),
      });
    }
    if (this.fromSeeded || accounts.length === 0) {
      return;
    }
    this.fromSeeded = true;
    const savings = this.saveUp().accountId;
    const wanted = this.defaultAccountId();
    const others = accounts.filter((account) => account.id !== savings);
    const from = others.some((account) => account.id === wanted)
      ? wanted
      : (others[0]?.id ?? (accounts.some((one) => one.id === savings) ? savings : ''));
    this.form.controls.fromAccountId.setValue(from);
  }

  protected showLink(on: boolean): void {
    this.linking.set(on);
    this.picked.set('');
    if (on) {
      this.linkWanted.emit();
    }
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    if (this.linking()) {
      const transactionId = this.picked();
      if (transactionId !== '') {
        this.submitted.emit({ date: this.today(), transactionId, today: this.today() });
      }
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    if (!this.fromAccounts().some((account) => account.id === value.fromAccountId)) {
      // The account it named has gone from the list since (archived, say): ask again rather than
      // send one the select no longer shows.
      this.form.controls.fromAccountId.setValue('');
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit({
      date: value.date,
      amount: value.amount.trim(),
      fromAccountId: value.fromAccountId,
      today: this.today(),
    });
  }
}
