import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { trimAmount } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors, positiveAmount } from '../../../shared/forms/validators';
import { AddCardToPlanRequest, Card } from '../data/card.models';

/** A percentage under 1000 with at most three places, the debt plan's shape. */
const RATE = /^[0-9]{1,3}(\.[0-9]{1,3})?$/;

/**
 * **Add to debt plan**: the card joins the plan owing what its ledger owes. The minimum is asked
 * for, and the APR opens on the card's own when it has one.
 */
@Component({
  selector: 'app-add-card-to-plan',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './add-card-to-plan.component.html',
})
export class AddCardToPlanComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly card = input.required<Card>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<AddCardToPlanRequest>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    minimumPayment: ['', [Validators.required, positiveAmount]],
    apr: ['', [Validators.required, Validators.pattern(RATE)]],
  });

  constructor() {
    effect(() => {
      const apr = this.card().apr;
      this.form.reset({ minimumPayment: '', apr: apr ? trimAmount(apr) : '' });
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
    this.submitted.emit({ minimumPayment: value.minimumPayment.trim(), apr: value.apr.trim() });
  }
}
