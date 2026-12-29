import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiError } from '../../../core/api-error';
import { DateOnlyPipe, DateTimePipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent, ChipTone } from '../../../shared/components/chip.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { CheckFormatters, bankDataDay, lastCheckedSaid, nextCheckFact } from '../data/bank-check';
import { linkStatusLines } from '../data/bank-status';
import { BankConnection, BankLink, InvestmentLink } from '../data/bank.models';
import {
  CHIP_KEY,
  FLAG_KEY,
  StatusChip,
  lastFailureText,
  statusChip,
  statusDetail,
  syncBlockedBy,
} from '../data/bank-text';

const CHIP_TONE: Readonly<Record<StatusChip, ChipTone>> = {
  working: 'positive',
  paused: 'warning',
  failing: 'negative',
};

/**
 * One connection: its state in a chip, three facts (last checked, next check, how fresh the bank's
 * own data is), what can be done, and the accounts it keeps. Presentational; the page decides
 * nothing here beyond the role flags it passes in.
 */
@Component({
  selector: 'app-bank-connection-card',
  imports: [
    RouterLink,
    TranslatePipe,
    DateOnlyPipe,
    DateTimePipe,
    AvatarComponent,
    ChipComponent,
    ErrorAlertComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './connection-card.component.html',
  styleUrl: './connection-card.component.css',
})
export class BankConnectionCardComponent {
  readonly connection = input.required<BankConnection>();
  /** `false` when the server has no key or the switch is off: only Disconnect is offered (rule 1). */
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
  protected readonly empty = computed(
    () =>
      this.connection().links.length === 0 &&
      this.investments().length === 0 &&
      this.loans().length === 0,
  );

  protected readonly flagKey = FLAG_KEY;
  protected readonly loanFlagKey: Readonly<
    Record<'MISSING' | 'CURRENCY_MISMATCH' | 'NOT_RECORDED', MessageKey>
  > = {
    MISSING: 'bank.loan.flag.MISSING',
    CURRENCY_MISMATCH: 'bank.loan.flag.CURRENCY_MISMATCH',
    NOT_RECORDED: 'bank.loan.flag.NOT_RECORDED',
  };
  protected readonly investFlagKey: Readonly<
    Record<'MISSING' | 'CURRENCY_MISMATCH' | 'NEGATIVE_BALANCE' | 'NOT_RECORDED', MessageKey>
  > = {
    MISSING: 'bank.investment.flag.MISSING',
    CURRENCY_MISMATCH: 'bank.investment.flag.CURRENCY_MISMATCH',
    NEGATIVE_BALANCE: 'bank.investment.flag.NEGATIVE_BALANCE',
    NOT_RECORDED: 'bank.investment.flag.NOT_RECORDED',
  };

  private readonly i18n = inject(I18nService);
  private readonly formats: CheckFormatters = {
    date: (iso) => this.i18n.formatDate(iso),
    time: (iso) => this.i18n.formatTime(iso),
  };

  protected readonly chip = computed(() => statusChip(this.connection()));
  protected readonly chipKey = computed(() => CHIP_KEY[this.chip()]);
  protected readonly chipTone = computed<ChipTone>(() => CHIP_TONE[this.chip()]);
  protected readonly lastChecked = computed(() =>
    lastCheckedSaid(this.connection().lastSyncAt, this.formats, new Date()),
  );
  protected readonly nextCheck = computed(() =>
    nextCheckFact(this.connection(), this.formats, new Date()),
  );
  protected readonly dataDay = computed(() => bankDataDay(this.connection()));
  /** Each linked account's status line: the bank gone quiet, or its pending charges (#184). */
  protected readonly linkStatus = computed(() => {
    const f = {
      date: (iso: string) => this.i18n.formatDate(iso),
      yourBank: this.i18n.t('bank.status.yourBank'),
    };
    return new Map(this.connection().links.map((link) => [link.id, linkStatusLines(link, f)]));
  });

  protected readonly detail = computed(() => statusDetail(this.connection()));
  protected readonly lastFailure = computed(() => lastFailureText(this.connection()));
  protected readonly blocked = computed(() => syncBlockedBy(this.connection()));
  protected readonly suspended = computed(() => this.connection().status === 'SUSPENDED');
}
