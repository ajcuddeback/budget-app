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
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts } from '../../../core/money';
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
}>;

interface RowValue {
  accountId: string;
  choice: AmountChoice;
  amount: string;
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
 */
@Component({
  selector: 'app-pay-a-card',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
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

  readonly submitted = output<CardPaymentsRequest>();
  readonly closed = output<void>();
  /** A card is shown and its minimum is not known yet: the host fetches its page. */
  readonly minimumNeeded = output<string>();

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

  protected readonly views = computed<readonly RowView[]>(() => {
    const values = this.values();
    const byId = this.byId();
    const taken = new Set(values.map((value) => value.accountId));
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
      };
    });
  });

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
    });
  }

  private mirror(): void {
    this.source.set(this.form.controls.fromAccountId.value);
    this.day.set(this.form.controls.date.value);
    this.values.set(
      this.rows.controls.map((row) => {
        const value = row.getRawValue();
        return { accountId: value.accountId, choice: value.choice, amount: value.amount };
      }),
    );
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
    this.submitted.emit({
      ...(bankMatchTokens.length > 0 ? { bankMatchTokens: [...bankMatchTokens] } : {}),
      ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}),
      fromAccountId: value.fromAccountId,
      date: value.date,
      cards: value.rows.map((row) => ({ accountId: row.accountId, amount: row.amount.trim() })),
    });
  }
}
