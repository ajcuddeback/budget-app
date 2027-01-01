import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import { RouterLink } from '@angular/router';
import {
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { TermsHistoryComponent } from '../../../shared/components/terms-history.component';
import { TermsHistoryRow } from '../../../shared/terms-history';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { pickableCategories } from '../../categories/data/category-tree';
import { Category } from '../../categories/data/category.models';
import { Account, isCard } from '../../accounts/data/account.models';
import { DEBT_TYPES, Debt, debtTypeKey } from '../../debt/data/debt.models';
import {
  BillDebtFormValue,
  BillFormValue,
  buildBillPatch,
  firstDateIsStart,
  looksLikePayUrl,
  saveUpAllowed,
} from '../data/bill-patch';
import { billPatchChangesAmount } from '../data/bill-terms';
import { Bill, BillDraft } from '../data/bills.models';
import { StatementNameDraft, StatementNamesService, sameNames } from '../data/statement-names';
import { StatementNamesFieldComponent } from './statement-names-field.component';
import {
  applyScheduleKind,
  buildScheduleGroup,
  resetScheduleGroup,
  scheduleValueOf,
} from '../data/schedule-form';
import { ScheduleKind, weekdayOf } from '../data/schedule.models';
import { ScheduleFieldsComponent } from './schedule-fields.component';
import { trimAmount } from '../../../core/money';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';

const NAME_MAX_LENGTH = 80;

/** Unsigned: a bill is money leaving, and the direction is the table, not the sign. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** A pay address the server could accept; it has the last word. */
const payUrlValidator: ValidatorFn = (control) =>
  looksLikePayUrl(String(control.value ?? '')) ? null : { payUrl: true };

/** A date from 1900 on, as a date input gives it back. The server bounds the years too. */
const DATE = /^(19\d{2}|[2-9]\d{3})-\d{2}-\d{2}$/;

const fromDateValidator: ValidatorFn = (control) =>
  DATE.test(String(control.value ?? '')) ? null : { fromDate: true };

/**
 * "Ends on" is never before the bill starts (#85): its start date, or a fortnightly bill's first
 * payment. ISO dates compare as text. The server checks too, and names the field.
 */
const endAfterStartValidator: ValidatorFn = (control) => {
  const end = String(control.value ?? '');
  const group = control.parent;
  if (end === '' || group === null) {
    return null;
  }
  const kind = String(group.get('schedule.kind')?.value ?? '');
  const start = String(
    (firstDateIsStart(kind as ScheduleKind)
      ? group.get('schedule.anchorDate')
      : group.get('startDate')
    )?.value ?? '',
  );
  return start !== '' && end < start ? { endBeforeStart: true } : null;
};

/** The device's own today, `YYYY-MM-DD`: "from today" is a calendar question. */
function localToday(now: Date = new Date()): string {
  return `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
}

/** A percentage as a statement prints it, as the debt form takes it. */
const RATE = /^\d{1,3}(\.\d{1,3})?$/;

/**
 * Set a bill up, or change your mind about one.
 *
 * Three things here are the feature's rules rather than UI taste:
 *
 * - **The amount is `type="text"` with `inputmode="decimal"`.** A number input hands back a
 *   `number`, and an amount that has been through a double has already lost whatever it lost
 *   (ADR-0006). The keypad still opens on a phone.
 * - **Changing the schedule's kind clears the parameters that stopped applying**, because the
 *   server refuses a parameter a kind has no use for rather than ignoring it.
 * - **A tolerance appears only when the amount varies**, and the two are sent together or not at
 *   all: "about £120, give or take £22" is one fact, and half of it means nothing.
 */
@Component({
  selector: 'app-bill-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    ScheduleFieldsComponent,
    RouterLink,
    TermsHistoryComponent,
    StatementNamesFieldComponent,
    MoneyPipe,
    DateOnlyPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './bill-dialog.component.html',
  // "Save up for it" is a fieldset for its legend, not a box: no browser border (#212).
  styles: ['.save-up { border: 0; padding: 0; margin: 0; min-width: 0; }'],
})
export class BillDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly statementNamesService = inject(StatementNamesService);

  readonly bill = input<Bill | null>(null);
  /** #98: what "Looks like a bill → Add it" fills a new bill with. */
  readonly draft = input<BillDraft | null>(null);
  readonly categories = input.required<readonly Category[]>();
  /** Open accounts in the household's currency: what "Paid from" may newly name. */
  readonly accounts = input<readonly Account[]>([]);
  readonly currency = input.required<string>();
  /** The household's debts, for "Link an existing debt". */
  readonly debts = input<readonly Debt[]>([]);
  /** `YYYY-MM-DD`, the device's own: a created debt's balance is as of today unless changed. */
  readonly today = input('');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /**
   * The bill's amount history, newest first and already in words, or `null` when there is none to
   * show: a new bill, or a server a release behind (ADR-0056). Only an edit lists it.
   */
  readonly terms = input<readonly TermsHistoryRow[] | null>(null);

  /**
   * #163: the statement names a new bill starts with ("Looks like a bill" fills in what its link
   * will save). An edit reads the bill's own.
   */
  readonly statementDraft = input<readonly StatementNameDraft[] | null>(null);

  /**
   * Whether the server offers "Save up for it" (#212): `saveUpOffered` on the bills list. Off, the
   * switch is not shown and the form sends exactly what it sent before.
   */
  readonly saveUpOffered = input(false);

  readonly submitted = output<BillFormValue>();
  readonly closed = output<void>();
  /** The id of the history row somebody asked to remove; the page confirms and removes it. */
  readonly termsRemoved = output<string>();

  protected readonly editing = computed(() => this.bill() !== null);
  protected readonly titleKey = computed<MessageKey>(() =>
    this.editing() ? 'bills.editTitle' : 'bills.addTitle',
  );
  protected readonly choosableCategories = computed(() => pickableCategories(this.categories()));
  /** The bill's own account when it is archived: still named, so keeping it changes nothing. */
  protected readonly archivedPaidFrom = computed(() => {
    const bill = this.bill();
    return bill?.paidFromAccountId && bill.paidFromAccountArchived
      ? { id: bill.paidFromAccountId, name: bill.paidFromAccountName ?? '' }
      : null;
  });

  readonly form = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(NAME_MAX_LENGTH)]],
    expectedAmount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    categoryId: [''],
    amountVaries: [false],
    tolerance: [''],
    schedule: buildScheduleGroup(this.fb),
    startDate: [''],
    // "Ends on" (#85): the last day it falls due. Empty, it goes on.
    endDate: ['', [endAfterStartValidator]],
    paidFromAccountId: [''],
    payUrl: ['', [Validators.maxLength(2048), payUrlValidator]],
    // "From when?" (ADR-0056): required, and a real date, only while a dated field has changed.
    effectiveFrom: [''],
    // "Save up for it" (#212): the account is required only while the switch is on.
    saveUp: this.fb.group({
      on: [false],
      accountId: [''],
      alreadySaved: ['', [Validators.pattern(AMOUNT)]],
    }),
    debt: this.fb.group({
      mode: this.fb.control<BillDebtFormValue['mode']>('none'),
      debtId: [''],
      name: ['', [Validators.maxLength(NAME_MAX_LENGTH)]],
      type: [''],
      balance: [''],
      balanceDate: [''],
      apr: [''],
    }),
  });

  private readonly formNow = signal<BillFormValue>(this.form.getRawValue());

  /** "How it shows on your statement" (#163): what the form shows, and what was there before. */
  protected readonly statementNames = signal<StatementNameDraft[]>([]);
  private readonly statementNamesBefore = signal<StatementNameDraft[] | null>(null);

  /**
   * Whether the form changes a field a bill dates — the amount, or whether and by how much it
   * varies. Worked out from the patch the form would send, so the question is asked exactly when
   * its answer would be sent. Never on a new bill, whose first amount has no earlier date to keep.
   */
  protected readonly asksFromWhen = computed(() => {
    const bill = this.bill();
    return bill !== null && billPatchChangesAmount(buildBillPatch(bill, this.formNow()));
  });

  /** The history is worth a section once there is more than the starting amount to say. */
  protected readonly showsHistory = computed(() => (this.terms()?.length ?? 0) > 1);

  /** Debts a bill may newly pay off: not paid off, not a card's ledger, and not paid by a bill. */
  protected readonly linkableDebts = computed(() =>
    this.debts().filter(
      (debt) =>
        debt.billId === null &&
        debt.paidOffAt === null &&
        !debt.balanceFromAccount &&
        !debt.archived,
    ),
  );
  /** Where a bill may save up (D5): the household's open accounts, never a card. */
  protected readonly savingsAccounts = computed(() =>
    this.accounts().filter((account) => !isCard(account)),
  );
  private readonly saveUpOnNow = signal(false);
  private readonly anchorNow = signal('');
  /**
   * The switch is shown when the server offers it, the schedule allows it (D3) and the bill pays
   * off no debt (D4). A bill already saving up shows it whatever the server says, so it can be off.
   */
  protected readonly offersSaveUp = computed(
    () =>
      (this.saveUpOffered() || this.bill()?.saveUp?.open === true) &&
      saveUpAllowed(this.kindNow(), this.anchorNow()) &&
      !this.bill()?.debtId &&
      this.debtMode() === 'none',
  );
  protected readonly savingUp = computed(() => this.offersSaveUp() && this.saveUpOnNow());
  /** The bill's own figures while it saves up and the switch stays on: "$100 a month until Jun 15". */
  protected readonly saveUpPlan = computed(() => {
    const own = this.bill()?.saveUp;
    return own?.open && this.savingUp() ? own : null;
  });
  /** Switched off while saving: "$300 stays in Savings." */
  protected readonly saveUpStays = computed(() => {
    const own = this.bill()?.saveUp;
    return own?.open && !this.savingUp() ? own : null;
  });
  protected readonly debtTypes = DEBT_TYPES;
  protected readonly debtTypeKey = debtTypeKey;
  private readonly debtModeNow = signal<BillDebtFormValue['mode']>('none');
  protected readonly debtMode = this.debtModeNow.asReadonly();

  /** Whether the tolerance field is on screen. Kept in step by {@link applyVaries}. */
  private readonly variesNow = signal(false);
  protected readonly varies = this.variesNow.asReadonly();

  private readonly kindNow = signal<ScheduleKind>('MONTHLY');
  /**
   * A fortnightly bill starts on its first payment, one every few months on its first due date,
   * and a one-time one on its date.
   */
  protected readonly showsStartDate = computed(
    () => !firstDateIsStart(this.kindNow()) && this.kindNow() !== 'ONE_TIME',
  );
  /** A one-time item's date is its end too, so only a repeating bill asks when it stops. */
  protected readonly showsEndDate = computed(() => this.kindNow() !== 'ONE_TIME');

  constructor() {
    // The kind is the one control that decides which other controls exist. Subscribed before the
    // form is first filled, so an edit of a weekly bill arrives with its weekday required.
    this.form.controls.schedule.controls.kind.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((kind) => {
        applyScheduleKind(this.form.controls.schedule, kind);
        this.kindNow.set(kind);
      });

    // The first payment is a date, so it already says which weekday the bill falls on. Only when
    // the person picks one: filling the form for an edit must not change a stored schedule.
    const schedule = this.form.controls.schedule.controls;
    schedule.anchorDate.valueChanges.pipe(takeUntilDestroyed()).subscribe((date) => {
      const weekday = weekdayOf(date);
      if (weekday !== null && schedule.anchorDate.dirty && schedule.kind.value === 'FORTNIGHTLY') {
        schedule.dayOfWeek.setValue(weekday);
      }
    });

    this.form.controls.amountVaries.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((varies) => this.applyVaries(varies));

    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      // The end is checked against a start that may just have moved, and said at once: the
      // person moved the other field, so waiting for them to touch this one would hide it.
      const end = this.form.controls.endDate;
      end.updateValueAndValidity({ emitEvent: false });
      if (end.hasError('endBeforeStart')) {
        end.markAsTouched();
      }
      this.formNow.set(this.form.getRawValue());
    });

    this.form.controls.debt.controls.mode.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((mode) => this.applyDebtMode(mode));

    this.form.controls.saveUp.controls.on.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((on) => this.saveUpOnNow.set(on));
    schedule.anchorDate.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((date) => this.anchorNow.set(date));
    effect(() => {
      const required = this.savingUp();
      const account = this.form.controls.saveUp.controls.accountId;
      untracked(() => {
        account.setValidators(required ? [Validators.required] : []);
        account.updateValueAndValidity({ emitEvent: false });
      });
    });

    // The statement names follow the bill being edited, read once per bill (#163).
    effect(() => {
      const bill = this.bill();
      untracked(() => void this.loadStatementNames(bill));
    });

    effect(() => {
      const bill = this.bill();
      const draft = bill ? null : this.draft();
      const varies = bill?.amountVaries ?? draft?.amountVaries ?? false;
      this.form.reset(
        {
          name: bill?.name ?? draft?.name ?? '',
          expectedAmount: bill
            ? trimAmount(bill.expectedAmount)
            : draft
              ? trimAmount(draft.expectedAmount)
              : '',
          categoryId: bill?.categoryId ?? draft?.categoryId ?? '',
          amountVaries: varies,
          tolerance: bill?.tolerance
            ? trimAmount(bill.tolerance)
            : draft?.tolerance
              ? trimAmount(draft.tolerance)
              : '',
          startDate: bill?.startDate ?? '',
          endDate: bill?.endDate ?? '',
          paidFromAccountId: bill?.paidFromAccountId ?? draft?.paidFromAccountId ?? '',
          payUrl: bill?.payUrl ?? '',
          effectiveFrom: untracked(this.today) || localToday(),
        },
        { emitEvent: false },
      );
      const schedule = bill?.schedule ?? draft?.schedule ?? null;
      resetScheduleGroup(this.form.controls.schedule, scheduleValueOf(schedule));
      this.kindNow.set(schedule?.kind ?? 'MONTHLY');
      this.applyVaries(varies);
      this.form.controls.debt.reset(
        {
          mode: 'none',
          debtId: '',
          name: '',
          type: '',
          balance: '',
          balanceDate: untracked(this.today),
          apr: '',
        },
        { emitEvent: false },
      );
      this.applyDebtMode('none');
      const saving = bill?.saveUp?.open === true;
      this.form.controls.saveUp.reset(
        { on: saving, accountId: saving ? (bill?.saveUp?.accountId ?? '') : '', alreadySaved: '' },
        { emitEvent: false },
      );
      this.saveUpOnNow.set(saving);
      this.anchorNow.set(this.form.controls.schedule.controls.anchorDate.value);
      this.formNow.set(this.form.getRawValue());
    });

    effect(() => this.applyFrom(this.asksFromWhen()));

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
    const names = this.statementNames()
      .map((one) => ({ ...one, matchText: one.matchText.trim() }))
      .filter((one) => one.matchText !== '');
    const before = this.statementNamesBefore();
    const { saveUp, ...value } = this.form.getRawValue();
    this.submitted.emit({
      ...value,
      // Only when the switch could be shown: a server that does not offer it is sent nothing new.
      ...(this.offersSaveUp() || this.bill()?.saveUp?.open
        ? { saveUp: { ...saveUp, on: this.savingUp() } }
        : {}),
      // Null when unchanged, or when the bill's own could not be read: nothing is sent then.
      statementNames: before === null || sameNames(before, names) ? null : names,
    });
  }

  /** The bill's names for an edit, or what a new bill starts with. */
  private async loadStatementNames(bill: Bill | null): Promise<void> {
    if (bill === null) {
      const draft = [...(this.statementDraft() ?? [])];
      this.statementNames.set(draft);
      this.statementNamesBefore.set(draft);
      return;
    }
    this.statementNamesBefore.set(null);
    try {
      const found = await firstValueFrom(this.statementNamesService.list(bill.id));
      const drafts = found.names.map((one) => ({
        matchText: one.matchText,
        matchKind: one.matchKind,
        accountId: one.accountId,
      }));
      this.statementNames.set(drafts);
      this.statementNamesBefore.set(drafts);
    } catch {
      // An older server, or a failed read: the section stays empty and nothing is sent.
      this.statementNames.set([]);
    }
  }

  protected toggleDebt(event: Event): void {
    const on = (event.target as HTMLInputElement).checked;
    const debt = this.form.controls.debt.controls;
    if (on && debt.name.value === '') {
      // Prefilled from the bill: the name, editable. The minimum is the bill's amount.
      debt.name.setValue(this.form.controls.name.value);
    }
    debt.mode.setValue(on ? 'create' : 'none');
  }

  /**
   * Requires the fields the chosen way needs: a debt to link, or the type, balance, date and rate
   * of one to create. The minimum, currency and payment day come from the bill itself.
   */
  private applyDebtMode(mode: BillDebtFormValue['mode']): void {
    this.debtModeNow.set(mode);
    const debt = this.form.controls.debt.controls;
    const required = (on: boolean, more: ValidatorFn[] = []) =>
      on ? [Validators.required, ...more] : [];
    debt.debtId.setValidators(required(mode === 'link'));
    debt.type.setValidators(required(mode === 'create'));
    debt.balance.setValidators(required(mode === 'create', [Validators.pattern(AMOUNT)]));
    debt.balanceDate.setValidators(required(mode === 'create'));
    debt.apr.setValidators(required(mode === 'create', [Validators.pattern(RATE)]));
    for (const control of Object.values(debt)) {
      control.updateValueAndValidity({ emitEvent: false });
    }
  }

  /** The date is required, and a real one, only while the question is on screen. */
  private applyFrom(asked: boolean): void {
    const control = this.form.controls.effectiveFrom;
    control.setValidators(asked ? [Validators.required, fromDateValidator] : []);
    control.updateValueAndValidity({ emitEvent: false });
  }

  /** A tolerance is required exactly when the amount varies, and cleared when it does not. */
  private applyVaries(varies: boolean): void {
    this.variesNow.set(varies);
    const tolerance = this.form.controls.tolerance;
    if (varies) {
      tolerance.setValidators([Validators.required, Validators.pattern(AMOUNT)]);
    } else {
      tolerance.setValidators([]);
      tolerance.setValue('', { emitEvent: false });
    }
    tolerance.updateValueAndValidity({ emitEvent: false });
  }
}
