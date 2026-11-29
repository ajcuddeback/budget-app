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
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors, positiveAmount } from '../../../shared/forms/validators';
import { CardCharge, CardChargeRequest } from '../data/card.models';

/**
 * **Log interest** or **Log the annual fee**: an amount and the day it was charged. The server
 * records it on the card as spending under *Interest & fees*.
 */
@Component({
  selector: 'app-card-charge',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './card-charge.component.html',
})
export class CardChargeComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly kind = input.required<CardCharge>();
  readonly cardName = input.required<string>();
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<CardChargeRequest>();
  readonly closed = output<void>();

  protected readonly titleKey = computed<MessageKey>(() =>
    this.kind() === 'INTEREST' ? 'card.interestTitle' : 'card.feeTitle',
  );

  readonly form = this.fb.group({
    amount: ['', [Validators.required, positiveAmount]],
    date: ['', [Validators.required]],
  });

  constructor() {
    effect(() => {
      this.form.reset({ amount: '', date: this.today() });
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
    this.submitted.emit({ kind: this.kind(), amount: value.amount.trim(), date: value.date });
  }
}
