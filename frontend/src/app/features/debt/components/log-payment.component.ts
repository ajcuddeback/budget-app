import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { debounceTime } from 'rxjs/operators';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { addAmounts, isAmount, trimAmount } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { Debt, PaymentPreview, PreviewPaymentRequest } from '../data/debt.models';
import { PaymentFormValue } from '../data/debt-patch';
import { chosenExtra, defaultExtraPart } from '../data/planned-extra';
import { PlannedExtra } from '../data/planned-extra.models';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

/** Unsigned: a payment is a magnitude. Mirrors `DebtRequests.AMOUNT`. */
const AMOUNT = /^\d{1,15}(\.\d{1,4})?$/;

/** A date the form can carry: what `<input type="date">` gives, `YYYY-MM-DD`. */
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** The one-tap alternative the designs offer beside what is scheduled. */
const EXTRA_STEP = '50';

/**
 * How long typing settles before the split is asked for.
 *
 * Long enough that "445" does not fire four requests, short enough that the figure appears while
 * somebody is still looking at the field. The one-tap amounts skip it entirely: nobody is typing,
 * so there is nothing to wait for.
 */
const PREVIEW_SETTLES_AFTER_MS = 350;

/**
 * Log a payment by hand — the slice-10 path.
 *
 * Four things here are the feature's rules rather than UI taste:
 *
 * - **Prefilled with what is scheduled**, which is the plan's allocation for this debt, with
 *   `+$50` and `Other` beside it. The prefill is a convenience the household confirms, never an
 *   assertion the app makes on their behalf — the figure they submit is the figure they say they
 *   paid.
 * - **"Paid from" is not a transaction**, and it is not the account the debt is held at. It
 *   records where the money left, which is where a matching charge will be looked for in slice 16.
 *   Nothing is written to that account and no ledger row is created (ADR-0035).
 * - **The split is not computed here.** The interest and the principal are worked out by the
 *   server under the rate in force and come back on the response; a second implementation of
 *   `balance × apr ÷ 1200` in the browser would be the one place the two could disagree, and this
 *   feature's whole argument is that a few cents compounded become a whole month. The sheet says
 *   what will happen, and the page reports the server's own split the moment it is recorded.
 * - **Double-submit is a real bug when money is involved**, so the button goes quiet in flight.
 *
 * It is also the **Pay extra** form (#68): `mode="extra"` titles it *"Pay extra on Visa"*, leaves
 * the amount empty and — when the debt has an unpaid planned extra in the payment's month — links
 * the payment to it by default. A plain payment offers the same link and leaves it off, because a
 * regular payment is not the planned money. The link (`plannedExtraId`, `plannedExtraPart`) is sent
 * only when it is on (ADR-0057).
 */
