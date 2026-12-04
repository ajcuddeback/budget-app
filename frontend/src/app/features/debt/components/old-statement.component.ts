import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { map, merge, of } from 'rxjs';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors, positiveAmount } from '../../../shared/forms/validators';
import { Debt } from '../data/debt.models';
import { PastBalanceRequest } from '../data/debt-history.models';

/** The server's floor for any debt date (`DebtDates.requirePlausible`). */
export const EARLIEST_STATEMENT = '1900-01-01';

/** `2026-09-01` → `2026-08-31`. A calendar question, not money. */
export function dayBefore(iso: string): string {
  const [year, month, day] = iso.split('-').map(Number);
  const before = new Date(Date.UTC(year, month - 1, day - 1));
  return before.toISOString().slice(0, 10);
}

/**
 * The statement's date rules, mirroring the server's so the person finds out before submitting:
 * not before 1900, not in the future, and before the debt's current balance date. The server still
 * decides.
 */
export function statementDate(latestBefore: () => string, today: () => string) {
  return (control: AbstractControl): ValidationErrors | null => {
    const value: unknown = control.value;
    if (typeof value !== 'string' || value === '') {
      return null;
    }
    if (value < EARLIEST_STATEMENT) {
      return { tooEarly: true };
    }
    if (value > today()) {
      return { future: true };
    }
    return value > latestBefore() ? { tooLate: true } : null;
  };
}

/**
 * Add an old statement: what the debt owed on an earlier date.
 *
 * It extends the debt's history and **never changes today's balance or the plan** — the sheet says
 * so, because "add a balance" reads as "change the balance". The amount stays a string from the
 * keystroke to the server (ADR-0006). Presentational: it takes the debt and reports a request.
 */
@Component({
  selector: 'app-old-statement',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './old-statement.component.html',
})
export class OldStatementComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly debt = input.required<Debt>();
  /** Today, `YYYY-MM-DD`, in the viewer's own calendar. */
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<PastBalanceRequest>();
  readonly closed = output<void>();

  /** The newest date an old statement may carry: the day before the current balance's. */
  protected readonly latest = computed(() => {
    const before = dayBefore(this.debt().anchorDate);
    return before < this.today() ? before : this.today();
  });

  protected readonly earliest = EARLIEST_STATEMENT;

  readonly form = this.fb.group({
    date: [
      '',
      [
        Validators.required,
        statementDate(
          () => dayBefore(this.debt().anchorDate),
          () => this.today(),
        ),
      ],
    ],
    balance: ['', [Validators.required, positiveAmount]],
  });

  /** The date's own message, since the shared field error has no sentence for these rules. */
  protected readonly dateMessage = toSignal(
    merge(of(null), this.form.controls.date.events).pipe(map(() => this.messageOf())),
    { initialValue: null },
  );

  constructor() {
    effect(() => {
      this.debt();
      this.form.reset({ date: '', balance: '' }, { emitEvent: false });
    });
    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  private messageOf(): MessageKey | null {
    const control = this.form.controls.date;
    if (!control.invalid || !(control.touched || control.dirty)) {
      return null;
    }
    const errors = control.errors ?? {};
    if (errors['required']) {
      return 'debt.oldStatement.error.dateRequired';
    }
    if (errors['tooEarly']) {
      return 'debt.oldStatement.error.dateTooEarly';
    }
    if (errors['future']) {
      return 'debt.oldStatement.error.dateFuture';
    }
    if (errors['tooLate']) {
      return 'debt.oldStatement.error.dateTooLate';
    }
    return 'validation.server';
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.form.controls.date.updateValueAndValidity();
      return;
    }
    const { date, balance } = this.form.getRawValue();
    this.submitted.emit({ date, balance: balance.trim() });
  }
}
