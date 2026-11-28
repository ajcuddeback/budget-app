import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { IncomeSource } from '../data/bills.models';

/**
 * Retire an income source, asking for its last day (ADR-0044).
 *
 * Paychecks on or before the end date keep counting, so retiring a job in January leaves December
 * as it was. The date opens on today.
 */
@Component({
  selector: 'app-retire-income',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './retire-income.component.html',
})
export class RetireIncomeComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly source = input.required<IncomeSource>();
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The end date, `YYYY-MM-DD`. */
  readonly submitted = output<string>();
  readonly closed = output<void>();

  readonly form = this.fb.group({ endDate: ['', [Validators.required]] });

  constructor() {
    effect(() => this.form.reset({ endDate: this.today() }));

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
    this.submitted.emit(this.form.getRawValue().endDate);
  }
}
