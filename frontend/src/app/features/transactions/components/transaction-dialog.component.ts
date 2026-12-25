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
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { MatchToBillComponent } from '../../bills/components/match-to-bill.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  amount as amountValidator,
  applyServerFieldErrors,
} from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { Category } from '../../categories/data/category.models';
import { pickableCategories } from '../../categories/data/category-tree';
import { Envelope } from '../../envelopes/data/envelope.models';
import {
  PlanCandidateQuery,
  PlanCandidates,
  billCandidateOf,
  buildAttach,
  incomeChoiceKey,
  billChoiceKey,
  suggestedByKey,
  suggestedCandidate,
} from '../data/plan-link.models';
import { TransactionFormValue, directionOf, magnitudeOf } from '../data/transaction-patch';
import {
  SETTABLE_TRANSACTION_STATUSES,
  Transaction,
  TransactionStatus,
  transactionStatusKey,
} from '../data/transaction.models';

/** The server's `CHECK (length(btrim(note)) BETWEEN 1 AND 500)`, mirrored for early feedback. */
const NOTE_MAX_LENGTH = 500;

/**
 * Record a transaction, or correct one.
 *
 * Four things here are the feature's rules rather than UI taste:
 *
 * - **The amount is typed unsigned and the direction is a separate choice.** Nobody writing down a
 *   £42 shop types a minus sign, and asking them to is how a month of income ends up recorded as
 *   spending. {@link signedAmount} applies the sign once, on the way out.
 * - **The amount is a text field, never `type="number"`.** A number input hands you a `number`,
 *   and an amount that has been through a double has already lost whatever it lost (ADR-0006).
 * - **The account cannot be changed on an edit.** Moving a transaction between accounts changes two
 *   balances and, when the currencies differ, the meaning of the amount — the server does not
 *   accept it, so the control is disabled with the reason beside it rather than hidden.
 * - **A category is optional and says so.** "Needs a category" is the first option, not a blank:
 *   recording what happened must never be gated on tidying up first.
 *
 * Payee suggestions come from a native `<datalist>`. It gives keyboard and screen-reader support
 * for free, which a hand-built dropdown would have to earn — and if suggestions fail to load, the
 * field is still an ordinary text input rather than a broken combobox.
 */
