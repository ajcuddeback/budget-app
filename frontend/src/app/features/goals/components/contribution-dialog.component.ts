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
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, trimAmount } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { Goal } from '../data/goal.models';
import { ContributionFormValue, Direction, Said } from '../data/goal-patch';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

/** Unsigned: the direction carries the sign, not a minus typed into the field. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/**
 * *Set money aside*, or *Take money out* — one dialog, two directions.
 *
 * - **Setting aside opens with this month's `stillToCome`**: *"Set aside $110 for November"*. One
 *   tap records the plan's amount; change the figure for a top-up.
 * - **Taking money out is the same dialog for a withdrawal**, not a minus sign typed into the
 *   first: the field is unsigned and the page sends it negative.
 * - **Recording one writes no transaction and moves no account** (ADR-0035). The dialog says so,
 *   because a household that expects its savings balance to move will think the app is broken.
 * - **The button goes quiet in flight.** Double-tapping would record two contributions; that is a
 *   courtesy, not a control, and the feature doc says so.
 */
@Component({
  selector: 'app-contribution-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    PeriodPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './contribution-dialog.component.html',
})
export class ContributionDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly goal = input.required<Goal>();
  readonly direction = input.required<Direction>();
  /** What "From" may name: open accounts in the goal's currency. */
  readonly accounts = input<readonly Account[]>([]);
  /** The account the goal is kept in. "From" is offered only when there is one. */
  readonly keptIn = input<Account | null>(null);
  /** The account this person set money aside from last, or `''`. */
  readonly defaultAccountId = input('');
  /** Today, `YYYY-MM-DD`, in the viewer's own calendar. */
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<ContributionFormValue>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    amount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    date: ['', [Validators.required]],
    note: [''],
    fromAccountId: [''],
    intoAccountId: [''],
  });

  /** "Into" (#89): taking money out, on any goal; the picker is optional. */
  protected readonly offersInto = computed(() => this.direction() === 'out');
  protected readonly into = toSignal(this.form.controls.intoAccountId.valueChanges, {
    initialValue: '',
  });
  /** The goal's own account is the default, and choosing it records nothing: it is already there. */
  protected readonly intoDefault = computed(() => {
    const kept = this.keptIn();
    return kept !== null && this.accounts().some((account) => account.id === kept.id)
      ? kept.id
      : '';
  });

  /**
   * What taking money out into another account records (#93): a transfer out of the goal's own
   * account, or the money arriving when the goal is kept in none. Null when nothing moves, where
   * the "Recorded against the goal only" note says so instead.
   */
  protected readonly intoHint = computed((): Said | null => {
    const into = this.into();
    const kept = this.keptIn();
    const named = this.accounts().find((account) => account.id === into);
    if (this.direction() !== 'out' || !named || named.id === kept?.id) {
      return null;
    }
    if (kept) {
      return { key: 'goals.withdraw.intoHint', params: { from: kept.name, account: named.name } };
    }
    return { key: 'goals.withdraw.intoDepositHint', params: { account: named.name } };
  });

  /** "From" (docs/features/money-flow.md, step 3): setting aside, on a goal kept in an account. */
  protected readonly offersFrom = computed(
    () => this.direction() === 'in' && this.keptIn() !== null,
  );
  protected readonly from = toSignal(this.form.controls.fromAccountId.valueChanges, {
    initialValue: '',
  });
  /** From the kept-in account itself: an earmark, and nothing moves. */
  protected readonly earmark = computed(() => {
    const kept = this.keptIn();
    return kept !== null && this.from() === kept.id;
  });

  /** Nothing moves: no account chosen, or the goal's own account, where the money already is. */
  protected readonly noLedger = computed(() => {
    if (this.direction() === 'in') {
      return this.from() === '';
    }
    const into = this.into();
    return into === '' || into === this.keptIn()?.id;
  });

  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly values = signal<Readonly<Record<string, unknown>>>({});
  /** Money that moves between two places: each side may already be in from the bank. */
  protected readonly bankLegs = computed(() => {
    this.values();
    if (this.noLedger()) {
      return [];
    }
    const value = this.form.getRawValue();
    const kept = this.keptIn();
    const named = (id: string) => this.accounts().find((one) => one.id === id);
    if (this.direction() === 'in') {
      if (this.earmark()) {
        return [];
      }
      return legsOf(
        leg(named(value.fromAccountId), 'out', value.amount, value.date),
        leg(kept, 'in', value.amount, value.date),
      );
    }
    const into = leg(named(value.intoAccountId), 'in', value.amount, value.date);
    return kept ? legsOf(leg(kept, 'out', value.amount, value.date), into) : legsOf(into);
  });

  protected readonly title = computed<MessageKey>(() =>
    this.direction() === 'in' ? 'goals.contribute.inTitle' : 'goals.contribute.outTitle',
  );

  protected readonly submitLabel = computed<MessageKey>(() =>
    this.busy()
      ? 'common.saving'
      : this.direction() === 'in'
        ? 'goals.contribute.inSave'
        : 'goals.contribute.outSave',
  );

  /** What is still to come this month, when there is any — the one-tap figure. */
  protected readonly stillToCome = computed(() => {
    const goal = this.goal();
    return this.direction() === 'in' && compareAmounts(goal.thisPeriod.stillToCome, '0') === 1
      ? goal.thisPeriod.stillToCome
      : null;
  });

  constructor() {
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => this.values.set(value));

    effect(() => {
      const prefill = this.stillToCome();
      this.form.reset({
        amount: prefill === null ? '' : trimAmount(prefill),
        date: this.today(),
        note: '',
        fromAccountId: this.offersFrom() ? this.defaultAccountId() : '',
        intoAccountId: this.offersInto() ? this.intoDefault() : '',
      });
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const bankMatchTokens = this.bankTokens();
    this.submitted.emit({
      ...this.form.getRawValue(),
      ...(bankMatchTokens.length > 0 ? { bankMatchTokens } : {}),
      ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}),
    });
  }
}
