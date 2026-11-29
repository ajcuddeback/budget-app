import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { trimAmount } from '../../../core/money';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Paycheck } from '../data/bills.models';

const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/**
 * Mark a paycheck received with what really arrived (ADR-0044).
 *
 * The amount opens filled in with the plan figure — for an hourly wage, the low end — because
 * that is the number to correct, and what is entered replaces the plan for this paycheck only.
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
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The amount, as typed: a string from the keystroke to the database (ADR-0006). */
  readonly submitted = output<string>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    receivedAmount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
  });

  constructor() {
    effect(() => {
      const paycheck = this.paycheck();
      this.form.reset({
        receivedAmount: trimAmount(paycheck.receivedAmount ?? paycheck.plannedAmount),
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
    this.submitted.emit(this.form.getRawValue().receivedAmount.trim());
  }
}
