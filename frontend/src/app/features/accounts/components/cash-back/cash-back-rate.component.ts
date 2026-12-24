import { ChangeDetectionStrategy, Component, effect, inject, input, output } from '@angular/core';
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { ApiError } from '../../../../core/api-error';
import { TranslatePipe } from '../../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../../shared/components/field-error.component';
import { ModalDirective } from '../../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../../shared/forms/validators';
import { plainRate } from '../../data/cash-back.models';

const RATE = /^\d{1,3}(\.\d{1,3})?$/;

/** A percentage above 0 and at most 100, with at most three decimals. Text in, text out. */
function cashBackRate(control: AbstractControl<string>) {
  const typed = control.value.trim();
  if (typed === '') {
    return null;
  }
  const whole = Number(typed.split('.')[0]);
  const zero = /^0+(\.0+)?$/.test(typed);
  // Compared as text and whole numbers, never as a float of the fraction (ADR-0006).
  const over = whole > 100 || (whole === 100 && /\.\d*[1-9]/.test(typed));
  return RATE.test(typed) && !zero && !over ? null : { rate: true };
}

/**
 * The card's **reward rate** (#148): a percentage, only ever used for an estimate that moves no
 * money. **Remove rate** clears it.
 */
@Component({
  selector: 'app-cash-back-rate',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog
      appModal
      class="dialog"
      aria-labelledby="cash-back-rate-title"
      (dismissed)="closed.emit()"
    >
      <form [formGroup]="form" (ngSubmit)="submit()" class="stack" novalidate>
        <h2 class="dialog-title" id="cash-back-rate-title">
          {{ 'card.cashBack.rateTitle' | t: { name: cardName() } }}
        </h2>

        <app-error-alert [error]="error()" />

        <div class="field">
          <label for="cash-back-rate">{{ 'card.cashBack.rateLabel' | t }}</label>
          <input
            id="cash-back-rate"
            class="input"
            type="text"
            inputmode="decimal"
            autocomplete="off"
            spellcheck="false"
            dir="ltr"
            formControlName="rate"
            aria-describedby="cash-back-rate-hint cash-back-rate-error"
            [attr.aria-invalid]="
              form.controls.rate.invalid && form.controls.rate.touched ? 'true' : null
            "
          />
          <p class="field-hint" id="cash-back-rate-hint">{{ 'card.cashBack.rateHint' | t }}</p>
          @if (form.controls.rate.hasError('rate') && form.controls.rate.touched) {
            <p class="field-error" id="cash-back-rate-error">
              {{ 'card.cashBack.rateInvalid' | t }}
            </p>
          } @else {
            <app-field-error [control]="form.controls.rate" errorId="cash-back-rate-error" />
          }
        </div>

        <div class="cluster dialog-actions">
          <button type="submit" class="btn btn-primary" [disabled]="busy()">
            {{ (busy() ? 'common.saving' : 'card.cashBack.rateSave') | t }}
          </button>
          @if (rate() !== null) {
            <button
              type="button"
              class="btn btn-secondary"
              [disabled]="busy()"
              (click)="saved.emit(null)"
            >
              {{ 'card.cashBack.rateRemove' | t }}
            </button>
          }
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="closed.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
        </div>
      </form>
    </dialog>
  `,
})
export class CashBackRateComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly cardName = input.required<string>();
  /** The rate now, `"1.500"`, or `null`. */
  readonly rate = input<string | null>(null);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The new rate, or `null` to remove it. */
  readonly saved = output<string | null>();
  readonly closed = output<void>();

  readonly form = this.fb.group({ rate: ['', [Validators.required, cashBackRate]] });

  constructor() {
    effect(() => {
      const rate = this.rate();
      this.form.reset({ rate: rate === null ? '' : plainRate(rate) });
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
    this.saved.emit(this.form.getRawValue().rate.trim());
  }
}
