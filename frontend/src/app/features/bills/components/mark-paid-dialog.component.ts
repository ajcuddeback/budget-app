import { PaysCard, debtBoxTicked, knownOnTheLoan } from '../../../core/debt-box';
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
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account, isCard } from '../../accounts/data/account.models';
import { compareAmounts, magnitude } from '../../../core/money';
import { BankTransferToLink, SaveUp } from '../data/bills.models';
import {
  ExistingPayment,
  RecordedCandidates,
  TransactionCandidate,
} from '../../transactions/data/plan-link.models';

/**
 * The transaction already recorded that the server points at for this occurrence, with the debt
 * question as the same answer put it (`debtPrompt`, `existingPayment`; absent from an older server).
 */
export interface RecordedOffer extends Pick<RecordedCandidates, 'debtPrompt' | 'existingPayment'> {
  row: TransactionCandidate;
}
import { BankRowOfferComponent } from '../../bank/pages/bank-row-offer.component';
import { leg, legsOf } from '../../bank/data/bank-legs';

/**
 * "Mark paid" when there is no remembered account to pay from (#115).
 *
 * Marking a bill paid means money moved, so it always records a payment or links one already
 * recorded: two honest choices, and never a bare tick. *Paid from* records a spending transaction
 * in the account chosen; *Use a transaction already recorded* hands over to the picker. With no
 * account to pay from (cash), it says so and links to adding one.
 *
 * When the server points at a transaction already recorded for this bill (a charge rule, or the
 * payee's name), that is offered first and chosen, beside *Record a new one*, the way the bank's
 * row is. The page leaves it out when the bank's row is that same transaction.
 *
 * A bill whose debt is paid through a card (#176, G3) records nothing from an account: the server
 * refuses it (`pay-the-card`). The sheet says which card instead, with **Pay a card** for it, which
 * pays the card and marks the bill. Linking a transaction already recorded still works.
 *
 * Presentational: inputs in, outputs out. Nothing is worked out here; the server records it.
 */
