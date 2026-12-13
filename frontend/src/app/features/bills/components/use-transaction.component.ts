import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { Account } from '../../accounts/data/account.models';
import { TransactionCandidate } from '../../transactions/data/plan-link.models';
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
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly chosen = output<{ transaction: TransactionCandidate; recordDebt: boolean }>();
  readonly accountChanged = output<string>();
  readonly closed = output<void>();

  /** The debt this bill pays off, asked about as the weekly check-in asks it. */
  protected readonly debtName = computed(() =>
    // An occurrence already paid is filled in, never given a second debt payment (#115).
    this.occurrence().paidWithoutTransaction ? null : (this.bill().debtName ?? null),
  );
  protected readonly recordDebt = signal(false);

  protected choose(transaction: TransactionCandidate): void {
    this.chosen.emit({ transaction, recordDebt: this.debtName() !== null && this.recordDebt() });
  }

  protected pickAccount(event: Event): void {
    this.accountChanged.emit((event.target as HTMLSelectElement).value);
  }
}
