import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
} from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { trimAmount } from '../../../core/money';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Paycheck, ReceivePaycheckRequest } from '../data/bills.models';

const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** What the dialog hands back. `recordDeposit` is null when there is no choice to make. */
export interface PaycheckSubmission {
  receivedAmount: string;
  recordDeposit: boolean | null;
}

/** The request for a submission: `recordDeposit` is sent as chosen, and left out when not offered. */
export function receiveRequest(submission: PaycheckSubmission): ReceivePaycheckRequest {
  return submission.recordDeposit === null
    ? { receivedAmount: submission.receivedAmount }
    : { receivedAmount: submission.receivedAmount, recordDeposit: submission.recordDeposit };
}

/**
 * Mark a paycheck received with what really arrived (ADR-0044).
 *
 * The amount opens filled in with the plan figure — for an hourly wage, the low end — because
 * that is the number to correct, and what is entered replaces the plan for this paycheck only.
 *
 * **"Add to {account}"** (#87) is offered only when the income source has an account, and a
 * paycheck whose deposit is a transaction it did not record (a link) offers nothing, since the
 * server would refuse to change it. It opens ticked for a new receipt, and for a received one it
 * reflects `recordedTransaction`.
 */
@Component({
  selector: 'app-paycheck-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './paycheck-dialog.component.html',
})
export class PaycheckDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The income source's name, for the title. */
  readonly name = input.required<string>();
  readonly paycheck = input.required<Paycheck>();
  /** The source's account, from which the deposit would be recorded; null when it has none. */
  readonly accountName = input<string | null>(null);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The amount, as typed: a string from the keystroke to the database (ADR-0006). */
  readonly submitted = output<PaycheckSubmission>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    receivedAmount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    recordDeposit: [true],
  });

  /** A deposit that is only linked is not this dialog's to move. */
  protected readonly offersDeposit = computed(() => {
    const paycheck = this.paycheck();
    const recorded = paycheck.recordedTransaction === true;
    const linkedOnly = paycheck.received && paycheck.transactionId !== null && !recorded;
    return this.accountName() !== null && !linkedOnly;
  });

  constructor() {
    effect(() => {
      const paycheck = this.paycheck();
      this.form.reset({
        receivedAmount: trimAmount(paycheck.receivedAmount ?? paycheck.plannedAmount),
        recordDeposit: paycheck.received ? paycheck.recordedTransaction === true : true,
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
    if (this.busy()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    this.submitted.emit({
      receivedAmount: value.receivedAmount.trim(),
      recordDeposit: this.offersDeposit() ? value.recordDeposit : null,
    });
  }
}
