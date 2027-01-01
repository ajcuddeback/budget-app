import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { debtBoxTicked } from '../../../core/debt-box';
import { addAmounts, compareAmounts, isUnsignedAmount, subtractAmounts } from '../../../core/money';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { MatchToBillComponent } from '../../bills/components/match-to-bill.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  amount as amountValidator,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Account } from '../../accounts/data/account.models';
import { Category } from '../../categories/data/category.models';
import { pickableCategories } from '../../categories/data/category-tree';
import {
  TAGS_PER_TRANSACTION,
  TAG_NAME_MAX_LENGTH,
  cleanTagName,
  hasTagName,
} from '../../categories/data/tag.models';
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
import {
  MAX_SPLIT_LINES,
  MIN_SPLIT_LINES,
  SplitLineValue,
  MOVE_PREFIX,
  MoveTarget,
  TransactionFormValue,
  directionOf,
  magnitudeOf,
} from '../data/transaction-patch';
import {
  SETTABLE_TRANSACTION_STATUSES,
  Transaction,
  TransactionStatus,
  isSplit,
  splitsOf,
  tagsOf,
  transactionStatusKey,
} from '../data/transaction.models';

/** One line of the split editor. */
type SplitLineGroup = FormGroup<{
  amount: FormControl<string>;
  categoryId: FormControl<string>;
}>;

