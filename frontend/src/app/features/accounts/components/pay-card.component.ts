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
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { MoneyPipe, DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts, trimAmount } from '../../../core/money';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { applyServerFieldErrors, positiveAmount } from '../../../shared/forms/validators';
import { Account } from '../data/account.models';
import {
  Card,
  CardItem,
  PayCardRequest,
  tickedTotal,
  ticksFor,
  unpaidAge,
} from '../data/card.models';
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

/**
 * **Pay from** (docs/features/money-flow.md, Decision 3).
 *
 * The sheet opens with the card's unpaid items, oldest first. Typing an amount ticks the oldest
 * items it covers in full; the person can change the ticks before saving, and **Pay the whole
 * balance** enters what the card owes and ticks every item. Ticks that need more than the amount
 * are said and not sent; the server refuses them as well. What the amount has left over goes to
 * the oldest unticked item on the server, so this does not try to say which.
 */
@Component({
  selector: 'app-pay-card',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ModalDirective,
    FieldErrorComponent,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './pay-card.component.html',
  styles: `
    .tick {
      flex: 1;
      min-inline-size: 0;
    }

    .tick-text {
      display: flex;
      flex-direction: column;
    }
  `,
})
export class PayCardComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly card = input.required<Card>();
  /** Where the money may come from: open, in the card's currency, and not the card. */
  readonly accounts = input<readonly Account[]>([]);
  /** The account to open on: the one this person last paid a card from, or `''`. */
  readonly defaultAccountId = input('');
  /** Opened from a tip (money-flow.md, "Tips"): starts on the whole balance, every item ticked. */
  readonly startWithWholeBalance = input(false);
  readonly today = input.required<string>();
  /** Whether the card is linked to the bank. */
  readonly cardLinked = input(false);
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly submitted = output<PayCardRequest>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    fromAccountId: ['', [Validators.required]],
    amount: ['', [Validators.required, positiveAmount]],
    date: ['', [Validators.required]],
  });

  protected readonly ticked = signal<ReadonlySet<string>>(new Set());
  private readonly amount = signal('');

  protected readonly tickedOwed = computed(
    () => tickedTotal(this.card().items, this.ticked()) ?? '0',
  );

  /** The ticks need more than the amount: said beside the list, and not sent. */
  protected readonly overTicked = computed(() => {
    const amount = this.amount().trim();
    return amount !== '' && (compareAmounts(this.tickedOwed(), amount) ?? 0) > 0;
  });

  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly values = signal<Readonly<Record<string, unknown>>>({});
  protected readonly bankLegs = computed(() => {
    this.values();
    const value = this.form.getRawValue();
    const card = this.card();
    const from = this.accounts().find((account) => account.id === value.fromAccountId);
    const cardEnd = { id: card.accountId, name: card.name, bank: this.cardLinked() || null };
    return legsOf(
      leg(from, 'out', value.amount, value.date),
      leg(cardEnd, 'in', value.amount, value.date),
    );
  });

  constructor() {
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => this.values.set(value));

    effect(() => {
      this.form.reset({
        fromAccountId: this.defaultAccountId(),
        amount: '',
        date: this.today(),
      });
      this.amount.set('');
      this.ticked.set(new Set());
      if (this.startWithWholeBalance()) {
        untracked(() => this.payWholeBalance());
      }
    });

    effect(() => {
      const failure = this.error();
      if (failure) {
        applyServerFieldErrors(this.form, failure);
      }
    });
  }

  protected age(item: CardItem) {
    return unpaidAge(item.date, this.today());
  }

  /** Typing an amount ticks the oldest items it covers in full. */
  protected amountTyped(): void {
    const amount = this.form.controls.amount.value.trim();
    this.amount.set(amount);
    this.ticked.set(
      positiveAmount(this.form.controls.amount) === null && amount !== ''
        ? ticksFor(this.card().items, amount)
        : new Set(),
    );
  }

  protected toggle(item: CardItem, on: boolean): void {
    const next = new Set(this.ticked());
    if (on) {
      next.add(item.transactionId);
    } else {
      next.delete(item.transactionId);
    }
    this.ticked.set(next);
  }

  /** What the card owes, and every item ticked. */
  protected payWholeBalance(): void {
    const owed = trimAmount(this.card().owed);
    this.form.controls.amount.setValue(owed);
    this.form.controls.amount.markAsTouched();
    this.amount.set(owed);
    this.ticked.set(new Set(this.card().items.map((item) => item.transactionId)));
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    if (this.form.invalid || this.overTicked()) {
      this.form.markAllAsTouched();
      return;
    }
    const value = this.form.getRawValue();
    const bankMatchTokens = this.bankTokens();
    this.submitted.emit({
      ...(bankMatchTokens.length > 0 ? { bankMatchTokens: [...bankMatchTokens] } : {}),
      ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}),
      fromAccountId: value.fromAccountId,
      amount: value.amount.trim(),
      date: value.date,
      // Oldest first, as the list shows them: the order is the server's to decide, but a stable
      // one keeps a retried request identical.
      itemIds: this.card()
        .items.filter((item) => this.ticked().has(item.transactionId))
        .map((item) => item.transactionId),
    });
  }
}
