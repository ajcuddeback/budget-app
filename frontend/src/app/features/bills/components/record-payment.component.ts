import { debtBoxDebt, debtBoxTicked } from '../../../core/debt-box';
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
import { RouterLink } from '@angular/router';
import { ApiError } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { OccurrenceFormValue } from '../data/bill-patch';
import { Bill, BillOccurrence } from '../data/bills.models';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/**
 * Record a payment that was not simply "what was budgeted, today".
 *
 * **Planned and actual are both kept.** A bill carries what it was expected to cost; a payment
 * carries what really left. The difference is the useful number, and a bill whose amount varies
 * is unrepresentable without it — so this asks for the real figure and the date it went.
 *
 * **The due date is a field only for an `IRREGULAR` bill.** Those project nothing by definition,
 * so recording against a date is what brings the occurrence into being (ADR-0032). For every
 * other bill the date is the row that was tapped, and is shown rather than asked for: a date the
 * schedule does not imply is a `404`.
 *
 * **"Paid from" is not optional**: marking a bill paid records a payment in an account, or links a
 * transaction already recorded (#115), and never just ticks it. It opens on the one this payment
 * already used, or else the one this person used last. A payment linked to a charge some other way
 * (a check-in) keeps that charge, and says so rather than offering a choice the server would
 * refuse. With no account to pay from it says so and links to adding one.
 */
@Component({
  selector: 'app-record-payment',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
    DateOnlyPipe,
    MoneyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './record-payment.component.html',
})
export class RecordPaymentComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly bill = input.required<Bill>();
  /** The occurrence being recorded against, or `null` for an irregular bill's new one. */
  readonly occurrence = input<BillOccurrence | null>(null);
  /** Today as `YYYY-MM-DD`, supplied by the page so this component has no clock of its own. */
  readonly today = input.required<string>();
  /** The accounts "Paid from" may name: open, and in the bill's currency. */
  readonly accounts = input<readonly Account[]>([]);
  /** The account to open on when this payment has none: the one last used, or `''`. */
  readonly defaultAccountId = input('');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<OccurrenceFormValue>();
  /** "Use a transaction already recorded" (#112), instead of recording a payment here. */
  readonly useTransactionRequested = output<void>();
  readonly closed = output<void>();

  /** An irregular bill has no projected date, so the person chooses one. */
  protected readonly choosesDate = computed(() => this.occurrence() === null);
  /** Linked to a transaction this payment did not record, so the account is not a choice here. */
  protected readonly linkedElsewhere = computed(() => {
    const occurrence = this.occurrence();
    return !!occurrence?.transactionId && !occurrence.recordedTransaction;
  });
  /** An unpaid occurrence can be settled by a transaction that already exists. */
  protected readonly canUseTransaction = computed(() => this.occurrence()?.status === 'DUE');
  /** Nothing to record the payment in, and no charge already behind it: the sheet cannot save. */
  protected readonly needsAccount = computed(
    () => !this.linkedElsewhere() && this.accounts().length === 0,
  );
  protected readonly titleKey = computed<MessageKey>(() =>
    this.choosesDate() ? 'bills.recordTitle' : 'bills.paidTitle',
  );

  /**
   * Whether there is a budgeted figure worth filling in.
   *
   * An irregular bill has no projected occurrence and often no meaningful expected amount, so the
   * field opens empty — and the hint must not then promise that "the budgeted figure is filled in
   * for you", which is a screen telling the reader something it has not done.
   */
  protected readonly amountHintKey = computed<MessageKey>(() => {
    const prefill = this.occurrence()?.actualAmount ?? this.occurrence()?.expectedAmount;
    return prefill && Number(prefill) !== 0
      ? 'bills.actualAmountHint'
      : 'bills.actualAmountHintBlank';
  });

  readonly form = this.fb.group({
    dueDate: ['', [Validators.required]],
    actualAmount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    paidDate: [''],
    paidFromAccountId: [''],
    recordDebt: [true],
  });

  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly values = signal<Readonly<Record<string, unknown>>>({});
  /** A payment about to be recorded from an account; never an amendment of one already made. */
  protected readonly bankLegs = computed(() => {
    this.values();
    const occurrence = this.occurrence();
    if (this.linkedElsewhere() || occurrence?.status === 'PAID') {
      return [];
    }
    const value = this.form.getRawValue();
    const account = this.accounts().find((one) => one.id === value.paidFromAccountId);
    return legsOf(leg(account, 'out', value.actualAmount, value.paidDate || this.today()));
  });

  /** The debt the box records against, when the server says it applies (L6); else none. */
  protected readonly debtName = computed(() => debtBoxDebt(this.bill()));

  constructor() {
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => this.values.set(value));

    // Disabled and unticked while there is no account to name, ticked again once there is one.
    this.form.controls.paidFromAccountId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.syncDebtBox());

    effect(() => {
      const occurrence = this.occurrence();
      this.form.reset({
        dueDate: occurrence?.dueDate ?? this.today(),
        // Defaulted to what was budgeted, which is the figure most people are confirming.
        actualAmount: occurrence?.actualAmount ?? occurrence?.expectedAmount ?? '',
        paidDate: occurrence?.paidDate ?? this.today(),
        paidFromAccountId: occurrence?.recordedTransaction
          ? (occurrence.paidFromAccountId ?? '')
          : occurrence?.transactionId
            ? ''
            : this.defaultAccountId(),
        recordDebt: debtBoxTicked(true, this.bill().existingPayment),
      });
      this.syncDebtBox();
    });

    effect(() => {
      // Required whenever there is an account to choose, so a payment is never recorded nowhere.
      const control = this.form.controls.paidFromAccountId;
      if (!this.linkedElsewhere() && this.accounts().length > 0) {
        control.addValidators(Validators.required);
      } else {
        control.removeValidators(Validators.required);
      }
      control.updateValueAndValidity({ emitEvent: false });
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  private syncDebtBox(): void {
    const box = this.form.controls.recordDebt;
    if (this.form.controls.paidFromAccountId.value === '') {
      box.setValue(false, { emitEvent: false });
      box.disable({ emitEvent: false });
    } else if (box.disabled) {
      box.enable({ emitEvent: false });
      box.setValue(debtBoxTicked(true, this.bill().existingPayment), { emitEvent: false });
    }
  }

  protected submit(): void {
    if (this.busy() || this.needsAccount() || this.bankLooking()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { recordDebt, ...value } = this.form.getRawValue();
    const [bankMatchToken] = this.bankTokens();
    this.submitted.emit({
      ...value,
      ...(bankMatchToken ? { bankMatchToken } : {}),
      ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}),
      recordDebtPayment: this.debtName() !== null && recordDebt && value.paidFromAccountId !== '',
    });
  }
}
