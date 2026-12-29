import { debtBoxDebt, debtBoxTicked, knownOnTheLoan } from '../../../core/debt-box';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account } from '../../accounts/data/account.models';
import { ExistingPayment, TransactionCandidate } from '../../transactions/data/plan-link.models';
import { Bill, BillOccurrence } from '../data/bills.models';

/**
 * "Use a transaction already recorded" (#112): settle an unpaid occurrence with money-out that is
 * already in the ledger, instead of recording a second payment beside it.
 *
 * The page supplies the rows (near the due date, and nothing a plan item already owns). Choosing
 * one only reports it: the server marks the occurrence paid from that transaction as it stands, so
 * no amount is typed or computed here. Presentational.
 */
@Component({
  selector: 'app-use-transaction',
  imports: [TranslatePipe, MoneyPipe, DateOnlyPipe, ModalDirective, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './use-transaction.component.html',
  styleUrl: './use-transaction.component.css',
})
export class UseTransactionComponent {
  readonly bill = input.required<Bill>();
  readonly occurrence = input.required<BillOccurrence>();
  readonly transactions = input.required<readonly TransactionCandidate[]>();
  /** More were found than the 50 shown. */
  readonly truncated = input(false);
  readonly accounts = input<readonly Account[]>([]);
  readonly accountId = input('');
  readonly loading = input(false);
  /** The server's answer to "ask about the debt?"; undefined from an old server. */
  readonly debtPrompt = input<boolean | undefined>(undefined);
  readonly existingPayment = input<ExistingPayment | null>(null);
  readonly currency = input('');
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  /** `recordDebt` is undefined when no debt box was shown (0.8.2: absent pays when certain). */
  readonly chosen = output<{
    transaction: TransactionCandidate;
    recordDebt?: boolean;
    /** Ticked past "already logged" (0.8.2): a second payment, on purpose. */
    secondDebtPayment?: boolean;
  }>();
  readonly accountChanged = output<string>();
  readonly closed = output<void>();

  /**
   * The debt this bill pays off, asked about when the server says so. An old server says nothing:
   * then only an unpaid occurrence is asked, since it refuses the flag on a paid one.
   */
  protected readonly debtName = computed(() => {
    const ask = this.debtPrompt() ?? !this.occurrence().paidWithoutTransaction;
    return ask && !this.loading() ? debtBoxDebt(this.bill()) : null;
  });
  /**
   * The payment already on the loan beside the box: the date's own, else the one the suggested
   * row's link would find (0.8.2), so the box starts as that row's link would want it.
   */
  protected readonly logged = computed<ExistingPayment | null>(
    () =>
      this.existingPayment() ??
      this.transactions().find((one) => one.suggestedBy)?.existingPayment ??
      null,
  );
  /** Unticked when a payment already logged is this one; as with none when it only may be. */
  protected readonly recordDebt = linkedSignal(() => debtBoxTicked(true, this.logged()));
  /** The person set the box themselves. */
  private readonly debtSet = signal(false);

  protected setRecordDebt(ticked: boolean): void {
    this.recordDebt.set(ticked);
    this.debtSet.set(true);
  }

  protected choose(transaction: TransactionCandidate): void {
    if (this.debtName() === null) {
      this.chosen.emit({ transaction });
      return;
    }
    const ticked = this.recordDebt();
    // A second payment only when the person ticked the box with "already logged" in view.
    const second =
      ticked &&
      (knownOnTheLoan(this.logged()) !== null ||
        (this.debtSet() && knownOnTheLoan(transaction.existingPayment) !== null));
    this.chosen.emit({
      transaction,
      recordDebt: ticked,
      ...(second ? { secondDebtPayment: true } : {}),
    });
  }

  protected pickAccount(event: Event): void {
    this.accountChanged.emit((event.target as HTMLSelectElement).value);
  }
}
