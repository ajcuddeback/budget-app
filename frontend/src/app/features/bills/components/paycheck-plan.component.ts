import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { trimAmount } from '../../../core/money';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Paycheck } from '../data/bills.models';

const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/**
 * Change one paycheck's plan figure, from its More (bills-and-income.md, *One paycheck's own
 * figures*).
 *
 * The amount opens on **that date's** planned amount, not the source's usual one. It is saved as
 * fixed pay from that pay date (ADR-0044): this paycheck and later ones plan it, earlier ones keep
 * theirs. A plan moves no money, and the hint says so (CLAUDE.md #13). The page sends nothing when
 * the amount is unchanged, so opening and saving cannot replace a later change of pay.
 */
@Component({
  selector: 'app-paycheck-plan',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './paycheck-plan.component.html',
})
export class PaycheckPlanComponent {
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
    plannedAmount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
  });

  constructor() {
    effect(() => this.form.reset({ plannedAmount: trimAmount(this.paycheck().plannedAmount) }));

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
    this.submitted.emit(this.form.getRawValue().plannedAmount.trim());
  }
}