/** A field the server names on a line, `splits[2].amount`, so the line itself can say so. */
const SPLIT_FIELD = /^splits\[(\d+)\]\.(amount|categoryId)$/;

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
    NgTemplateOutlet,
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
  styleUrl: './transaction-dialog.component.css',
})
export class TransactionDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly injector = inject(Injector);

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
  /** The household's tag names, suggested as a tag is typed. */
  readonly tagSuggestions = input<readonly string[]>([]);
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
  /**
   * The household's investments (#161). On an edit, the category field also offers "Moved to an
   * investment" (money out) or "Came from an investment" (money in), for those in the row's
   * currency: the row is then neither spending nor income.
   */
  readonly investments = input<readonly MoveTarget[]>([]);

  /** What to ask the server for, whenever the date, direction, account or payee change. */
  readonly planQueryChanged = output<PlanCandidateQuery | null>();
  readonly submitted = output<TransactionFormValue>();
  readonly payeeTyped = output<string>();
  /** The month the date is in, `YYYY-MM`, whenever it changes — so the page can list its envelopes. */
  readonly periodChosen = output<string>();
  readonly closed = output<void>();
  /** Delete, from Edit's footer; the page confirms first. */
  readonly deleteRequested = output<Transaction>();
  /** Up to three payees from the rows already loaded, offered as chips on a new row. */
  readonly recentPayees = input<readonly string[]>([]);
  /** #97: "Create a rule from this row", for a row with a payee that is not a transfer. */
  readonly ruleRequested = output<void>();
  /** #163, #170: "Match to a bill or debt" matched a bill or a debt; the ledger may differ. */
  readonly billMatched = output<void>();

  /** Money out: a bill is only ever paid by one. */
  protected isOutflow(amount: string): boolean {
    return amount.trim().startsWith('-');
  }

  /**
   * #170: whether the row is free to become a debt's payment. Nothing else in the plan owns it, it
   * is not split, and it is not a card's payment or charge. The server checks all of it again.
   */
  protected debtLinkable(row: Transaction): boolean {
    return (
      !row.bill &&
      !row.debtPayment &&
      !row.goal &&
      !row.savedFor &&
      !row.envelope &&
      !row.income &&
      !row.investment &&
      !row.cardCharge &&
      !isSplit(row)
    );
  }

  /**
   * The button has something to offer: a bill (needs a payee), a debt, or the payment to remove.
   * Never on a split row: its lines divide it, so no one bill or debt can take the whole of it.
   */
  protected matchable(row: Transaction): boolean {
    return !isSplit(row) && (!!row.payeeName || !!row.debtPayment || this.debtLinkable(row));
  }

  /** Not every status: see {@link SETTABLE_TRANSACTION_STATUSES}. */
  protected readonly statuses = SETTABLE_TRANSACTION_STATUSES;
  protected readonly statusKey = transactionStatusKey;
  protected readonly editing = computed(() => this.transaction() !== null);
  /** A balance correction: only its note can change, so only its note is shown. */
  protected readonly isCorrection = computed(() => this.transaction()?.balanceCorrection === true);
  protected readonly titleKey = computed<MessageKey>(() =>
    this.editing() ? 'transactions.editTitle' : 'transactions.addSpending',
  );

  /**
   * A bank-synced row's amount, date and account are the bank's, so Edit shows them as text. The
   * lock is the client's: **Change it anyway** opens the fields, and the server takes the change as
   * it always has (owner decision 1, redesign-a.md).
   */
  private readonly unlocked = signal(false);
  protected readonly locked = computed(
    () => this.transaction()?.synced === true && !this.unlocked(),
  );

  protected unlock(): void {
    this.unlocked.set(true);
  }

  protected readonly payeeLabel = computed<MessageKey>(() =>
    this.editing()
      ? 'transactions.payee'
      : this.outgoing()
        ? 'transactions.add.where'
        : 'transactions.add.from',
  );
  protected readonly accountLabel = computed<MessageKey>(() =>
    this.editing()
      ? 'transactions.account'
      : this.outgoing()
        ? 'transactions.add.paidWith'
        : 'transactions.add.into',
  );

  protected pickPayee(name: string): void {
    this.form.controls.payeeName.setValue(name);
    this.onPayeeInput(name);
  }

  /** "Change" on the suggested line: the field opens inside the disclosure. */
  private readonly planChanging = signal(false);

  protected changePlan(): void {
    this.planChanging.set(true);
  }

  /** The server's suggestion, chosen for the person, as one line while they leave it be. */
  protected readonly suggestedLine = computed(() => {
    if (this.planChanging() || this.prefilled() === null) {
      return null;
    }
    const bill = this.chosenBill();
    if (bill) {
      return { key: 'transactions.add.suggestedBill' as MessageKey, name: bill.billName };
    }
    const paycheck = this.planCandidates()?.income.find(
      (one) => this.incomeKey(one) === this.chosenPlan(),
    );
    return paycheck
      ? { key: 'transactions.add.suggestedIncome' as MessageKey, name: paycheck.incomeSourceName }
      : null;
  });

  /** Open once Change was asked for, so the field it reveals is in view. */
  protected readonly disclosureOpen = computed(() => this.planChanging());

  /** Flattened, children after their parent, archived excluded — see {@link pickableCategories}. */
  protected readonly choosableCategories = computed(() => pickableCategories(this.categories()));

  /** The investments an edited row may be filed to, in its currency; none for a new row. */
  protected readonly moveTargets = computed(() => {
    const transaction = this.transaction();
    if (!transaction || transaction.transfer || transaction.balanceCorrection) {
      return [];
    }
    if (transaction.envelope || transaction.bill || transaction.income || transaction.goal) {
      return [];
    }
    // A split row (#96) is several categories' spending: the server refuses filing it whole.
    if (isSplit(transaction)) {
      return [];
    }
    return this.investments().filter((target) => target.currency === transaction.currency);
  });

  /** A row Add money or Take money out wrote is undone from the investment, not from here. */
  /**
   * A row a debt payment only names (#170): its amount is the payment's, so it is changed by
   * removing the payment on the debt (#176). A row a payment recorded follows its edit instead.
   */
  protected readonly amountLockedBy = computed(() => {
    const payment = this.transaction()?.debtPayment;
    return payment && !payment.recordedTransaction ? payment.name : null;
  });

  protected readonly recordedMove = computed(
    () => this.transaction()?.investment?.recordedTransaction === true,
  );

  protected readonly moveGroupKey = computed<MessageKey>(() =>
    this.transaction() && directionOf(this.transaction()!) === 'in'
      ? 'moves.field.cameFrom'
      : 'moves.field.movedTo',
  );

  protected readonly movePrefix = MOVE_PREFIX;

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
    /** The split lines; empty unless {@link splitting}. */
    splits: this.fb.array<SplitLineGroup>([]),
  });

  /** What is being typed into Tags, before Enter or a comma makes it a chip. */
  readonly tagDraft = this.fb.control('');

  private readonly formValue = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue() as Partial<Omit<TransactionFormValue, 'splits'>> & {
      splits?: Partial<SplitLineValue>[];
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

  /** The chosen account's name, for "Remember: {payee} charges of about {amount} to {account}". */
  protected readonly accountName = computed(() => {
    const accountId = this.formValue().accountId ?? '';
    return this.accounts().find((account) => account.id === accountId)?.name ?? '';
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
      // A split row is never in an envelope (rule 15).
      !this.splitting() &&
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

  // ------------------------------------------------------------------------- splits (#96)

  protected readonly maxLines = MAX_SPLIT_LINES;
  protected readonly minLines = MIN_SPLIT_LINES;
  protected readonly lineCount = computed(() => (this.formValue().splits ?? []).length);

  /**
   * Filed under several categories rather than the one category field: there are lines. Opening
   * a split adds two and **Don't split** clears them, so the lines are the whole of the state.
   */
  protected readonly splitting = computed(() => this.lineCount() > 0);

  /**
   * Whether **Split** is offered: money in or out on a row that can be split. Not a balance
   * correction, and not a row in an envelope (an envelope owns the whole of its row, rule 15) —
   * nor a new one about to be put in one. A transfer never reaches this form.
   */
  protected readonly offersSplit = computed(() => {
    const transaction = this.transaction();
    return (
      !this.isCorrection() &&
      !transaction?.transfer &&
      !transaction?.envelope &&
      // Money moved to or from an investment (#161) has no category to share out.
      !transaction?.investment &&
      !(this.formValue().categoryId ?? '').startsWith(MOVE_PREFIX) &&
      (this.formValue().envelopeId ?? '') === ''
    );
  });

  /**
   * **Left to split**: the amount minus the lines, exactly, or `null` while either cannot be read.
   *
   * Exact `bigint` minor units through `core/money`, never a `Number` (ADR-0006). Display only —
   * the server checks the sum itself and refuses one that does not add up (`422
   * split-sum-mismatch`). An empty line counts as nothing yet, so the figure moves as lines fill.
   */
  protected readonly remainder = computed<string | null>(() => {
    if (!this.splitting()) {
      return null;
    }
    const value = this.formValue();
    const total = magnitudeOf({ amount: value.amount ?? '' });
    const lines = (value.splits ?? []).map((line) => (line.amount ?? '').trim());
    if (!isUnsignedAmount(total) || lines.some((line) => line !== '' && !isUnsignedAmount(line))) {
      return null;
    }
    const sum = addAmounts(lines.map((line) => (line === '' ? '0' : line)));
    return sum === null ? null : subtractAmounts(total, sum);
  });

  /** At zero the remainder reads *Adds up*, and **Save** is ready. */
  protected readonly addsUp = computed(() => {
    const left = this.remainder();
    return left !== null && compareAmounts(left, '0') === 0;
  });

  /** Save waits for a split that adds up. */
  protected readonly saveBlocked = computed(() => this.splitting() && !this.addsUp());

  protected get lines(): SplitLineGroup[] {
    return this.form.controls.splits.controls;
  }

  /** Opens two lines; the first keeps the category already chosen. */
  protected startSplit(): void {
    this.setLines([
      { amount: '', categoryId: this.form.controls.categoryId.value },
      { amount: '', categoryId: '' },
    ]);
    this.focusLater('split-amount-0');
  }

  protected addLine(): void {
    if (this.lines.length >= MAX_SPLIT_LINES) {
      return;
    }
    this.form.controls.splits.push(this.lineGroup({ amount: '', categoryId: '' }));
    this.focusLater(`split-amount-${this.lines.length - 1}`);
  }

  protected removeLine(index: number): void {
    if (this.lines.length <= MIN_SPLIT_LINES) {
      return;
    }
    this.form.controls.splits.removeAt(index);
    this.focusLater(`split-amount-${Math.min(index, this.lines.length - 1)}`);
  }

  /** **Don't split**: back to the single category field, holding the first line's category. */
  protected stopSplit(): void {
    const first = this.lines[0]?.controls.categoryId.value ?? '';
    this.setLines([]);
    this.form.controls.categoryId.setValue(first);
    this.focusLater('transaction-split');
  }

  private setLines(lines: readonly SplitLineValue[]): void {
    const array = this.form.controls.splits;
    array.clear({ emitEvent: false });
    for (const line of lines) {
      array.push(this.lineGroup(line), { emitEvent: false });
    }
    array.updateValueAndValidity();
  }

  private lineGroup(line: SplitLineValue): SplitLineGroup {
    return this.fb.group({
      amount: [line.amount, [Validators.required, positiveAmount, aboveZero]],
      categoryId: [line.categoryId],
    });
  }

  private focusLater(id: string): void {
    afterNextRender(
      () => {
        const target = globalThis.document?.getElementById(id);
        target?.focus();
      },
      { injector: this.injector },
    );
  }

  // --------------------------------------------------------------------------- tags (#96)

  protected readonly tags = signal<readonly string[]>([]);
  /** Why the typed tag was not added, or `null`. */
  protected readonly tagProblem = signal<MessageKey | null>(null);
  protected readonly tagLimit = TAGS_PER_TRANSACTION;
  protected readonly tagMaxLength = TAG_NAME_MAX_LENGTH;
  /** Suggestions not already on the row. */
  protected readonly tagChoices = computed(() =>
    this.tagSuggestions().filter((name) => !hasTagName(this.tags(), name)),
  );

  /** Enter or a comma makes what was typed a chip. Enter never submits the form from here. */
  protected onTagKey(event: KeyboardEvent): void {
    if (event.key === 'Enter' || event.key === ',') {
      event.preventDefault();
      this.addTag();
    }
  }

  /** A pasted `a, b` becomes two chips; a comma is never part of a name typed here. */
  protected onTagInput(value: string): void {
    if (!value.includes(',')) {
      this.tagProblem.set(null);
      return;
    }
    const parts = value.split(',');
    const rest = parts.pop() ?? '';
    for (const part of parts) {
      if (!this.addTag(part)) {
        this.tagDraft.setValue(part.trim());
        return;
      }
    }
    this.tagDraft.setValue(rest);
  }

  /** @returns whether nothing is left in the box that would be lost */
  protected addTag(typed: string = this.tagDraft.value): boolean {
    if (typed.trim() === '') {
      this.tagDraft.setValue('');
      return true;
    }
    const name = cleanTagName(typed);
    if (name === null) {
      this.tagProblem.set('transactions.tagTooLong');
      return false;
    }
    if (hasTagName(this.tags(), name)) {
      this.tagDraft.setValue('');
      this.tagProblem.set(null);
      return true;
    }
    if (this.tags().length >= TAGS_PER_TRANSACTION) {
      this.tagProblem.set('transactions.tagLimit');
      return false;
    }
    this.tags.update((tags) => [...tags, name]);
    this.tagDraft.setValue('');
    this.tagProblem.set(null);
    return true;
  }

  protected removeTag(name: string): void {
    this.tags.update((tags) => tags.filter((one) => one !== name));
    this.tagProblem.set(null);
    this.focusLater('transaction-tags');
  }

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
              // A row filed as money moved shows its investment in the category field (#161).
              categoryId: transaction.investment
                ? MOVE_PREFIX + transaction.investment.assetId
                : (transaction.categoryId ?? ''),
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
      // An edit of a split row opens with its lines; anything else with the one category field.
      const lines = transaction ? splitsOf(transaction) : [];
      untracked(() => {
        this.setLines(
          lines.map((line) => ({
            amount: magnitudeOf(line),
            categoryId: line.categoryId ?? '',
          })),
        );
        this.tags.set(transaction ? tagsOf(transaction).map((tag) => tag.name) : []);
        this.tagDraft.setValue('');
        this.tagProblem.set(null);
      });
    });

    effect(() => {
      // An existing transaction's account is fixed: the server does not accept a change, so the
      // control is disabled rather than offering something that would be refused.
      if (this.editing()) {
        this.form.controls.accountId.disable({ emitEvent: false });
      } else {
        this.form.controls.accountId.enable({ emitEvent: false });
      }
      if (this.recordedMove()) {
        this.form.controls.categoryId.disable({ emitEvent: false });
      } else {
        this.form.controls.categoryId.enable({ emitEvent: false });
      }
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
        // A line the server named (`splits[1].amount`) is marked on that line.
        for (const field of failure.fields) {
          const match = SPLIT_FIELD.exec(field);
          const line = match ? untracked(() => this.lines[Number(match[1])]) : undefined;
          if (match && line) {
            applyServerFieldErrors(line, failure, [match[2]]);
          }
        }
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
      // The debt box starts as it does everywhere a bill is marked paid (ADR-0086, debt-box.ts),
      // and follows the chosen bill until the person ticks or unticks it themselves (0.8.2).
      const bill = this.chosenBill();
      untracked(() => {
        const box = this.form.controls.planRecordDebt;
        if (!box.dirty) {
          box.setValue(debtBoxTicked(!!bill?.debtPrompt, bill?.existingPayment ?? null), {
            emitEvent: false,
          });
        }
      });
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
    // A name left in the Tags box is meant, not abandoned.
    const tagged = this.isCorrection() || this.addTag();
    if (this.form.invalid || !tagged || this.saveBlocked()) {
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
    const { splits, ...rest } = value;
    this.submitted.emit({
      ...rest,
      planLink: link,
      splits: this.splitting() ? splits : null,
      // A balance correction has only its note; its tags are not this form's to change.
      ...(this.isCorrection() ? {} : { tags: this.tags() }),
    });
  }
}
