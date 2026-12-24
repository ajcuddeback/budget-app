import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../../core/api-error';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../../shared/components/field-error.component';
import { ModalDirective } from '../../../../shared/components/modal.directive';
import { applyServerFieldErrors, positiveAmount } from '../../../../shared/forms/validators';
import { leg, legsOf } from '../../../bank/data/bank-legs';
import { BankRowOfferComponent } from '../../../bank/pages/bank-row-offer.component';
import { Account } from '../../data/account.models';
import { RecordCashBackRequest } from '../../data/cash-back.models';

/** Where the cash back went. */
export type CashBackDestination = 'CARD' | 'DEPOSIT';

/**
 * **Record cash back** (#148): the amount, the day it arrived and where it went, a statement
 * credit on the card or a deposit into an account. With a bank connection, the synced row that is
 * already this cash back is offered first (rule 30), and declining it says so (rule 28a).
 */
@Component({
  selector: 'app-record-cash-back',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './record-cash-back.component.html',
  styles: `
    .choice-text {
      display: flex;
      flex-direction: column;
    }
    .choices {
      border: 0;
      margin: 0;
      padding: 0;
      min-inline-size: 0;
    }
  `,
})
export class RecordCashBackComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The card: its id, name and whether it is linked to the bank. */
  readonly card = input.required<{ id: string; name: string; bank?: unknown }>();
  /** Where a deposit may go: open, in the card's currency, and not the card. */
  readonly accounts = input<readonly Account[]>([]);
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<RecordCashBackRequest>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    amount: ['', [Validators.required, positiveAmount]],
    date: ['', [Validators.required]],
    destination: this.fb.control<CashBackDestination>('CARD'),
    depositAccountId: [''],
  });

  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly values = signal<Readonly<Record<string, unknown>>>({});

  protected readonly depositing = computed(() => {
    this.values();
    return this.form.controls.destination.value === 'DEPOSIT';
  });

  /** One leg: money arriving on the card, or in the account it was paid into. */
  protected readonly bankLegs = computed(() => {
    this.values();
    const value = this.form.getRawValue();
    const into =
      value.destination === 'DEPOSIT'
        ? this.accounts().find((account) => account.id === value.depositAccountId)
        : this.card();
    return legsOf(leg(into, 'in', value.amount, value.date));
  });

  constructor() {
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => this.values.set(value));

    effect(() => {
      this.form.reset({
        amount: '',
        date: this.today(),
        destination: 'CARD',
        depositAccountId: '',
      });
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    const value = this.form.getRawValue();
    const deposit = value.destination === 'DEPOSIT';
    if (deposit && value.depositAccountId === '') {
      this.form.controls.depositAccountId.setErrors({ required: true });
      this.form.controls.depositAccountId.markAsTouched();
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const [bankMatchToken] = this.bankTokens();
    this.submitted.emit({
      amount: value.amount.trim(),
      date: value.date,
      ...(deposit ? { depositAccountId: value.depositAccountId } : {}),
      ...(bankMatchToken
        ? { bankMatchToken }
        : this.bankDeclined()
          ? { bankRowsDeclined: true as const }
          : {}),
    });
  }
}
