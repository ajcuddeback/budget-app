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
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { trimAmount } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors, positiveAmount } from '../../../shared/forms/validators';
import {
  applyScheduleKind,
  buildScheduleGroup,
  resetScheduleGroup,
  scheduleValueOf,
} from '../../bills/data/schedule-form';
import { ScheduleFieldsComponent } from '../../bills/components/schedule-fields.component';
import { ChangeFormValue } from '../data/planner-logic';
import { ChangeKind, RealItem, TargetType } from '../data/planner.models';

/**
 * Add, change or retire one thing in a scenario. Presentational.
 *
 * It reuses the bill and income **schedule editor** and nothing else of the real dialogs: those
 * carry a category, a paying account, a pay link and a debt, none of which a scenario can express
 * (`planner.md`, "What a scenario can change"), so showing them would promise what is not kept.
 * Amounts are `type="text"` strings and never parsed (ADR-0006).
 */
@Component({
  selector: 'app-change-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    ScheduleFieldsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './change-dialog.component.html',
})
export class ChangeDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly targetType = input.required<TargetType>();
  readonly kind = input.required<ChangeKind>();
  /** What the form starts from: the real item, the scenario's add, or the two overlaid. */
  readonly base = input<RealItem | null>(null);
  /** The name the dialog heads itself with when editing. */
  readonly subject = input('');
  /** The month an added envelope is for, `YYYY-MM`, already named. */
  readonly monthName = input('');
  /** `YYYY-MM-DD`, the device's today: where "from when" starts. */
  readonly today = input('');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** The months a goal's plan can change from, as the picker lists them (#136). */
  readonly months = input<readonly { value: string; name: string }[]>([]);
  /** Set when the form sent nothing that differs from the real item. */
  readonly nothingChanged = input(false);

  readonly submitted = output<ChangeFormValue>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    name: ['', [Validators.maxLength(80)]],
    amount: ['', [Validators.required, positiveAmount]],
    schedule: buildScheduleGroup(this.fb),
    startDate: [''],
    date: [''],
    // A bill's "Ends on" (#85): empty, it goes on as the real bill does.
    endDate: [''],
    month: [''],
  });

  private readonly kindNow = signal('MONTHLY');
  protected readonly isRemove = computed(() => this.kind() === 'REMOVE');
  protected readonly isEdit = computed(() => this.kind() === 'EDIT');
  protected readonly hasSchedule = computed(
    () => !this.isRemove() && (this.targetType() === 'BILL' || this.targetType() === 'INCOME'),
  );
  protected readonly hasName = computed(
    () => !this.isRemove() && ['BILL', 'INCOME', 'ENVELOPE'].includes(this.targetType()),
  );
  /** A goal's plan changes from a month, which is picked (#136). */
  protected readonly hasMonth = computed(() => this.targetType() === 'GOAL');
  protected readonly hasAmount = computed(() => !this.isRemove());
  /**
   * A fortnightly schedule starts on its first payment, and one every few months on its first due
   * date, so neither has a separate start.
   */
  protected readonly hasStart = computed(
    () =>
      this.hasSchedule() &&
      this.kindNow() !== 'FORTNIGHTLY' &&
      this.kindNow() !== 'EVERY_N_MONTHS' &&
      this.kindNow() !== 'ONE_TIME',
  );
  /**
   * An income or bill amount takes effect from a date (ADR-0044, ADR-0056); retiring an income
   * source needs its last day. Retiring a bill needs nothing.
   */
  protected readonly hasDate = computed(
    () =>
      (this.targetType() === 'INCOME' && (this.isRemove() || this.isEdit())) ||
      (this.targetType() === 'BILL' && this.isEdit()),
  );
  /** A repeating bill can stop on a date in a scenario, as in the real plan (#85). */
  protected readonly hasEnd = computed(
    () => this.targetType() === 'BILL' && !this.isRemove() && this.kindNow() !== 'ONE_TIME',
  );
  protected readonly nameLocked = computed(() => this.targetType() === 'ENVELOPE' && this.isEdit());

  protected readonly titleKey = computed<MessageKey>(() => {
    const type = this.targetType();
    if (this.isRemove()) {
      return 'planner.dialog.retireIncome';
    }
    if (type === 'DEBT_PLAN') {
      return 'planner.dialog.debtPlan';
    }
    if (type === 'GOAL') {
      return 'planner.dialog.goal';
    }
    const word = type === 'BILL' ? 'Bill' : type === 'INCOME' ? 'Income' : 'Envelope';
    return `planner.dialog.${this.isEdit() ? 'edit' : 'add'}${word}` as MessageKey;
  });

  /** Money leaving is "due"; money arriving is not (the real income dialog says the same). */
  protected readonly scheduleLegendKey = computed<MessageKey>(() =>
    this.targetType() === 'INCOME' ? 'bills.income.schedule' : 'bills.schedule',
  );
  protected readonly firstDueLabelKey = computed<MessageKey>(() =>
    this.targetType() === 'INCOME' ? 'bills.everyMonths.firstPayday' : 'bills.everyMonths.firstDue',
  );
  protected readonly irregularHintKey = computed<MessageKey>(() =>
    this.targetType() === 'INCOME' ? 'bills.income.irregularHint' : 'bills.irregularHint',
  );

  protected readonly amountLabelKey = computed<MessageKey>(() =>
    this.targetType() === 'DEBT_PLAN'
      ? 'planner.dialog.extra'
      : this.targetType() === 'GOAL'
        ? 'planner.dialog.goalAmount'
        : 'planner.dialog.amount',
  );
  protected readonly dateLabelKey = computed<MessageKey>(() =>
    this.isRemove() ? 'planner.dialog.lastPay' : 'planner.dialog.from',
  );
  protected readonly dateHintKey = computed<MessageKey>(() =>
    this.isRemove() ? 'planner.dialog.lastPayHint' : 'planner.dialog.fromHint',
  );

  constructor() {
    this.form.controls.schedule.controls.kind.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((kind) => {
        applyScheduleKind(this.form.controls.schedule, kind);
        this.kindNow.set(kind);
      });

    effect(() => {
      const base = this.base();
      const remove = this.isRemove();
      this.form.reset(
        {
          name: base?.name ?? '',
          amount: base ? trimAmount(base.amount) : '',
          startDate: base?.startDate ?? '',
          // An edit of a dated bill change starts from its own date (#85).
          date: base?.effectiveFrom ?? this.today(),
          endDate: base?.endDate ?? '',
          month: base?.period ?? '',
        },
        { emitEvent: false },
      );
      resetScheduleGroup(this.form.controls.schedule, scheduleValueOf(base?.schedule ?? null));
      this.kindNow.set(base?.schedule?.kind ?? 'MONTHLY');
      // A schedule that is not on this form must not hold it invalid: an envelope, the debt
      // plan's extra and retiring income have none.
      if (this.hasSchedule()) {
        this.form.controls.schedule.enable({ emitEvent: false });
      } else {
        this.form.controls.schedule.disable({ emitEvent: false });
      }
      // What the form asks for depends on what it is: a retire asks for a date and nothing else.
      const needsName = this.hasName() && !this.nameLocked();
      this.form.controls.name.setValidators(
        needsName ? [Validators.required, Validators.maxLength(80)] : [Validators.maxLength(80)],
      );
      this.form.controls.amount.setValidators(remove ? [] : [Validators.required, positiveAmount]);
      this.form.controls.date.setValidators(this.hasDate() ? [Validators.required] : []);
      this.form.controls.month.setValidators(this.hasMonth() ? [Validators.required] : []);
      if (this.nameLocked()) {
        this.form.controls.name.disable({ emitEvent: false });
      } else {
        this.form.controls.name.enable({ emitEvent: false });
      }
      for (const control of [
        this.form.controls.name,
        this.form.controls.amount,
        this.form.controls.date,
        this.form.controls.month,
      ]) {
        control.updateValueAndValidity({ emitEvent: false });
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
