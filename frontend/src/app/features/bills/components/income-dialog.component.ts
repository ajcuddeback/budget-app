import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { trimAmount } from '../../../core/money';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { IncomeFormValue, incomeStartsOnItsOwn, payTermsChanged } from '../data/bill-patch';
import { IncomeSource, PayKind } from '../data/bills.models';
import { ScheduleKind } from '../data/schedule.models';
import {
  applyScheduleKind,
  buildScheduleGroup,
  resetScheduleGroup,
  scheduleValueOf,
} from '../data/schedule-form';
import { ScheduleFieldsComponent } from './schedule-fields.component';

const NAME_MAX_LENGTH = 80;

/** Unsigned: income arriving is money in, and the direction is the table, not the sign. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** The server's bounds: a rate under a million, hours in a week. */
const RATE = /^\d{1,6}(\.\d{1,4})?$/;
const HOURS = /^\d{1,3}(\.\d{1,2})?$/;

/**
 * Describe money arriving on a schedule.
 *
 * **The amount is what arrives each time, not the month's total.** A fortnightly wage lands two
 * or three times in a month and the server works the month out; a client that asked for the
 * month's figure would be asking somebody to do that arithmetic in their head.
 *
 * **Hourly pay is a take-home rate and a weekly hours range** (ADR-0044); the plan counts the low
 * end. **Changed pay asks "from when?"** — the next paycheck, or a date — because each paycheck
 * uses the terms in effect on its pay date and the months before keep theirs.
 *
 * There is no `sourceOfTruth` control: it says where a figure came from, and a client asserting
 * that its own typed number was derived from history would make the field a lie.
 */
@Component({
  selector: 'app-income-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    ScheduleFieldsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './income-dialog.component.html',
})
export class IncomeDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly source = input<IncomeSource | null>(null);
  readonly accounts = input.required<readonly Account[]>();
  readonly currency = input.required<string>();
  /** Today as `YYYY-MM-DD`, for the "from a date" field's default. */
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<IncomeFormValue>();
  readonly closed = output<void>();

  protected readonly editing = computed(() => this.source() !== null);
  protected readonly titleKey = computed<MessageKey>(() =>
    this.editing() ? 'bills.income.editTitle' : 'bills.income.addTitle',
  );
  /** Archived accounts are not offered: they exist so history reads, not for new plans. */
  protected readonly choosableAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived),
  );

  readonly form = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(NAME_MAX_LENGTH)]],
    payKind: this.fb.control<PayKind>('FIXED'),
    amount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    hourlyRate: ['', [Validators.required, Validators.pattern(RATE)]],
    minHours: ['', [Validators.required, Validators.pattern(HOURS)]],
    maxHours: ['', [Validators.required, Validators.pattern(HOURS)]],
    startDate: [''],
    changeFrom: this.fb.control<'next' | 'date'>('next'),
    effectiveFrom: ['', [Validators.required]],
    accountId: [''],
    schedule: buildScheduleGroup(this.fb),
  });

  private readonly value = toSignal(this.form.valueChanges, { initialValue: null });

  private readonly kindNow = signal<ScheduleKind>('MONTHLY');
  /** One time: a single fixed payment, so hourly pay and "Starts on" are not offered. */
  protected readonly oneTime = computed(() => this.kindNow() === 'ONE_TIME');
  /** One-time and every-few-months sources start on their own date, so no Starts on (#210). */
  protected readonly showsStartDate = computed(() => incomeStartsOnItsOwn(this.kindNow()));

  protected readonly hourly = computed(
    () => !this.oneTime() && (this.value()?.payKind ?? 'FIXED') === 'HOURLY',
  );

  /** Asked only when editing pay: a new source's terms have always applied. */
  protected readonly asksFromWhen = computed(() => {
    const source = this.source();
    return source !== null && this.value() !== null && payTermsChanged(source, this.rawValue());
  });

  protected readonly choosesDate = computed(
    () => this.asksFromWhen() && this.value()?.changeFrom === 'date',
  );

  constructor() {
    this.form.controls.schedule.controls.kind.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((kind) => {
        applyScheduleKind(this.form.controls.schedule, kind);
        this.kindNow.set(kind);
        if (kind === 'ONE_TIME') {
          // "Weeks of hours" means nothing for one payment; the server refuses it (payKind).
          this.form.controls.payKind.setValue('FIXED');
        }
      });

    effect(() => {
      const source = this.source();
      this.form.reset(
        {
          name: source?.name ?? '',
          payKind: source?.payKind ?? 'FIXED',
          amount: source?.payKind === 'HOURLY' ? '' : trimAmount(source?.amount ?? ''),
          hourlyRate: trimAmount(source?.hourlyRate ?? ''),
          minHours: trimAmount(source?.minHours ?? ''),
          maxHours: trimAmount(source?.maxHours ?? ''),
          startDate: source?.startDate ?? '',
          changeFrom: 'next',
          effectiveFrom: this.today(),
          accountId: source?.accountId ?? '',
        },
        { emitEvent: false },
      );
      resetScheduleGroup(this.form.controls.schedule, scheduleValueOf(source?.schedule ?? null));
      this.kindNow.set(source?.schedule.kind ?? 'MONTHLY');
      this.applyEnabled();
    });

    // Only the pay kind's own fields, and the date only when it is asked for, are validated.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => this.applyEnabled());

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
    this.submitted.emit(this.rawValue());
  }

  private rawValue(): IncomeFormValue {
    return this.form.getRawValue();
  }

  private applyEnabled(): void {
    const controls = this.form.controls;
    const hourly = controls.payKind.value === 'HOURLY';
    toggle(controls.amount, !hourly);
    toggle(controls.hourlyRate, hourly);
    toggle(controls.minHours, hourly);
    toggle(controls.maxHours, hourly);
    const source = this.source();
    const dated =
      source !== null &&
      controls.changeFrom.value === 'date' &&
      payTermsChanged(source, this.rawValue());
    toggle(controls.effectiveFrom, dated);
  }
}

/** Disables a control without an event, so a hidden field is neither validated nor looped on. */
function toggle(control: AbstractControl, on: boolean): void {
  if (on && !control.enabled) {
    control.enable({ emitEvent: false });
  } else if (!on && control.enabled) {
    control.disable({ emitEvent: false });
  }
}
