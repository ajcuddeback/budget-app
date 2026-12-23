import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, DateTimePipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { BankConnection, BankLink } from '../data/bank.models';
import { FLAG_KEY, STATUS_KEY, statusDetail, syncBlockedBy } from '../data/bank-text';

/**
 * One connection: its state in words, when it last synced, its linked accounts and what can be
 * done. Presentational; the page decides nothing here beyond the role flags it passes in.
 */
@Component({
  selector: 'app-bank-connection-card',
  imports: [RouterLink, TranslatePipe, MoneyPipe, DateOnlyPipe, DateTimePipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './connection-card.component.html',
  styleUrl: './connection-card.component.css',
})
export class BankConnectionCardComponent {
  readonly connection = input.required<BankConnection>();
  /** `false` when the server has no key: only Disconnect is offered (rule 1). */
  readonly configured = input(true);
  readonly isOwner = input(false);
  readonly canWrite = input(false);
  readonly acknowledged = input(true);
  readonly busy = input(false);
  readonly syncing = input(false);
  /** Set after the server refused Sync now for the limit (rule 14): the wait, in words. */
  readonly retryIn = input<string | null>(null);
  readonly error = input<ApiError | null>(null);
  readonly reconnecting = input(false);

  readonly syncRequested = output<void>();
  readonly resumeRequested = output<void>();
  readonly reconnectRequested = output<void>();
  readonly disconnectRequested = output<void>();
  readonly dismissRequested = output<BankLink>();

  protected readonly statusKey = STATUS_KEY;
  protected readonly flagKey = FLAG_KEY;

  protected readonly banks = computed(() =>
    [...new Set(this.connection().links.map((link) => link.bankName))].join(', '),
  );
  protected readonly detail = computed(() => statusDetail(this.connection()));
  protected readonly blocked = computed(() => syncBlockedBy(this.connection()));
  protected readonly suspended = computed(() => this.connection().status === 'SUSPENDED');
  protected readonly failing = computed(() => this.connection().status !== 'OK');
}