@Component({
  selector: 'app-transaction-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    MatchToBillComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './transaction-dialog.component.html',
})
export class TransactionDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** The transaction being corrected, or `null` to record one. */
  readonly transaction = input<Transaction | null>(null);
  /** The accounts it may be recorded against. Archived ones are excluded by the page. */
  readonly accounts = input.required<readonly Account[]>();
  readonly categories = input.required<readonly Category[]>();
  /** Pre-selects an account when the ledger is already filtered to one. */
  readonly defaultAccountId = input<string | null>(null);
  /** Today, as `YYYY-MM-DD`, supplied by the page so this component has no clock of its own. */
  readonly today = input.required<string>();
  readonly payeeSuggestions = input<readonly string[]>([]);
  /** The open envelopes of the month the date is in, for "Envelope". */
  readonly envelopes = input<readonly Envelope[]>([]);
  /**
   * The bills or paychecks this could be, from the server's own list for the date, direction,
   * account and payee on the form (#115). `null` until read, or when it could not be.
   */
  readonly planCandidates = input<PlanCandidates | null>(null);
  /** `false` on a server that does not have the list: the field is then not offered at all. */
  readonly planAvailable = input(true);
  /** The list is being asked for again (the date, direction, account or payee just changed). */
  readonly planPending = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** What to ask the server for, whenever the date, direction, account or payee change. */
  readonly planQueryChanged = output<PlanCandidateQuery | null>();
  readonly submitted = output<TransactionFormValue>();
  readonly payeeTyped = output<string>();
  /** The month the date is in, `YYYY-MM`, whenever it changes — so the page can list its envelopes. */
  readonly periodChosen = output<string>();
  readonly closed = output<void>();
  /** #97: "Create a rule from this row", for a row with a payee that is not a transfer. */
  readonly ruleRequested = output<void>();
  /** #163: "Match to a bill" saved a statement name and decided this row; the ledger may differ. */
  readonly billMatched = output<void>();

  /** Money out: a bill is only ever paid by one. */
  protected isOutflow(amount: string): boolean {
    return amount.trim().startsWith('-');
  }

  /** Not every status: see {@link SETTABLE_TRANSACTION_STATUSES}. */
  protected readonly statuses = SETTABLE_TRANSACTION_STATUSES;
  protected readonly statusKey = transactionStatusKey;
  protected readonly editing = computed(() => this.transaction() !== null);
  /** A balance correction: only its note can change, so only its note is shown. */
  protected readonly isCorrection = computed(() => this.transaction()?.balanceCorrection === true);
  protected readonly titleKey = computed<MessageKey>(() =>
    this.editing() ? 'transactions.editTitle' : 'transactions.addTitle',
  );

  /** Flattened, children after their parent, archived excluded — see {@link pickableCategories}. */
  protected readonly choosableCategories = computed(() => pickableCategories(this.categories()));

  readonly form = this.fb.group({
    accountId: ['', [Validators.required]],
    date: ['', [Validators.required]],
    direction: ['out' as 'out' | 'in', [Validators.required]],
    amount: ['', [Validators.required, amountValidator]],
    payeeName: [''],
    /** `''` is "Needs a category", which is a real choice and not an empty one. */
    categoryId: [''],
    note: ['', [Validators.maxLength(NOTE_MAX_LENGTH)]],
    status: ['CLEARED' as TransactionStatus, [Validators.required]],
    envelopeId: [''],
    /** "Pays a bill" / "Paycheck": a candidate's key, or `''` for nothing linked. */
    planChoice: [''],
    planRemember: [false],
    planRecordDebt: [false],
  });

  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue() as Partial<TransactionFormValue> & {
      planChoice?: string;
      planRemember?: boolean;
      planRecordDebt?: boolean;
    },
  });

  /**
   * The currency the typed amount will be denominated in — the chosen account's.
   *
   * Shown beside the amount field because an amount means nothing without it, and because this is
   * the only place a person can notice they are about to record £40 against their euro account.
   */
  protected readonly currency = computed(() => {
    const accountId = this.formValue().accountId ?? '';
    return this.accounts().find((account) => account.id === accountId)?.currency ?? '';
  });

  /** What the person last typed into the payee box, debounced into a suggestion request. */
  /**
   * Whether "Envelope" is offered: a new transaction, money leaving, in an account whose currency
   * is the envelopes' — the server refuses anything else, so it is not offered.
   */
  protected readonly offersEnvelope = computed(
    () =>
      !this.editing() &&
      this.formValue().direction === 'out' &&
      this.envelopes().length > 0 &&
      this.currency() === this.envelopes()[0].currency &&
      (this.formValue().planChoice ?? '') === '',
  );

  /** Already counted by a bill or paycheck: the field is for a transaction nothing owns yet. */
  private readonly alreadyLinked = computed(() => {
    const transaction = this.transaction();
    return (
      !!transaction &&
      (!!transaction.bill || !!transaction.income || !!transaction.balanceCorrection)
    );
  });

  /** The kind of candidate the form's direction is asking about. */
  protected readonly outgoing = computed(() => this.formValue().direction !== 'in');

  /**
   * Whether "Pays a bill" / "Paycheck" is offered (#115): whenever the server answered the list, so
   * the field does not come and go as the date moves. It is not offered on a server without the
   * list, on a row already linked, in a foreign-currency account (nothing can be linked there), or
   * once an envelope is chosen (an envelope and a bill rule each other out: one owner). With nothing
   * to choose it is shown disabled and says so.
   */
  protected readonly offersPlan = computed(() => {
    const candidates = this.planCandidates();
    if (
      !this.planAvailable() ||
      this.alreadyLinked() ||
      candidates === null ||
      candidates.reason === 'FOREIGN_CURRENCY'
    ) {
      return false;
    }
    return (this.formValue().envelopeId ?? '') === '';
  });
  protected readonly planChoices = computed(() => {
    const candidates = this.planCandidates();
    return this.outgoing() ? (candidates?.bills ?? []) : (candidates?.income ?? []);
  });
  /** Nothing within a week of the date: the field stays, disabled, and says so. */
  protected readonly planEmpty = computed(() => this.planChoices().length === 0);
  protected readonly billKey = billChoiceKey;
  protected readonly incomeKey = incomeChoiceKey;
  protected readonly planLabelKey = computed<MessageKey>(() =>
    this.outgoing() ? 'transactions.paysBill' : 'transactions.paycheck',
  );
  protected readonly chosenPlan = computed(() => this.formValue().planChoice ?? '');
  /** The server's `suggested` candidate in this direction (a charge rule or the payee's name). */
  private readonly suggested = computed(() =>
    this.offersPlan()
      ? suggestedCandidate(this.planCandidates(), this.outgoing() ? 'OUT' : 'IN')
      : null,
  );
  /**
   * Whether the form may still choose for the person: a new transaction whose bill field and
   * envelope they have not used. Read with the value, because a control's flags are not signals and
   * reactive forms mark a control dirty before they emit its value.
   */
  private readonly planUntouched = computed(() => {
    this.formValue();
    const { planChoice, envelopeId } = this.form.controls;
    return !this.editing() && planChoice.pristine && envelopeId.pristine;
  });
  /** The pre-filled choice, while the field still holds it. */
  private readonly prefilled = computed(() => {
    const suggested = this.suggested();
    return this.planUntouched() && suggested && this.chosenPlan() === suggested.key
      ? suggested
      : null;
  });
  /** Why the field opened on its choice, while it still holds it. */
  protected readonly prefillReasonKey = computed(() => suggestedByKey(this.prefilled()?.by));
  /** A new list is on its way: a pre-filled choice from the old one is not saved meanwhile. */
  protected readonly saveHeld = computed(() => this.planPending() && this.prefilled() !== null);
  protected readonly chosenBill = computed(() =>
    billCandidateOf(this.planCandidates(), this.chosenPlan()),
  );
  /** "Remember this payee" belongs to a bill, and needs a payee to remember. */
  protected readonly canRemember = computed(
    () => this.chosenBill() !== null && (this.formValue().payeeName ?? '').trim() !== '',
  );
  protected readonly debtName = computed(() => {
    const bill = this.chosenBill();
    return bill?.debtPrompt && bill.debtName ? bill.debtName : null;
  });

  private readonly period = computed(() => (this.formValue().date ?? '').slice(0, 7));

  private readonly typedPayee = signal('');

  constructor() {
    effect(() => {
      const transaction = this.transaction();
      this.form.reset(
        transaction
          ? {
              accountId: transaction.accountId,
              date: transaction.date,
              direction: directionOf(transaction),
              // The unsigned magnitude: the sign lives in the direction control.
              amount: magnitudeOf(transaction),
              payeeName: transaction.payeeName ?? '',
              categoryId: transaction.categoryId ?? '',
              note: transaction.note ?? '',
              status: transaction.status,
              envelopeId: '',
              planChoice: '',
              planRemember: false,
              planRecordDebt: false,
            }
          : {
              accountId: this.defaultAccountId() ?? this.accounts()[0]?.id ?? '',
              date: this.today(),
              // Most entries are money leaving. Defaulting to the common case saves a click
              // without hiding the other one.
              direction: 'out',
              amount: '',
              payeeName: '',
              categoryId: '',
              note: '',
              status: 'CLEARED',
              envelopeId: '',
              planChoice: '',
              planRemember: false,
              planRecordDebt: false,
            },
      );
    });

    effect(() => {
      // An existing transaction's account is fixed: the server does not accept a change, so the
      // control is disabled rather than offering something that would be refused.
      if (this.editing()) {
        this.form.controls.accountId.disable({ emitEvent: false });
      } else {
        this.form.controls.accountId.enable({ emitEvent: false });
      }
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });

    effect(() => {
      const period = this.period();
      if (!this.editing() && /^\d{4}-\d{2}$/.test(period)) {
        this.periodChosen.emit(period);
      }
    });

    effect(() => {
      // An envelope of another month, or one no longer offered, is not left selected.
      const chosen = this.formValue().envelopeId ?? '';
      if (chosen !== '' && !this.envelopes().some((envelope) => envelope.id === chosen)) {
        this.form.controls.envelopeId.setValue('');
      }
    });

    effect(() => {
      // Ask for the list again when what it depends on changes. The amount only decorates it, so it
      // is read but not watched. The page debounces and tolerates a server that has no such list.
      const value = this.formValue();
      const date = value.date ?? '';
      const accountId = value.accountId ?? '';
      const payee = (value.payeeName ?? '').trim();
      const direction = value.direction === 'in' ? 'IN' : 'OUT';
      const currency = this.currency();
      if (this.alreadyLinked() || !/^\d{4}-\d{2}-\d{2}$/.test(date)) {
        this.planQueryChanged.emit(null);
        return;
      }
      const amount = untracked(() => this.form.controls.amount.value)
        .trim()
        .replace(/^[+-]/, '');
      this.planQueryChanged.emit({
        date,
        direction,
        ...(/^\d+(\.\d+)?$/.test(amount) ? { amount } : {}),
        ...(accountId !== '' ? { accountId } : {}),
        ...(payee !== '' ? { payeeName: payee } : {}),
        ...(currency !== '' ? { currency } : {}),
      });
    });

    effect(() => {
      // A select with nothing to choose is shown, but not reachable.
      const control = this.form.controls.planChoice;
      if (this.planEmpty()) {
        control.disable({ emitEvent: false });
      } else {
        control.enable({ emitEvent: false });
      }
    });

    effect(() => {
      // A choice the new list no longer has is not left selected, and an envelope and a bill rule
      // each other out.
      const chosen = this.formValue().planChoice ?? '';
      if (chosen === '') {
        return;
      }
      const candidates = this.planCandidates();
      const listed =
        billCandidateOf(candidates, chosen) !== null ||
        (candidates?.income ?? []).some((one) => incomeChoiceKey(one) === chosen);
      if (!listed || !this.offersPlan()) {
        this.form.controls.planChoice.setValue('');
      }
    });

    effect(() => {
      // Pre-fill the server's suggestion and follow it across re-reads, so one that goes away clears
      // the field again. Untouched, the field holds only what this form put there.
      const next = this.suggested()?.key ?? '';
      if (this.planUntouched()) {
        untracked(() => {
          if (this.form.controls.planChoice.value !== next) {
            this.form.controls.planChoice.setValue(next);
          }
        });
      }
    });

    effect(() => {
      const typed = this.typedPayee();
      if (typed.length >= 2) {
        // Two characters before asking: one would match most of the household's payees and tell
        // the person nothing they could use.
        this.payeeTyped.emit(typed);
      }
    });
  }

  protected onPayeeInput(value: string): void {
    this.typedPayee.set(value.trim());
  }

  protected submit(): void {
    if (this.busy() || this.saveHeld()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    // Raw, because a disabled account control is left out of `value` — which on an edit would
    // submit a transaction with no account at all.
    const value = this.form.getRawValue();
    const candidates = this.planCandidates();
    const link =
      this.offersPlan() && candidates && value.planChoice !== ''
        ? buildAttach(
            candidates,
            value.planChoice,
            this.canRemember() && value.planRemember,
            this.debtName() !== null && value.planRecordDebt,
          )
        : null;
    this.submitted.emit({ ...value, planLink: link });
  }
}
