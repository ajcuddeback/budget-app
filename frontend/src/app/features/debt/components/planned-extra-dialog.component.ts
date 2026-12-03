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
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { hasPaymentsLinked } from '../data/planned-extra';
import { PlannedExtra, PlannedExtraFormValue } from '../data/planned-extra.models';

/** The one thing the picker needs to know about a debt. */
export interface DebtChoice {
  readonly id: string;
  readonly name: string;
}

/**
 * Add or change a planned extra: an amount for one month, for one debt or for *Let the plan
 * decide* (#68, ADR-0057).
 *
 * Presentational. Two places use it. On a debt's page the debt is fixed and the month is chosen; on
 * the Budget page the month is the one on screen and the debt is chosen, with *Let the plan decide*
 * first. A row with payments counted toward it cannot move or change debt and cannot drop below
 * what is paid: the sheet says so and the server enforces it (`planned-extra-has-payments`).
 */
@Component({
  selector: 'app-planned-extra-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    PeriodPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './planned-extra-dialog.component.html',
})
export class PlannedExtraDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The row being changed, or `null` when adding. */
  readonly row = input<PlannedExtra | null>(null);
  /** The debt a new row starts on; `''` is *Let the plan decide*. */
  readonly debtId = input('');
  /** The debts to choose from. `null` fixes the debt, and the sheet shows no picker. */
  readonly choices = input<readonly DebtChoice[] | null>(null);
  /** The name *Let the plan decide* would go to now, for *"Let the plan decide (Visa now)"*. */
  readonly planTarget = input<string | null>(null);
  /** The debt's name when it is fixed, for the title. */
  readonly debtName = input<string | null>(null);
  /** The month a new row starts on, `YYYY-MM`. */
  readonly month = input.required<string>();
  /** When true the month is stated and not chosen: the Budget page names it. */
  readonly monthLocked = input(false);
  /** The earliest month that can be chosen: this one. A past month is refused by the server. */
  readonly minMonth = input.required<string>();
  readonly currency = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<PlannedExtraFormValue>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    debtId: [''],
    month: ['', [Validators.required, Validators.pattern(/^\d{4}-\d{2}$/)]],
    amount: ['', [Validators.required, positiveAmount, aboveZero]],
    note: ['', [Validators.maxLength(500)]],
  });

  protected readonly editing = computed(() => this.row() !== null);

  /** Payments count toward this row: it stays where it is, and cannot go below what they are. */
  protected readonly pinned = computed(() => {
    const row = this.row();
    return row !== null && hasPaymentsLinked(row);
  });

  constructor() {
    effect(() => {
      const row = this.row();
      this.form.reset(
        {
          debtId: row ? (row.debtId ?? '') : this.debtId(),
          month: row ? row.month : this.month(),
          amount: row ? trimmed(row.amount) : '',
          note: row?.note ?? '',
        },
        { emitEvent: false },
      );
      // A row with payments counted toward it does not move or change debt.
      const pinned = row !== null && hasPaymentsLinked(row);
      for (const control of [this.form.controls.debtId, this.form.controls.month]) {
        if (pinned) {
          control.disable({ emitEvent: false });
        } else {
          control.enable({ emitEvent: false });
        }
      }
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
    this.submitted.emit(this.form.getRawValue());
  }
}

/** `2000.0000` → `2000`, for a field somebody is about to edit; string surgery, never a parse. */
function trimmed(amount: string): string {
  return amount.includes('.') ? amount.replace(/0+$/, '').replace(/\.$/, '') : amount;
}
