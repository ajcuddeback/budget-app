import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, DateTimePipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { CheckFormatters, CheckSaid, checkedSaid, nextCheckSaid } from '../data/bank-check';
import { quietLines } from '../data/bank-status';
import { BankConnection, BankLink, InvestmentLink } from '../data/bank.models';
import {
  FLAG_KEY,
  STATUS_KEY,
  lastFailureText,
  statusDetail,
  syncBlockedBy,
} from '../data/bank-text';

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
  readonly error = input<ApiError | null>(null);
  readonly reconnecting = input(false);

  readonly syncRequested = output<void>();
  readonly resumeRequested = output<void>();
  readonly reconnectRequested = output<void>();
  readonly disconnectRequested = output<void>();
  readonly dismissRequested = output<BankLink>();
  /** Stop tracking a bank account as an investment (#99). */
  readonly untrackRequested = output<InvestmentLink>();

  protected readonly investments = computed(() => this.connection().investments ?? []);
  /** Bank loans kept as debts (#165); none from an older server. */
  protected readonly loans = computed(() => this.connection().loans ?? []);
  protected readonly loanFlagKey: Readonly<
    Record<'MISSING' | 'CURRENCY_MISMATCH' | 'NOT_RECORDED', MessageKey>
  > = {
    MISSING: 'bank.loan.flag.MISSING',
    CURRENCY_MISMATCH: 'bank.loan.flag.CURRENCY_MISMATCH',
    NOT_RECORDED: 'bank.loan.flag.NOT_RECORDED',
  };

  protected readonly statusKey = STATUS_KEY;
  protected readonly flagKey = FLAG_KEY;
  protected readonly investFlagKey: Readonly<
    Record<'MISSING' | 'CURRENCY_MISMATCH' | 'NEGATIVE_BALANCE' | 'NOT_RECORDED', MessageKey>
  > = {
    MISSING: 'bank.investment.flag.MISSING',
    CURRENCY_MISMATCH: 'bank.investment.flag.CURRENCY_MISMATCH',
    NEGATIVE_BALANCE: 'bank.investment.flag.NEGATIVE_BALANCE',
    NOT_RECORDED: 'bank.investment.flag.NOT_RECORDED',
  };

  protected readonly banks = computed(() =>
    [
      ...new Set([
        ...this.connection().links.map((link) => link.bankName),
        ...(this.connection().investments ?? []).map((link) => link.bankName),
        ...(this.connection().loans ?? []).map((link) => link.bankName),
      ]),
    ].join(', '),
  );
  private readonly i18n = inject(I18nService);
  private readonly formats: CheckFormatters = {
    date: (iso) => this.i18n.formatDate(iso),
    time: (iso) => this.i18n.formatTime(iso),
  };

  /** When Budget Owl last reached the bank, and when the schedule tries next (#174). */
  protected readonly checked = computed(() =>
    checkedSaid(this.connection().lastSuccessAt, this.formats, new Date()),
  );
  protected readonly nextCheck = computed(() =>
    nextCheckSaid(this.connection().nextCheckAt, this.formats, new Date()),
  );

  /** "Chase hasn't sent anything new since Dec 25." and what to do (rule 33f), per quiet link. */
  protected readonly quiet = computed(() => {
    const said = new Map<string, readonly CheckSaid[]>();
    for (const link of this.connection().links) {
      if (link.quietSince) {
        said.set(
          link.id,
          quietLines(link.bankName, link.quietSince, {
            date: (iso) => this.i18n.formatDate(iso),
            yourBank: this.i18n.t('bank.status.yourBank'),
          }),
        );
      }
    }
    return said;
  });
  protected readonly detail = computed(() => statusDetail(this.connection()));
  protected readonly lastFailure = computed(() => lastFailureText(this.connection()));
  protected readonly blocked = computed(() => syncBlockedBy(this.connection()));
  protected readonly suspended = computed(() => this.connection().status === 'SUSPENDED');
  protected readonly failing = computed(() => this.connection().status !== 'OK');
}
