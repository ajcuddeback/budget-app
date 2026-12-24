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
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account } from '../../accounts/data/account.models';
import { TransactionCandidate } from '../../transactions/data/plan-link.models';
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
 * row is. When the bank's row is that same transaction, only the bank's offer is shown.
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
  styleUrl: '../../bank/pages/row-offer.css',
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
  readonly existingPayment = input<{ amount: string; date: string } | null>(null);
  /** The transaction already recorded that the server suggests for this bill, if any. */
  readonly recorded = input<TransactionCandidate | null>(null);

  readonly paidFrom = output<{
    accountId: string;
    recordDebtPayment: boolean;
    bankMatchToken?: string;
    bankRowsDeclined?: boolean;
  }>();
  /** The suggested transaction already recorded was kept: link it, record nothing. */
  readonly recordedChosen = output<{ transactionId: string; recordDebtPayment: boolean }>();
  readonly useTransactionRequested = output<void>();
  readonly closed = output<void>();

  readonly form = this.fb.group({
    accountId: ['', [Validators.required]],
    recordDebt: [true],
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

  /** The transactions the bank's offer is showing: one of those is not offered twice. */
  protected readonly bankOffered = signal<readonly string[]>([]);
  protected readonly offersRecorded = computed(() => {
    const recorded = this.recorded();
    return recorded !== null && !this.bankOffered().includes(recorded.id);
  });
  /** Chosen when offered; "Record a new one" goes back to Paid from. */
  protected readonly keepRecorded = linkedSignal(() => this.recorded() !== null);
  protected readonly usingRecorded = computed(() => this.offersRecorded() && this.keepRecorded());
  /** The debt box needs something to record against: an account, or the transaction kept. */
  protected readonly debtAsked = computed(() =>
    this.hasAccounts() || this.usingRecorded() ? this.debtName() : null,
  );
  /** Money out, so its size: the sentence already says which way it went. */
  protected readonly recordedSize = computed(() => this.recorded()?.amount.replace(/^-/, '') ?? '');

  constructor() {
    this.form.controls.accountId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((id) => this.chosen.set(id));
    effect(() => {
      const accounts = this.accounts();
      const wanted = this.defaultAccountId();
      const fallback = accounts.length === 1 ? accounts[0].id : '';
      const accountId = accounts.some((account) => account.id === wanted) ? wanted : fallback;
      this.form.reset({ accountId, recordDebt: !this.existingPayment() });
      this.chosen.set(accountId);
      untracked(() => this.syncDebtBox());
    });
    // Ticked by default, but a payment needs an account or a transaction to name: with neither the
    // box is disabled and unticked, and ticks itself again once one is chosen.
    effect(() => {
      this.chosen();
      this.usingRecorded();
      untracked(() => this.syncDebtBox());
    });
  }

  private syncDebtBox(): void {
    const box = this.form.controls.recordDebt;
    if (!this.usingRecorded() && this.chosen() === '') {
      box.setValue(false, { emitEvent: false });
      box.disable({ emitEvent: false });
    } else if (box.disabled) {
      box.enable({ emitEvent: false });
      box.setValue(!this.existingPayment(), { emitEvent: false });
    }
  }

  protected submit(): void {
    if (this.busy() || this.bankLooking()) {
      return;
    }
    const recorded = this.recorded();
    if (this.usingRecorded() && recorded) {
      this.recordedChosen.emit({
        transactionId: recorded.id,
        recordDebtPayment: this.debtName() !== null && this.form.controls.recordDebt.value,
      });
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
      recordDebtPayment: this.debtName() !== null && this.form.controls.recordDebt.value,
    });
  }
}
