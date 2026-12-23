import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { compareAmounts } from '../../../core/money';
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
import { hasPaymentsLinked, poolLabelFor, PoolLabel } from '../data/planned-extra';
import { currentPeriod } from '../../../core/period';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  PlannedExtra,
  PlannedExtraFormValue,
  PlannedExtraLimits,
} from '../data/planned-extra.models';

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
  styleUrl: './planned-extra-dialog.component.css',
})
export class PlannedExtraDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly i18n = inject(I18nService);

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

  /**
   * What each debt can take in the month on the sheet (#128), or `null` when not known: not loaded
   * yet, a past month, or a server a release behind. Nothing is filtered or capped without it.
   */
  readonly limits = input<PlannedExtraLimits | null>(null);

  readonly submitted = output<PlannedExtraFormValue>();
  readonly closed = output<void>();
  /** The month on the sheet, once it is a month: the page answers by loading `limits`. */
  readonly monthChange = output<string>();

  private readonly monthValue = signal('');
  private readonly debtValue = signal('');
  private readonly amountValue = signal('');
  /** The server's own refusal for over-planning, kept with the amount it refused. */
  private readonly serverOver = signal<{
    maximum: string;
    month: string;
    amount: string;
  } | null>(null);

  private readonly overBox = viewChild<ElementRef<HTMLElement>>('overBox');

  /** Limits only count for the month they were fetched for. */
  private readonly activeLimits = computed(() => {
    const found = this.limits();
    return found !== null && found.month === this.monthValue() ? found : null;
  });

  /**
   * What *Let the plan decide* reads on the debt picker (#134): where the money goes in the month
   * on the sheet, from the limits' pool entry. The current month names today's rung; a later one
   * says *"(X in June 2027)"*; no rung owing says nothing. Without limits for that month, the
   * name the page passed in.
   */
  protected readonly poolLabel = computed<PoolLabel>(() => {
    const month = this.monthValue();
    const pool = this.activeLimits()?.limits.find((limit) => limit.debtId === null);
    if (pool === undefined) {
      return poolLabelFor(this.planTarget(), month, currentPeriod());
    }
    const named = poolLabelFor(pool.targetName, month, currentPeriod());
    // A current month with no name from the server is an older server: today's name stands.
    return named.kind === 'none' && month <= currentPeriod()
      ? poolLabelFor(this.planTarget(), month, currentPeriod())
      : named;
  });

  protected readonly poolName = computed(() => {
    const label = this.poolLabel();
    return label.kind === 'none' ? '' : label.name;
  });

  protected readonly poolMonth = computed(() => {
    const label = this.poolLabel();
    return label.kind === 'in' ? this.i18n.formatMonth(label.month) : '';
  });

  /** The ceiling for the chosen debt (or the pool) this month; `null` when unknown. */
  protected readonly maximum = computed<string | null>(() => {
    const debt = this.debtValue() || null;
    const entry = this.activeLimits()?.limits.find((limit) => limit.debtId === debt);
    return entry ? entry.maximum : null;
  });

  readonly form = this.fb.group({
    debtId: [''],
    month: ['', [Validators.required, Validators.pattern(/^\d{4}-\d{2}$/)]],
    amount: [
      '',
      [
        Validators.required,
        positiveAmount,
        aboveZero,
        (control: AbstractControl) => this.overBalance(control),
      ],
    ],
    note: ['', [Validators.maxLength(500)]],
  });

  protected readonly editing = computed(() => this.row() !== null);

  /** Payments count toward this row: it stays where it is, and cannot go below what they are. */
  protected readonly pinned = computed(() => {
    const row = this.row();
    return row !== null && hasPaymentsLinked(row);
  });

  /** The debts that can still take something that month, plus the edited row's own. */
  protected readonly visibleChoices = computed(() => {
    const debts = this.choices();
    const known = this.activeLimits();
    if (debts === null || known === null) {
      return debts;
    }
    const own = this.row()?.debtId ?? null;
    return debts.filter((debt) => {
      const entry = known.limits.find((limit) => limit.debtId === debt.id);
      return debt.id === own || entry === undefined || compareAmounts(entry.maximum, '0') !== 0;
    });
  });

  protected readonly clientOver = computed(() => {
    const max = this.maximum();
    const typed = this.amountValue().trim();
    return max !== null && typed !== '' && compareAmounts(typed, max) === 1;
  });

  /** The ceiling to show under the amount: the client's, or the server's if it said so. */
  protected readonly overShown = computed<{ maximum: string; month: string } | null>(() => {
    const max = this.maximum();
    if (this.clientOver() && max !== null) {
      return { maximum: max, month: this.monthValue() };
    }
    const refused = this.serverOver();
    return refused !== null && refused.amount === this.amountValue().trim() ? refused : null;
  });

  /**
   * The name the ceiling is about. Let the plan decide is capped at what the debt it pays that
   * month owes, so it names that debt; `null` only from an older server, whose ceiling is the
   * whole plan's.
   */
  protected readonly limitName = computed<string | null>(() => {
    const debt = this.debtValue();
    if (debt === '') {
      return this.activeLimits()?.limits.find((limit) => limit.debtId === null)?.targetName ?? null;
    }
    return this.choices()?.find((choice) => choice.id === debt)?.name ?? this.debtName();
  });

  /**
   * The balance the extra would pay down, as the server worked it out: the chosen debt's figures, or
   * the pool target's. `null` when the server sent none (an older one, or no row that month).
   */
  protected readonly breakdown = computed(() => {
    const debt = this.debtValue() || null;
    const entry = this.activeLimits()?.limits.find((limit) => limit.debtId === debt);
    const name = this.limitName();
    if (!entry?.figures || name === null) {
      return null;
    }
    return {
      name,
      month: this.monthValue(),
      currency: entry.currency,
      ...entry.figures,
      left: entry.maximum,
      showOtherExtras: compareAmounts(entry.figures.otherExtras, '0') !== 0,
    };
  });

  /** The alert shows every refusal but this one, which the amount field says itself. */
  protected readonly alertError = computed(() => {
    const failure = this.error();
    return failure?.code === 'planned-extra-over-balance' ? null : failure;
  });

  constructor() {
    effect(() => {
      // On a short screen the field's own refusal can sit under the sticky buttons, leaving a
      // greyed-out Save with no reason in sight: bring it into view.
      this.overShown();
      this.overBox()?.nativeElement.scrollIntoView?.({ block: 'nearest' });
    });
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => this.syncValues());
    effect(() => {
      // A ceiling arriving or changing re-judges the amount already typed.
      this.maximum();
      this.form.controls.amount.updateValueAndValidity();
    });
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
      this.syncValues();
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
      const month = this.monthValue();
      if (/^\d{4}-\d{2}$/.test(month)) {
        this.monthChange.emit(month);
      }
    });
    effect(() => {
      const failure = this.error();
      if (failure) {
        if (failure.code === 'planned-extra-over-balance') {
          const maximum = failure.params['maximum'];
          const month = failure.params['month'];
          this.serverOver.set({
            maximum: typeof maximum === 'string' ? maximum : '0',
            month: typeof month === 'string' ? month : untracked(this.monthValue),
            amount: untracked(this.amountValue).trim(),
          });
        }
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  private syncValues(): void {
    const value = this.form.getRawValue();
    this.monthValue.set(value.month);
    this.debtValue.set(value.debtId);
    this.amountValue.set(value.amount);
  }

  /** More than the debt, or the plan, can take that month: the server would refuse it. */
  private overBalance(control: AbstractControl): ValidationErrors | null {
    const max = this.maximum();
    const value: unknown = control.value;
    if (max === null || typeof value !== 'string' || value.trim() === '') {
      return null;
    }
    return compareAmounts(value.trim(), max) === 1 ? { overBalance: true } : null;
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
