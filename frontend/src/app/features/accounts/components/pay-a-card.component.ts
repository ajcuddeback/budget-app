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
import {
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe, PeriodPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, trimAmount } from '../../../core/money';
import { chosenExtra, defaultExtraPart } from '../../debt/data/planned-extra';
import { PlannedExtra } from '../../debt/data/planned-extra.models';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import {
  aboveZero,
  applyServerFieldErrors,
  positiveAmount,
} from '../../../shared/forms/validators';
import { Account } from '../data/account.models';
import {
  AmountChoice,
  CardAmount,
  CardPaymentsRequest,
  MAX_CARDS,
  amountFor,
  lumpTotal,
  owedOn,
  paidFromChoices,
} from '../data/card-payment.models';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

type RowGroup = FormGroup<{
  accountId: FormControl<string>;
  choice: FormControl<AmountChoice>;
  amount: FormControl<string>;
  /** Counts toward the month's planned extra (#172). */
  linked: FormControl<boolean>;
  plannedExtraPart: FormControl<string>;
}>;

interface RowValue {
  accountId: string;
  choice: AmountChoice;
  amount: string;
  linked: boolean;
}

/** What the template needs to draw one card's row, worked out once. */
interface RowView {
  readonly index: number;
  readonly card: Account | null;
  readonly owed: string;
  readonly minimum: string | null;
  readonly choice: AmountChoice;
  readonly amount: string;
  /** The cards this row may name: its own, and those no other row has, in the same currency. */
  readonly options: readonly Account[];
  readonly canBalance: boolean;
  /** The planned extra this card's debt has open in the payment's month (#172), or `null`. */
  readonly extra: PlannedExtra | null;
  readonly linked: boolean;
}

/**
 * **Pay a card** (docs/features/money-flow.md, "Pay a card", #66): one account's money into one
 * to five cards on one date.
 *
 * Presentational: the host loads the accounts and each card's minimum, and posts the request.
 * Every row is a card and an amount, told as **Balance** (what the card owes), **Minimum** (only
 * when the card's page reports one) or **Other amount**. Nothing is ticked: each amount pays its
 * card's unpaid items oldest first, which the server does. The total shown is for the person; the
 * server computes the one that is stored.
 *
 * One lump sum is one currency (no rate is invented), so once the first card is chosen the other
 * rows and **Paid from** offer only that currency.
 *
 * When a card's debt has a planned extra with something left in the payment's month (its own, or
 * *Let the plan decide* sending it there), its row offers *Counts toward {Month}'s planned extra*
 * (#172), as Log payment does: off for a plain payment, on when the sheet opened from *Pay extra*,
 * the part pre-filled with what is left and capped at the payment. A row that offered it and was
 * left off says so (`countExtra: false`), so Needs you does not ask about it later.
 */