@Component({
  selector: 'app-log-payment',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    PeriodPipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './log-payment.component.html',
  styles: `
    /* Kept in the flow even while empty: a live region has to exist before its text changes, or
       the first answer is announced to nobody. */
    .preview:empty {
      margin: 0;
    }

    .preview {
      margin: 0;
      font-variant-numeric: tabular-nums;
      /* 600, not a var: there is no weight token (design/README.md), and a CSS variable that does
         not exist fails silently to the inherited value. */
      font-weight: 600;
    }
  `,
})
export class LogPaymentComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly debt = input.required<Debt>();
  /** `extra` is *Pay extra on {name}*: the same payment, framed as money on top of the plan. */
  readonly mode = input<'log' | 'extra'>('log');
  /**
   * The household's planned extras from this month on. Which one a payment could count toward
   * depends on the date it carries, so the sheet picks from them as the date moves.
   */
  readonly plannedExtras = input<readonly PlannedExtra[]>([]);
  readonly accounts = input.required<readonly Account[]>();
  /** Today, `YYYY-MM-DD`, in the viewer's own calendar — a date is a calendar question. */
  readonly today = input.required<string>();
  readonly busy = input(false);
  /** The planned extra whose *I've paid it* opened this (#186); the month's first when null. */
  readonly pickedExtraId = input<string | null>(null);
  readonly error = input<ApiError | null>(null);

  /**
   * What the server says this amount would record — the split and the resulting balance.
   *
   * `null` while nothing has been asked, or when the answer did not arrive. **Never computed
   * here**: a second implementation of `balance × apr ÷ 1200` in the browser is the one place it
   * could drift from the figure that actually gets stored.
   */
  readonly preview = input<PaymentPreview | null>(null);

  /** The preview was refused or failed. The sheet still records payments — it is a convenience. */
  readonly previewUnavailable = input(false);

  readonly submitted = output<PaymentFormValue>();

  /**
   * An amount worth asking the server about, with the date the payment will carry — or an
   * `amount` of `''` for one it cannot answer yet. The date matters: interest is charged once per
   * debt per month (ADR-0043), so whether this payment carries a month's interest is a question
   * about its own month, not this one.
   */
  readonly previewAsked = output<PreviewPaymentRequest>();

  readonly closed = output<void>();

  readonly form = this.fb.group({
    paidDate: ['', [Validators.required]],
    amount: ['', [Validators.required, Validators.pattern(AMOUNT)]],
    paidFromAccountId: [''],
    transactionId: [''],
    /** Take it out of the paid-from account (#88). Ticked whenever an account is chosen. */
    recordTransaction: [true],
    note: [''],
    /** Counts toward the planned extra, when the sheet offers one. */
    linked: [false],
    /** How much of the payment counts toward it, as typed. */
    plannedExtraPart: ['', [positiveAmount, aboveZero]],
    /** Which of the bill's dates this pays, when its month has more than one (#176). */
    billDueDate: [''],
    /** "This is another payment", when the debt's bill already paid it down that month (#176). */
    anotherPayment: [false],
  });

  /** The month the payment will carry, `YYYY-MM`: which planned extra it could count toward. */
  private readonly paidDate = signal('');
  private readonly amountTyped = signal('');

  /** The unpaid planned extra in the payment's month, or `null`: the picked one when open. */
  protected readonly extra = computed<PlannedExtra | null>(() =>
    chosenExtra(
      this.plannedExtras(),
      this.debt().id,
      this.paidDate().slice(0, 7),
      this.pickedExtraId(),
    ),
  );

  protected readonly linked = signal(false);

  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly paidFromId = signal('');
  private readonly linkedTransactionId = signal('');

  /**
   * "Take it out of {account}" (#88): offered with a paid-from account, and not when the payment
   * is linked to a transaction that already exists, which the server would refuse.
   */
  protected readonly offersTakeFrom = computed(
    () => this.paidFromId() !== '' && this.linkedTransactionId() === '',
  );

  private readonly takeFromTicked = signal(true);

  /** A payment from an account that is not already tied to a transaction can use the bank's. */
  protected readonly bankLegs = computed(() => {
    if (this.linkedTransactionId() !== '') {
      return [];
    }
    const account = this.openAccounts().find((one) => one.id === this.paidFromId());
    return legsOf(leg(account, 'out', this.amountTyped(), this.paidDate()));
  });

  /**
   * The debt's bill dates this payment would answer (#176): only a payment that moves money does,
   * by recording its row or using the bank's, and the server's preview says which are still due.
   */
  protected readonly billDates = computed<readonly string[]>(() => {
    const movesMoney =
      this.bankTokens().length > 0 || (this.offersTakeFrom() && this.takeFromTicked());
    return movesMoney ? (this.preview()?.billDatesDue ?? []) : [];
  });

  /**
   * The bill dates still open near a payment typed by hand when two or more are (0.8.3): its bill
   * date is decided once, as it is logged, so the sheet asks which rather than letting the server
   * guess. Not asked of a planned extra, which never pays a bill date.
   */
  protected readonly datesNear = computed<readonly string[]>(() => {
    const linkedToExtra = this.linked() && this.extra() !== null;
    return linkedToExtra || this.linkedTransactionId() !== ''
      ? []
      : (this.preview()?.billDatesNear ?? []);
  });

  /** The dates the sheet asks between: the month's still due, else the open ones near it. */
  protected readonly askedDates = computed<readonly string[]>(() =>
    this.billDates().length > 1 ? this.billDates() : this.datesNear(),
  );

  /**
   * What the debt's bill already recorded in the payment's month (#176), when this payment is
   * typed by hand: not linked to the planned extra, and not the bank's row. Logging it anyway
   * would pay the debt down twice, so the sheet says so and asks the person to confirm.
   */
  protected readonly paidByItsBill = computed(() => {
    const linkedToExtra = this.linked() && this.extra() !== null;
    if (linkedToExtra || this.bankTokens().length > 0 || this.linkedTransactionId() !== '') {
      return null;
    }
    return this.preview()?.paidByItsBill ?? null;
  });

  /**
   * "Is this the {date} payment?" (#176): asked of a payment typed by hand on a debt with a bill,
   * dated near none of its dates, so the claim is the person's and never a guess. Not asked of a
   * planned extra, which never pays a bill date.
   */
  protected readonly possibleDue = computed(() => {
    const linkedToExtra = this.linked() && this.extra() !== null;
    return linkedToExtra || this.linkedTransactionId() !== ''
      ? null
      : (this.preview()?.possibleDueDate ?? null);
  });
  /** Yes, No (it's extra), or not answered; asked again when the date it asks about changes. */
  protected readonly isThatPayment = linkedSignal<string | null, boolean | null>({
    source: () => this.possibleDue(),
    computation: () => null,
  });

  /** The person pressed Record without saying this is another payment. */
  protected readonly anotherPaymentMissing = signal(false);

  /** The "nothing is recorded" hint would be untrue beside a ticked "Take it out of". */
  protected readonly showsNothingRecorded = computed(
    () => this.bankTokens().length === 0 && !(this.offersTakeFrom() && this.takeFromTicked()),
  );

  protected readonly paidFromName = computed(
    () => this.openAccounts().find((account) => account.id === this.paidFromId())?.name ?? '',
  );

  /** Which planned extra the link was last settled for, so a change of date settles it once. */
  private offeredId: string | null = null;

  /** *"Pay extra on Visa"* or *"Log a payment to Visa"*. */
  protected readonly extraMode = computed(() => this.mode() === 'extra');

  /**
   * What the plan says this debt is paying, which is what the sheet opens with.
   *
   * Trimmed of trailing zeros for the field — the same figure, written the way somebody about to
   * edit it would write it. `445.0000` in a text box reads as a glitch.
   */
  protected readonly scheduled = computed(() =>
    trimAmount(this.debt().payment ?? this.debt().minimumPayment),
  );

  /**
   * The scheduled figure plus £50 — the designs' one-tap alternative.
   *
   * Exact `bigint` addition (`core/money.ts`), trimmed for the field the way the prefill is: the
   * button offers £495.00 and the field should then hold `495`, not `495.0000`. It fills a form
   * field rather than being sent anywhere — what reaches the server is the figure the household
   * submitted as their own.
   *
   * **Offered on the plan's first rung only.** The plan already sends every pound beyond the
   * minimums to rung 1, and an extra logged against any other debt is counted as paid this month
   * (ADR-0043), so it comes out of what rung 1 would have had: on a cheaper debt it makes the plan
   * dearer. The household can still type any amount; the app just does not suggest that one.
   */
  protected readonly withExtra = computed(() => {
    if (this.debt().rung !== 1) {
      return null;
    }
    const more = addAmounts([this.scheduled(), EXTRA_STEP]);
    return more === null ? null : trimAmount(more);
  });

  protected readonly openAccounts = computed(() =>
    this.accounts().filter((account) => !account.archived),
  );

  /** The last question asked, so setting a field does not ask the same one twice. */
  private asked = '';

  constructor() {
    this.form.controls.amount.valueChanges
      .pipe(debounceTime(PREVIEW_SETTLES_AFTER_MS), takeUntilDestroyed())
      .subscribe((amount) => this.ask(amount));
    // The part follows the payment until the household sets it themselves.
    this.form.controls.amount.valueChanges.pipe(takeUntilDestroyed()).subscribe((amount) => {
      this.amountTyped.set(amount);
      this.followAmount();
    });
    // A different date can be a different month, and so a different answer. Asked at once: a
    // date is picked, not typed.
    this.form.controls.paidDate.valueChanges.pipe(takeUntilDestroyed()).subscribe((date) => {
      this.paidDate.set(date);
      this.ask(this.form.controls.amount.value);
    });
    this.form.controls.paidFromAccountId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((id) => this.paidFromId.set(id));
    this.form.controls.recordTransaction.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((on) => this.takeFromTicked.set(on));
    this.form.controls.transactionId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((id) => this.linkedTransactionId.set(id));
    this.form.controls.linked.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((on) => this.linked.set(on));

    effect(() => {
      const scheduled = this.mode() === 'extra' ? '' : this.scheduled();
      this.form.reset(
        {
          paidDate: this.today(),
          amount: scheduled,
          paidFromAccountId: '',
          transactionId: '',
          recordTransaction: true,
          note: '',
          linked: false,
          plannedExtraPart: '',
          anotherPayment: false,
        },
        { emitEvent: false },
      );
      this.anotherPaymentMissing.set(false);
      this.offeredId = null;
      this.paidFromId.set('');
      this.takeFromTicked.set(true);
      this.linkedTransactionId.set('');
      this.paidDate.set(this.today());
      this.amountTyped.set(scheduled);
      this.linked.set(false);
      // The sheet opens with a figure in it, so it opens with a question about that figure.
      this.asked = '';
      this.ask(scheduled);
    });

    // A planned extra appearing for the payment's month (the sheet opening, or the date moving):
    // Pay extra links it by default and a plain payment offers the link without taking it. One
    // that goes away takes the link with it.
    effect(() => {
      this.scheduled();
      const offered = this.extra();
      const id = offered?.id ?? null;
      if (id === this.offeredId) {
        return;
      }
      this.offeredId = id;
      const on = id !== null && this.mode() === 'extra';
      this.form.controls.linked.setValue(on, { emitEvent: false });
      this.linked.set(on);
      this.form.controls.plannedExtraPart.reset('', { emitEvent: false });
      // Pay extra never starts from the regular payment: it starts from what is left of the
      // planned extra, or blank. Only while the household has not typed an amount.
      const amount = this.form.controls.amount;
      if (this.mode() === 'extra' && !amount.dirty) {
        const left = offered === null ? '' : trimAmount(offered.remaining);
        amount.setValue(left, { emitEvent: false });
        this.amountTyped.set(left);
        this.ask(left);
      }
      this.followAmount();
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  /** The part is pre-filled with what is left of the planned extra, capped at the payment. */
  private followAmount(): void {
    const offered = this.extra();
    const part = this.form.controls.plannedExtraPart;
    if (offered === null || part.dirty) {
      return;
    }
    part.setValue(defaultExtraPart(offered.remaining, this.amountTyped()), { emitEvent: false });
  }

  /** One tap: what is scheduled, or that plus £50. Neither is submitted on its own. */
  protected use(amount: string | null): void {
    if (amount !== null) {
      this.form.controls.amount.setValue(amount, { emitEvent: false });
      this.form.controls.amount.markAsDirty();
      // Immediately: nobody is typing, so there is nothing to wait to settle.
      this.amountTyped.set(amount);
      this.ask(amount);
    }
  }

  /**
   * Asks what this amount would record.
   *
   * A figure the field cannot yet carry — empty, or a half-typed `4.` — asks nothing and shows
   * nothing, rather than sending a request the server would refuse and the sheet would report as
   * a failure.
   */
  private ask(amount: string): void {
    const figure = isAmount(amount.trim()) ? amount.trim() : '';
    const date = this.form.controls.paidDate.value;
    const request: PreviewPaymentRequest =
      figure !== '' && ISO_DATE.test(date)
        ? { amount: figure, paidDate: date }
        : { amount: figure };
    const key = `${request.amount}|${request.paidDate ?? ''}`;
    if (key === this.asked) {
      return;
    }
    this.asked = key;
    this.previewAsked.emit(request);
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { linked, plannedExtraPart, recordTransaction, billDueDate, anotherPayment, ...rest } =
      this.form.getRawValue();
    const alreadyPaid = this.paidByItsBill() !== null;
    if (alreadyPaid && !anotherPayment) {
      this.anotherPaymentMissing.set(true);
      return;
    }
    this.anotherPaymentMissing.set(false);
    const [bankMatchToken] = this.bankTokens();
    const value: PaymentFormValue = bankMatchToken
      ? { ...rest, bankMatchToken }
      : this.offersTakeFrom()
        ? { ...rest, recordTransaction }
        : rest;
    if (this.askedDates().length > 1 && billDueDate !== '') {
      value.billDueDate = billDueDate;
    }
    const possible = this.possibleDue();
    if (possible !== null && this.isThatPayment() === true) {
      value.billDueDate = possible;
    }
    if (possible !== null && this.isThatPayment() === false) {
      // "No, it's extra": the server keeps it as extra, never asked about later (#176).
      value.extraPayment = true;
    }
    if (alreadyPaid) {
      value.confirmSecondPayment = true;
    }
    const offered = this.extra();
    if (this.bankDeclined()) {
      value.bankRowsDeclined = true;
    }
    this.submitted.emit(
      linked && offered !== null
        ? { ...value, plannedExtraId: offered.id, plannedExtraPart: plannedExtraPart.trim() }
        : value,
    );
  }
}
