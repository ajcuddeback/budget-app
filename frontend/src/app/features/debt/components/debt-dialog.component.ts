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
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { looksLikePayUrl } from '../../bills/data/bill-patch';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { CurrencyFieldComponent } from '../../../shared/components/currency-field.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors } from '../../../shared/forms/validators';
import { Account, isCard } from '../../accounts/data/account.models';
import { Bill } from '../../bills/data/bills.models';
import { DEBT_TYPES, Debt, DebtType, debtTypeKey, kindOfType } from '../data/debt.models';
import { currentPeriod } from '../../../core/period';
import { DebtFormValue, buildDebtPatch, debtFormFrom, newDebtForm } from '../data/debt-patch';
import { debtPatchChangesTerms } from '../data/debt-terms-history';

const NAME_MAX_LENGTH = 60;
const SERVICER_MAX_LENGTH = 80;

/** Unsigned: a balance and a payment are magnitudes. Mirrors `DebtRequests.AMOUNT`. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** A percentage as a statement prints it, to three places. Mirrors `DebtRequests.RATE`. */
const RATE = /^\d{1,3}(\.\d{1,3})?$/;

/** A month from 1900 on, as a month input gives it back. The server bounds the years too. */
const MONTH = /^(19\d{2}|[2-9]\d{3})-(0[1-9]|1[0-2])$/;

const monthValidator: ValidatorFn = (control) =>
  MONTH.test(String(control.value ?? '')) ? null : { fromMonth: true };

/**
 * Add a debt, or change its terms.
 *
 * Five things here are the feature's rules rather than UI taste:
 *
 * - **Every amount and the rate are `type="text"` with `inputmode="decimal"`.** A number input
 *   hands back a `number`, and `22.9` through a double has already lost what it lost (ADR-0006).
 *   The keypad still opens on a phone.
 * - **The balance comes with the date it was true.** That pair is the anchor, and a balance
 *   without its date is a figure with no provenance — which is the one thing `balanceSource`
 *   exists to prevent.
 * - **The rate can be handed back to the solver**, and only on an edit: *"change a solved field
 *   and it becomes yours — I'll re-solve around it"*, and its mirror. Releasing it sends an
 *   explicit `null`; on a debt whose rate is already solved it sends nothing at all.
 * - **A new debt must name its rate.** Solving for one needs a payment *and* a horizon, which this
 *   form does not collect; the terms editor on the detail page is where that case lives.
 * - **An account-linked debt does not choose its own currency.** The account owns that fact, as it
 *   does for a transaction, so the field goes away when an account is named.
 */