@Component({
  selector: 'app-mark-paid-dialog',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    TranslatePipe,
    MoneyPipe,
    DateOnlyPipe,
    ModalDirective,
    ErrorAlertComponent,
    BankRowOfferComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './mark-paid-dialog.component.html',
})
export class MarkPaidDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly name = input.required<string>();
  readonly dueDate = input.required<string>();
  readonly amount = input.required<string>();
  readonly currency = input.required<string>();
  /** Open accounts in the bill's currency. */
  readonly accounts = input.required<readonly Account[]>();
  /** The account to open on: the bill's own, or the one last used. `''` for none. */
  readonly defaultAccountId = input('');
  /** Today, `YYYY-MM-DD`: the day this records, and the day the bank's row is looked near. */
  readonly today = input.required<string>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** The debt the bill pays, or `null`: the box to also record it there shows only with one. */
  readonly debtName = input<string | null>(null);
  /** A payment already logged that may be this one: the box then starts unticked. */
  readonly existingPayment = input<ExistingPayment | null>(null);
  /** The transaction already recorded to offer first, if any. */
  readonly recorded = input<RecordedOffer | null>(null);
  /** The card the bill's debt is paid through: no Paid from, and Pay a card in its place. */
  readonly paysCard = input<PaysCard | null>(null);
  /**
   * The bill's savings while it saves up (#212): paid from another account that is not a card, the
   * sheet offers "Also move {covered} from Savings", ticked. `null` for every other bill.
   */
  readonly saveUp = input<SaveUp | null>(null);
  /**
   * The bank's transfer from Savings the server would link instead of recording the move (N8),
   * worked out for the bill's own Paid from and `saveUp.covered`. Only a hint: the line reads
   * "Link the bank's transfer" while the sheet still matches it, else "Also move" as before.
   */
  readonly bankTransfer = input<BankTransferToLink | null>(null);
  /** The bill's own Paid from, the account `bankTransfer` was found for. `null` for none. */
  readonly billAccountId = input<string | null>(null);

  readonly paidFrom = output<{
    accountId: string;
    recordDebtPayment: boolean;
    bankMatchToken?: string;
    bankRowsDeclined?: boolean;
    /** "Also move from Savings" was shown and left ticked (#212). */
    moveFromSavings?: boolean;
  }>();
  /** The suggested transaction already recorded was kept: link it, record nothing. */
  /** `recordDebtPayment` is undefined when no debt box was shown (0.8.2: absent pays when certain). */
  readonly recordedChosen = output<{
    transactionId: string;
    recordDebtPayment?: boolean;
    /** Ticked past "already logged" (0.8.2): a second payment, on purpose. */
    secondDebtPayment?: boolean;
  }>();
  readonly useTransactionRequested = output<void>();
  /** Pay a card, for the card the bill pays. */
  readonly payCardRequested = output<PaysCard>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    accountId: ['', [Validators.required]],
    recordDebt: [true],
    moveFromSavings: [true],
  });
  /** "Use the bank's row" (rule 30): the chosen token, and whether the bank is still asked. */
  protected readonly bankTokens = signal<readonly string[]>([]);
  protected readonly bankLooking = signal(false);
  protected readonly bankDeclined = signal(false);
  private readonly chosen = signal('');
  protected readonly bankLegs = computed(() => {
    const account = this.accounts().find((one) => one.id === this.chosen());
    return legsOf(leg(account, 'out', this.amount(), this.today()));
  });
  protected readonly hasAccounts = computed(() => this.accounts().length > 0);
  /** Recording from an account is offered: there is one, and the bill is not paid by a card. */
  protected readonly canRecord = computed(() => this.hasAccounts() && this.paysCard() === null);

  /** Chosen when offered; "Record a new one" goes back to Paid from. */
  protected readonly keepRecorded = linkedSignal(() => this.recorded() !== null);
  protected readonly usingRecorded = computed(
    () => this.recorded() !== null && this.keepRecorded(),
  );
  /**
   * The debt box: when recording, the bill's debt with an account to record from; when linking,
   * as the server's answer for that transaction says (an older server's silence asks, as before).
   */
  protected readonly debtAsked = computed(() => {
    const recorded = this.recorded();
    if (this.usingRecorded() && recorded) {
      return (recorded.debtPrompt ?? true) ? this.debtName() : null;
    }
    return this.canRecord() ? this.debtName() : null;
  });
  /** The payment already logged on the debt that may be this one: the box then starts unticked. */
  protected readonly debtLogged = computed(() =>
    this.usingRecorded() ? (this.recorded()?.existingPayment ?? null) : this.existingPayment(),
  );
  /**
   * "Also move $600 from Savings" (D10): exactly what the fund covers, and only when recording from
   * another account that is not a card (M5). Paid from Savings itself, nothing needs moving.
   */
  protected readonly moveAsked = computed(() => {
    const saveUp = this.saveUp();
    if (!saveUp || this.usingRecorded() || !this.canRecord()) {
      return null;
    }
    const chosen = this.accounts().find((one) => one.id === this.chosen());
    if (!chosen || chosen.id === saveUp.accountId || isCard(chosen)) {
      return null;
    }
    return compareAmounts(saveUp.covered, '0') === 1 ? saveUp : null;
  });
  /**
   * The move would link the bank's transfer: the server found one for the bill's own account and
   * what the fund covers, and the sheet still pays from that account that amount. Sent the same
   * way (`moveFromSavings`); the server links it, or records the move if it is gone.
   */
  protected readonly linksTransfer = computed(() => {
    const saving = this.moveAsked();
    const transfer = this.bankTransfer();
    return (
      saving !== null &&
      transfer !== null &&
      this.chosen() === this.billAccountId() &&
      compareAmounts(transfer.amount, saving.covered) === 0
    );
  });
  protected readonly moveKey = computed<MessageKey>(() =>
    this.linksTransfer() ? 'bills.markPaid.linkFromSavings' : 'bills.markPaid.moveFromSavings',
  );
  /** Money out, so its size: the sentence already says which way it went. */
  protected readonly recordedSize = computed(() => magnitude(this.recorded()?.row.amount ?? ''));
  protected readonly submitKey = computed<MessageKey>(() =>
    this.busy() ? 'common.saving' : this.usingRecorded() ? 'planLink.linkBill' : 'bills.recordIt',
  );
  /** Save waits for the bank's rows only while it would record. */
  protected readonly held = computed(
    () => this.busy() || (!this.usingRecorded() && this.bankLooking()),
  );

  constructor() {
    this.form.controls.accountId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((id) => this.chosen.set(id));
    effect(() => {
      const accounts = this.accounts();
      const wanted = this.defaultAccountId();
      const fallback = accounts.length === 1 ? accounts[0].id : '';
      const accountId = accounts.some((account) => account.id === wanted) ? wanted : fallback;
      this.form.controls.accountId.reset(accountId);
      this.chosen.set(accountId);
    });
    // Each way of paying asks the debt question afresh: ticked unless a payment already logged may
    // be this one.
    effect(() => {
      const logged = this.debtLogged();
      untracked(() => {
        this.form.controls.recordDebt.reset(debtBoxTicked(true, logged), { emitEvent: false });
        this.syncDebtBox();
      });
    });
    // Also on switching way: "Record a new one" with no account chosen turns the box off.
    effect(() => {
      this.chosen();
      this.usingRecorded();
      untracked(() => this.syncDebtBox());
    });
  }

  /** Recording needs an account to name: with none the box is unticked and off until one is. */
  private syncDebtBox(): void {
    const box = this.form.controls.recordDebt;
    if (!this.usingRecorded() && this.chosen() === '') {
      box.setValue(false, { emitEvent: false });
      box.disable({ emitEvent: false });
    } else if (box.disabled) {
      box.enable({ emitEvent: false });
      box.setValue(debtBoxTicked(true, this.debtLogged()), { emitEvent: false });
    }
  }

  protected submit(): void {
    if (this.held()) {
      return;
    }
    const recorded = this.recorded();
    if (this.usingRecorded() && recorded) {
      this.recordedChosen.emit({
        transactionId: recorded.row.id,
        ...(this.debtAsked() !== null
          ? { recordDebtPayment: this.form.controls.recordDebt.value }
          : {}),
        ...(this.debtAsked() !== null &&
        this.form.controls.recordDebt.value &&
        knownOnTheLoan(this.debtLogged())
          ? { secondDebtPayment: true }
          : {}),
      });
      return;
    }
    if (!this.canRecord()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const [bankMatchToken] = this.bankTokens();
    this.paidFrom.emit({
      ...(bankMatchToken ? { bankMatchToken } : {}),
      ...(this.bankDeclined() ? { bankRowsDeclined: true } : {}),
      accountId: this.form.controls.accountId.value,
      recordDebtPayment: this.debtAsked() !== null && this.form.controls.recordDebt.value,
      ...(this.moveAsked() !== null && this.form.controls.moveFromSavings.value
        ? { moveFromSavings: true }
        : {}),
    });
  }
}