@Component({
  selector: 'app-pay-a-card',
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
  templateUrl: './pay-a-card.component.html',
  styleUrl: './pay-a-card.component.css',
})
export class PayACardComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  /** Open cards, those that owe first. */
  readonly cards = input.required<readonly Account[]>();
  /** Every account that may be a source; the sheet narrows them to the card's currency. */
  readonly accounts = input<readonly Account[]>([]);
  /** The minimum each card's page reported, by account id; absent or `null` is none. */
  readonly minimums = input<Readonly<Record<string, string | null>>>({});
  /** The card to open on, or `''` for the first. */
  readonly initialCardId = input('');
  /** The account this person last paid a card from, or `''`. */
  readonly defaultAccountId = input('');
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);
  /** The debt a payment into each card pays down, by account id, from its page (#172). */
  readonly paysDebts = input<Readonly<Record<string, string | null>>>({});
  /** The household's planned extras, by `YYYY-MM`, as the host has read them. */
  readonly plannedExtras = input<Readonly<Record<string, readonly PlannedExtra[]>>>({});
  /** Opened from *Pay extra*: the initial card's planned extra starts counted. */
  readonly countExtra = input(false);
  /** The planned extra whose *I've paid it* opened this, for the first card (#186). */
  readonly pickedExtraId = input<string | null>(null);

  readonly submitted = output<CardPaymentsRequest>();
  readonly closed = output<void>();
  /** A card is shown and its minimum is not known yet: the host fetches its page. */
  readonly minimumNeeded = output<string>();
  /** The payment's month has no planned extras read yet: the host reads them. */
  readonly extrasNeeded = output<string>();

  protected readonly maxCards = MAX_CARDS;

  protected readonly rows = this.fb.array<RowGroup>([]);
  readonly form = this.fb.group({
    fromAccountId: ['', [Validators.required]],
    date: ['', [Validators.required]],
    rows: this.rows,
  });

  private readonly values = signal<readonly RowValue[]>([]);
  private readonly source = signal('');
  private readonly day = signal('');
  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);

  /** Each card's payment is two legs: out of the source, into the card. */
  protected readonly bankLegs = computed(() => {
    const from = this.sources().find((account) => account.id === this.source());
    return legsOf(
      ...this.values().flatMap((value) => {
        const card = this.byId().get(value.accountId);
        return [
          leg(from, 'out', value.amount, this.day()),
          leg(card, 'in', value.amount, this.day()),
        ];
      }),
    );
  });

  private readonly byId = computed(
    () => new Map(this.cards().map((card): [string, Account] => [card.id, card])),
  );

  /** The lump sum's currency: its first card's. `''` before there is one. */
  protected readonly currency = computed(() => {
    const first = this.values()[0];
    return (first ? this.byId().get(first.accountId)?.currency : undefined) ?? '';
  });

  protected readonly sources = computed(() => paidFromChoices(this.accounts(), this.currency()));

  /** The payment's month, `YYYY-MM`, or `''` without a date. */
  private readonly month = computed(() => this.day().slice(0, 7));

  protected readonly views = computed<readonly RowView[]>(() => {
    const values = this.values();
    const byId = this.byId();
    const taken = new Set(values.map((value) => value.accountId));
    const month = this.month();
    const extras = this.plannedExtras()[month] ?? [];
    return values.map((value, index): RowView => {
      const card = byId.get(value.accountId) ?? null;
      const owed = card ? owedOn(card) : '0';
      const minimum = card ? (this.minimums()[card.id] ?? null) : null;
      const options = this.cards().filter(
        (candidate) =>
          candidate.id === value.accountId ||
          (!taken.has(candidate.id) && (index === 0 || candidate.currency === this.currency())),
      );
      return {
        index,
        card,
        owed,
        minimum: amountFor('minimum', owed, minimum),
        choice: value.choice,
        amount: value.amount,
        options,
        canBalance: (compareAmounts(owed, '0') ?? 0) > 0,
        extra: this.extraFor(value.accountId, extras, month),
        linked: value.linked,
      };
    });
  });

  /** What each row's planned extra was last time, so a new one starts the toggle afresh. */
  private readonly offered = new Map<string, string | null>();

  /** Cards another row could still take: same currency, not already a row. */
  protected readonly addable = computed(() => {
    const taken = new Set(this.values().map((value) => value.accountId));
    return this.cards().filter((card) => !taken.has(card.id) && card.currency === this.currency());
  });

  protected readonly canAdd = computed(
    () => this.values().length < MAX_CARDS && this.addable().length > 0,
  );

  protected readonly total = computed(() => lumpTotal(this.values().map((v) => v.amount)));
  protected readonly many = computed(() => this.values().length > 1);

  constructor() {
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => this.mirror());

    effect(() => {
      const cards = this.cards();
      const initial = this.initialCardId();
      const preferred = this.defaultAccountId();
      const today = this.today();
      untracked(() => this.start(cards, initial, preferred, today));
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });

    // The payment's month, once known, has its planned extras read (#172).
    effect(() => {
      const month = this.month();
      if (month !== '' && !Object.hasOwn(this.plannedExtras(), month)) {
        untracked(() => this.extrasNeeded.emit(month));
      }
    });

    // A planned extra appearing for a row (the sheet opening, the card or the date changing): from
    // Pay extra the initial card's starts counted, every other one is offered unticked. One that
    // goes away takes the toggle with it.
    effect(() => {
      const views = this.views();
      untracked(() => this.offerExtras(views));
    });

    // A card whose minimum is not known yet is asked about once, as it appears.
    effect(() => {
      const known = this.minimums();
      for (const view of this.views()) {
        if (view.card && !Object.hasOwn(known, view.card.id)) {
          const id = view.card.id;
          untracked(() => this.minimumNeeded.emit(id));
        }
      }
    });
  }

  private start(
    cards: readonly Account[],
    initial: string,
    preferred: string,
    today: string,
  ): void {
    this.rows.clear({ emitEvent: false });
    this.offered.clear();
    const first = cards.find((card) => card.id === initial) ?? cards[0];
    if (first) {
      this.rows.push(this.newRow(first), { emitEvent: false });
    }
    this.form.controls.fromAccountId.setValue('', { emitEvent: false });
    this.form.controls.date.setValue(today, { emitEvent: false });
    this.form.markAsUntouched();
    this.form.markAsPristine();
    this.mirror();
    this.form.controls.fromAccountId.setValue(
      this.sources().some((account) => account.id === preferred) ? preferred : '',
    );
  }

  private newRow(card: Account): RowGroup {
    const choice: AmountChoice = (compareAmounts(owedOn(card), '0') ?? 0) > 0 ? 'balance' : 'other';
    return this.fb.group({
      accountId: [card.id],
      choice: this.fb.control<AmountChoice>(choice),
      amount: [
        amountFor(choice, owedOn(card), null) ?? '',
        [Validators.required, positiveAmount, aboveZero],
      ],
      linked: [false],
      plannedExtraPart: ['', [positiveAmount, aboveZero]],
    });
  }

  private mirror(): void {
    this.source.set(this.form.controls.fromAccountId.value);
    this.day.set(this.form.controls.date.value);
    this.followParts();
    this.values.set(
      this.rows.controls.map((row) => {
        const value = row.getRawValue();
        return {
          accountId: value.accountId,
          choice: value.choice,
          amount: value.amount,
          linked: value.linked,
        };
      }),
    );
  }

  /** The planned extra a payment into this card could count toward in `month`, or `null`. */
  private extraFor(
    cardId: string,
    extras: readonly PlannedExtra[],
    month: string,
  ): PlannedExtra | null {
    const debtId = this.paysDebts()[cardId];
    const picked = cardId === this.initialCardId() ? this.pickedExtraId() : null;
    return debtId ? chosenExtra(extras, debtId, month, picked) : null;
  }

  private offerExtras(views: readonly RowView[]): void {
    let changed = false;
    for (const view of views) {
      const cardId = view.card?.id ?? '';
      const id = view.extra?.id ?? null;
      if (this.offered.has(cardId) && this.offered.get(cardId) === id) {
        continue;
      }
      this.offered.set(cardId, id);
      const row = this.rows.at(view.index);
      const on = id !== null && this.countExtra() && cardId === this.initialCardId();
      row.controls.linked.setValue(on, { emitEvent: false });
      row.controls.plannedExtraPart.reset('', { emitEvent: false });
      if (on && view.extra && !row.controls.amount.dirty) {
        // Pay extra starts from what is left of the planned extra, never the card's balance.
        row.controls.choice.setValue('other', { emitEvent: false });
        row.controls.amount.setValue(trimAmount(view.extra.remaining), { emitEvent: false });
      }
      changed = true;
    }
    if (changed) {
      this.mirror();
    }
  }

  /** Each counted row's part follows its amount, capped at it, until somebody edits it. */
  private followParts(): void {
    const extras = this.plannedExtras()[this.form.controls.date.value.slice(0, 7)] ?? [];
    for (const row of this.rows.controls) {
      const part = row.controls.plannedExtraPart;
      const extra = this.extraFor(
        row.controls.accountId.value,
        extras,
        this.form.controls.date.value.slice(0, 7),
      );
      if (extra === null || part.dirty) {
        continue;
      }
      part.setValue(defaultExtraPart(extra.remaining, row.controls.amount.value), {
        emitEvent: false,
      });
    }
  }

  protected partControl(index: number): FormControl<string> {
    return this.rows.at(index).controls.plannedExtraPart;
  }

  protected partInvalid(index: number): boolean {
    const control = this.partControl(index);
    return control.invalid && control.touched;
  }

  protected amountControl(index: number): FormControl<string> {
    return this.rows.at(index).controls.amount;
  }

  protected amountInvalid(index: number): boolean {
    const control = this.amountControl(index);
    return control.invalid && control.touched;
  }

  protected addCard(): void {
    const next = this.addable()[0];
    if (next && this.canAdd()) {
      this.rows.push(this.newRow(next));
    }
  }

  protected removeCard(index: number): void {
    if (this.rows.length > 1) {
      this.rows.removeAt(index);
    }
  }

  /** A row's card changed: its amount starts again, and a change of the first can change the rest. */
  protected cardChosen(index: number): void {
    const row = this.rows.at(index);
    const card = this.byId().get(row.controls.accountId.value);
    if (!card) {
      return;
    }
    const choice: AmountChoice = (compareAmounts(owedOn(card), '0') ?? 0) > 0 ? 'balance' : 'other';
    row.controls.choice.setValue(choice);
    row.controls.amount.setValue(amountFor(choice, owedOn(card), null) ?? '');
    row.controls.amount.markAsUntouched();
    if (index === 0) {
      // Another currency cannot share the sum, and the source has to be in the first card's own.
      for (let at = this.rows.length - 1; at > 0; at--) {
        const other = this.byId().get(this.rows.at(at).controls.accountId.value);
        if (other?.currency !== card.currency) {
          this.rows.removeAt(at);
        }
      }
      const source = this.form.controls.fromAccountId;
      if (!this.sources().some((account) => account.id === source.value)) {
        source.setValue('');
      }
    }
  }

  protected choose(view: RowView, choice: AmountChoice): void {
    const row = this.rows.at(view.index);
    const figure = amountFor(choice, view.owed, view.minimum);
    row.controls.choice.setValue(choice);
    if (choice === 'other') {
      row.controls.amount.setValue('');
    } else if (figure !== null) {
      row.controls.amount.setValue(figure);
    }
    row.controls.amount.markAsUntouched();
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    const bankMatchTokens = this.bankTokens();
    const views = this.views();
    this.submitted.emit({
      ...(bankMatchTokens.length > 0 ? { bankMatchTokens: [...bankMatchTokens] } : {}),
      ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}),
      fromAccountId: value.fromAccountId,
      date: value.date,
      cards: value.rows.map((row, index): CardAmount => {
        const card: CardAmount = { accountId: row.accountId, amount: row.amount.trim() };
        const extra = views[index]?.extra ?? null;
        if (extra === null) {
          return card;
        }
        if (!row.linked) {
          // Offered and left off: an answer, so Needs you does not ask about it (#172).
          return { ...card, countExtra: false };
        }
        const part = row.plannedExtraPart.trim();
        return {
          ...card,
          plannedExtraId: extra.id,
          ...(part === '' ? {} : { plannedExtraPart: part }),
        };
      }),
    });
  }
}