@Component({
  selector: 'app-debt-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    CurrencyFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './debt-dialog.component.html',
})
export class DebtDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly i18n = inject(I18nService);

  readonly debt = input<Debt | null>(null);
  readonly accounts = input.required<readonly Account[]>();
  /** Bills the household could name as carrying this debt's minimum. Active ones only. */
  readonly bills = input.required<readonly Bill[]>();
  /** The household's own currency, for the amount hints. */
  readonly currency = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<DebtFormValue>();
  readonly closed = output<void>();

  protected readonly types = DEBT_TYPES;
  protected readonly typeKey = debtTypeKey;

  protected readonly editing = computed(() => this.debt() !== null);
  protected readonly titleKey = computed<MessageKey>(() =>
    this.editing() ? 'debt.editTitle' : 'debt.addTitle',
  );

  /** Whether the rate was already worked out by the solver, which changes what releasing means. */
  protected readonly rateAlreadySolved = computed(() => this.debt()?.aprSource === 'SOLVED');

  /**
   * Only a card holds a debt (#176): net worth counts a card's balance in place of the debt held at
   * it, so a loan "held at" checking would drop out of net worth. A debt held elsewhere before keeps
   * its account listed, so editing it changes nothing it does not mean to.
   */
  protected readonly openAccounts = computed(() => {
    const held = this.debt()?.accountId ?? null;
    return this.accounts().filter(
      (account) => !account.archived && (isCard(account) || account.id === held),
    );
  });

  readonly form = this.fb.group({
    name: ['', [Validators.required, Validators.maxLength(NAME_MAX_LENGTH)]],
    type: ['CREDIT_CARD' as DebtType, [Validators.required]],
    servicer: ['', [Validators.maxLength(SERVICER_MAX_LENGTH)]],
    currency: [''],
    balance: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    balanceDate: ['', [Validators.required]],
    apr: ['', [Validators.required, Validators.pattern(RATE)]],
    aprSolved: [false],
    minimumPayment: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    originalBalance: ['', [Validators.pattern(AMOUNT)]],
    accountId: [''],
    billId: [''],
    payUrl: [
      '',
      [
        Validators.maxLength(2048),
        (control: AbstractControl) =>
          looksLikePayUrl(String(control.value ?? '')) ? null : { payUrl: true },
      ],
    ],
    escrowPerPayment: ['', [Validators.pattern(AMOUNT)]],
    insurancePerPayment: ['', [Validators.pattern(AMOUNT)]],
    feesPerPayment: ['', [Validators.pattern(AMOUNT)]],
    extraPerMonth: ['', [Validators.pattern(AMOUNT)]],
    originalTermMonths: ['', [Validators.pattern(/^([1-9]\d{0,1}|[1-5]\d{2}|600)$/)]],
    noRollOver: [false],
    creditLimit: ['', [Validators.pattern(AMOUNT)]],
    // "From which month?" (ADR-0056): this month unless somebody says otherwise. Required, and a
    // real month, only while a dated field has changed; see `applyFrom`.
    effectiveMonth: [currentPeriod()],
  });

  private readonly formNow = signal<DebtFormValue>(this.form.getRawValue());

  /**
   * Whether the form changes a field a debt dates — the terms, the minimum, the parts, the extra.
   * Worked out from the patch the form would send, so the question is asked exactly when the answer
   * would be sent. Never on a new debt: its first terms have no earlier month to leave alone.
   */
  protected readonly asksFromWhen = computed(() => {
    const debt = this.debt();
    return debt !== null && debtPatchChangesTerms(buildDebtPatch(debt, this.formNow()));
  });

  /** A bill is named, so what each of its payments carries can be said. */
  protected readonly billNamed = signal(false);

  /**
   * What the linked bill already pays above the minimum, once its split is confirmed. The field
   * below is only for money paid outside the bill, so a blank there is not a missing extra. Said
   * for a monthly bill only: a fortnightly one pays that much each payment, not each month.
   */
  protected readonly billExtra = computed(() => {
    const debt = this.debt();
    const payment = debt?.billPayment;
    if (
      !debt ||
      !payment ||
      !this.billNamed() ||
      payment.needsConfirming ||
      payment.partsExceedBill ||
      payment.schedule !== 'MONTHLY' ||
      !(Number(payment.extraPerPayment) > 0)
    ) {
      return null;
    }
    return {
      bill: this.i18n.formatMoney(payment.billAmount, debt.currency),
      extra: this.i18n.formatMoney(payment.extraPerPayment, debt.currency),
    };
  });

  /** The bill's three parts, in the order a statement lists them. */
  protected readonly parts: readonly {
    readonly control: 'escrowPerPayment' | 'insurancePerPayment' | 'feesPerPayment';
    readonly label: MessageKey;
  }[] = [
    { control: 'escrowPerPayment', label: 'debt.field.escrow' },
    { control: 'insurancePerPayment', label: 'debt.field.insurance' },
    { control: 'feesPerPayment', label: 'debt.field.fees' },
  ];

  /** The account the form names, if it is one of the household's. */
  private readonly namedAccount = computed(() => {
    const id = this.formNow().accountId;
    return id === '' ? null : (this.accounts().find((account) => account.id === id) ?? null);
  });

  /** A revolving type held at a card: its limit is the card's, entered once, on the card (#64). */
  protected readonly limitFromCard = computed(() => {
    const account = this.namedAccount();
    return kindOfType(this.formNow().type) === 'CREDIT_CARD' && account !== null && isCard(account);
  });

  /** A revolving type with no card behind it: a line of credit's limit lives on the debt. */
  protected readonly limitOffered = computed(
    () => kindOfType(this.formNow().type) === 'CREDIT_CARD' && !this.limitFromCard(),
  );

  private readonly releasing = signal(false);
  /** Whether the rate field is in the "let the solver have it" state. */
  protected readonly rateReleased = this.releasing.asReadonly();

  private readonly linked = signal(false);
  /** Whether an account has been named, which takes the currency choice away. */
  protected readonly accountLinked = this.linked.asReadonly();

  constructor() {
    this.form.controls.aprSolved.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((solved) => this.applyRelease(solved));

    this.form.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.formNow.set(this.form.getRawValue()));

    this.form.controls.accountId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((accountId) => this.applyAccount(accountId));

    this.form.controls.billId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((billId) => this.billNamed.set(billId !== ''));

    effect(() => {
      const debt = this.debt();
      const value = debt === null ? newDebtForm() : debtFormFrom(debt);
      this.form.reset(value, { emitEvent: false });
      this.applyRelease(value.aprSolved);
      this.applyAccount(value.accountId);
      this.billNamed.set(value.billId !== '');
      this.form.controls.effectiveMonth.setValue(currentPeriod(), { emitEvent: false });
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
    // Trimmed before it is validated, so a name of nothing but spaces fails here and says which
    // field it was — the server refuses a blank name with `400 validation-failed`, and finding
    // that out from a round trip is a worse way to learn it.
    const name = this.form.controls.name;
    name.setValue(name.value.trim(), { emitEvent: false });
    name.updateValueAndValidity({ emitEvent: false });

    if (!this.limitOffered()) {
      // Not offered, so not judged: a figure left in a field the person cannot see is not theirs.
      this.form.controls.creditLimit.setValue('', { emitEvent: false });
      this.form.controls.creditLimit.updateValueAndValidity({ emitEvent: false });
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value: DebtFormValue = this.form.getRawValue();
    this.submitted.emit(this.limitOffered() ? value : { ...value, creditLimit: undefined });
  }

  /**
   * Releasing the rate.
   *
   * On an edit, ticking the box empties the field and stops requiring it — the solver is about to
   * own it. Creating a debt cannot release it at all, so the box is not offered there and this
   * never runs with an empty field required.
   */
  private applyRelease(solved: boolean): void {
    this.releasing.set(solved);
    const apr = this.form.controls.apr;
    if (solved) {
      apr.setValidators([]);
      apr.setValue('', { emitEvent: false });
    } else {
      apr.setValidators([Validators.required, Validators.pattern(RATE)]);
    }
    apr.updateValueAndValidity({ emitEvent: false });
  }

  /** The month is required, and a real one, only while the question is on screen. */
  private applyFrom(asked: boolean): void {
    const control = this.form.controls.effectiveMonth;
    control.setValidators(asked ? [Validators.required, monthValidator] : []);
    control.updateValueAndValidity({ emitEvent: false });
  }

  /** Naming an account hands it the currency: the account owns that fact, not the debt. */
  private applyAccount(accountId: string): void {
    const named = accountId !== '';
    this.linked.set(named);
    if (named) {
      this.form.controls.currency.setValue('', { emitEvent: false });
    }
  }
}
