import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Account } from '../../accounts/data/account.models';
import { CheckSaid, checkedSaid } from '../../bank/data/bank-check';
import { Envelope } from '../../envelopes/data/envelope.models';
import { PlanCandidates } from '../data/plan-link.models';
import { isOutgoing, unsigned } from '../data/timeline';
import {
  Transaction,
  isSplit,
  splitsOf,
  tagsOf,
  transferGroupIdOf,
} from '../data/transaction.models';

/** A category the payee was filed under before, offered as a chip in *What was it?*. */
export interface PayeeCategory {
  readonly id: string;
  /** The name as the picker says it: `Bills → Utilities` for a child. */
  readonly label: string;
}

/** A *What was it?* chip was picked: file the row under that category. */
export interface CategoryPick {
  readonly transaction: Transaction;
  readonly categoryId: string;
}

/**
 * One transaction, and everything that can be done with it (transactions.md, *Redesign (A)*, "The
 * detail panel"). The page draws it as a side panel from 64 rem and as a bottom sheet below.
 *
 * Presentational: it reports what the person asked for, and the page calls the same endpoints the
 * row's buttons called before. A `VIEWER` sees the facts as text, with no control at all.
 */
@Component({
  selector: 'app-detail-panel',
  imports: [TranslatePipe, MoneyPipe, AvatarComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './detail-panel.component.html',
  styleUrl: './detail-panel.component.css',
})
export class DetailPanelComponent {
  protected readonly i18n = inject(I18nService);

  readonly transaction = input.required<Transaction>();
  /** The other leg, when the timeline drew a transfer as one row. */
  readonly partner = input<Transaction | null>(null);
  readonly account = input<Account | null>(null);
  readonly canWrite = input(false);
  /** The open envelopes of the row's month. */
  readonly envelopes = input<readonly Envelope[]>([]);
  /** The envelopes' currency, the household's: only spending in it goes in an envelope. */
  readonly envelopeCurrency = input('');
  readonly candidates = input<PlanCandidates | null>(null);
  readonly busy = input(false);
  /** Match is open: the projected question replaces the rows. */
  readonly matching = input(false);
  /** Up to two categories this payee was filed under before, for a writer; `[]` for none. */
  readonly payeeCategories = input<readonly PayeeCategory[]>([]);
  /**
   * The row is a card payment waiting for the bank account's side (`GET /api/bank-pairs`
   * `waiting`): the day Nightjar Budget asks about it if nothing matches. `null` otherwise.
   */
  readonly waitingAskFrom = input<string | null>(null);

  readonly back = output<void>();
  readonly editRequested = output<Transaction>();
  readonly categoriseRequested = output<Transaction>();
  readonly categoryPicked = output<CategoryPick>();
  readonly putInEnvelopeRequested = output<Transaction>();
  readonly matchRequested = output<Transaction>();
  readonly markClearedRequested = output<Transaction>();
  readonly pairRequested = output<Transaction>();
  readonly deleteRequested = output<Transaction>();
  readonly transferEditRequested = output<Transaction>();
  readonly splitRequested = output<Transaction>();
  readonly transferDeleteRequested = output<Transaction>();

  protected readonly row = computed(() => this.transaction());
  protected readonly split = computed(() => isSplit(this.row()));
  protected readonly isTransfer = computed(() => this.row().transfer);
  protected readonly isCorrection = computed(() => this.row().balanceCorrection === true);
  /** Rows 3–6 are for an ordinary row; a transfer leg or a correction has none of them. */
  protected readonly ordinary = computed(() => !this.isTransfer() && !this.isCorrection());
  protected readonly outgoing = computed(() => isOutgoing(this.row()));
  protected readonly transferGroupId = computed(() => transferGroupIdOf(this.row()));

  protected readonly title = computed(() => {
    const row = this.row();
    const partner = this.partner();
    if (row.transfer) {
      if (partner) {
        const into = this.outgoing() ? partner : row;
        return this.i18n.t('transactions.movedTo', { name: into.accountName });
      }
      return this.i18n.t(this.outgoing() ? 'transactions.transferOut' : 'transactions.transferIn');
    }
    if (row.balanceCorrection === true) {
      return this.i18n.t('transactions.balanceCorrection');
    }
    return row.payeeName ?? this.i18n.t('transactions.noPayee');
  });

  protected readonly amountShown = computed(() =>
    this.partner() ? unsigned(this.row().amount) : this.row().amount,
  );

  protected readonly where = computed(() => {
    const row = this.row();
    const lastFour = this.account()?.lastFour;
    const account = lastFour ? `${row.accountName} •${lastFour}` : row.accountName;
    return `${this.i18n.formatDayHeading(row.date)} · ${account}`;
  });

  /**
   * *"Synced from CITI · checked today at 4:01 AM."*: the bank by its own name (`bank.bankName`),
   * and the connection's last successful check (`bank.lastSyncedAt`). 0.9.1, owner request 5.
   */
  protected readonly syncedFrom = computed<CheckSaid>(() => {
    const bank = this.account()?.bank;
    const named = bank?.bankName?.trim();
    const name = named ? named : this.i18n.t('transactions.panel.yourBank');
    const checked = checkedSaid(
      bank?.lastSyncedAt ?? null,
      { date: (iso) => this.i18n.formatDate(iso), time: (iso) => this.i18n.formatTime(iso) },
      new Date(),
    );
    if (checked === null) {
      return { key: 'transactions.panel.syncedFrom', params: { bank: name } };
    }
    return {
      key:
        checked.key === 'bank.check.today'
          ? 'transactions.panel.syncedToday'
          : 'transactions.panel.syncedOn',
      params: { ...checked.params, bank: name },
    };
  });

  /** A card payment waiting for its bank side: the day it is asked about (`askFrom`), else null. */
  protected readonly waitingUntil = computed(() => {
    const askFrom = this.waitingAskFrom();
    return askFrom ? this.i18n.formatDate(askFrom) : null;
  });

  protected readonly categoryShown = computed(() => {
    const row = this.row();
    if (isSplit(row)) {
      return null;
    }
    if (!row.categoryName) {
      return this.i18n.t('transactions.needsCategory');
    }
    return row.categoryParentName
      ? this.i18n.t('transactions.categoryPath', {
          parent: row.categoryParentName,
          name: row.categoryName,
        })
      : row.categoryName;
  });

  /** The payee's earlier categories as chips: a writer's, on a row that has a payee. */
  protected readonly categoryChips = computed(() =>
    this.canWrite() && this.row().payeeId ? this.payeeCategories() : [],
  );

  protected pickCategory(categoryId: string): void {
    this.categoryPicked.emit({ transaction: this.row(), categoryId });
  }

  /** "Put in an envelope" is for spending that fulfils nothing yet, in the envelopes' currency. */
  protected readonly envelopeOffered = computed(() => {
    const row = this.row();
    return (
      this.ordinary() &&
      !row.investment &&
      this.outgoing() &&
      !row.bill &&
      !isSplit(row) &&
      row.currency === this.envelopeCurrency()
    );
  });

  protected readonly envelopeLine = computed(() => {
    const row = this.row();
    if (row.envelope) {
      return this.i18n.t('transactions.chip.envelope', { name: row.envelope.name });
    }
    const match = this.envelopes().find(
      (envelope) => envelope.categoryId !== null && envelope.categoryId === row.categoryId,
    );
    return match
      ? this.i18n.t('transactions.panel.envelopeLeft', {
          name: match.name,
          amount: this.i18n.formatMoney(match.remaining, match.currency),
        })
      : this.i18n.t('transactions.panel.chooseEnvelope');
  });

  /** Match is offered on a row nothing else has taken, in the household's currency. */
  protected readonly matchOffered = computed(() => {
    const row = this.row();
    return (
      this.ordinary() &&
      !row.investment &&
      !row.envelope &&
      !row.goal &&
      !row.cardItem &&
      (this.envelopeCurrency() === '' || row.currency === this.envelopeCurrency())
    );
  });

  protected readonly matchLine = computed(() => {
    const row = this.row();
    if (row.bill) {
      return this.i18n.t('transactions.chip.paidBill', { name: row.bill.name });
    }
    if (row.income) {
      return this.i18n.t('transactions.chip.received', { name: row.income.name });
    }
    if (row.debtPayment) {
      return this.i18n.t('transactions.chip.paidDebt', { name: row.debtPayment.name });
    }
    const found = this.candidates();
    if (this.outgoing()) {
      const bill = found?.bills.find((one) => one.suggested);
      return bill
        ? this.i18n.t('transactions.panel.looksLike', {
            name: bill.billName,
            date: this.i18n.formatDayHeading(bill.dueDate),
          })
        : this.i18n.t('transactions.panel.nothingDue');
    }
    // Money in (0.10.2): the suggestion, else the nearest paycheck the list holds, else one
    // already marked received this row could stand in for. "Nothing due" only when nothing is.
    const income = found?.income ?? [];
    const paycheck = income.find((one) => one.suggested) ?? income[0];
    if (paycheck) {
      return this.i18n.t(
        paycheck.suggested
          ? 'transactions.panel.looksLikePaycheck'
          : 'transactions.panel.nearestPaycheck',
        {
          name: paycheck.incomeSourceName,
          date: this.i18n.formatDayHeading(paycheck.payDate),
        },
      );
    }
    const received = found?.received?.[0];
    if (received) {
      return this.i18n.t('transactions.panel.receivedPaycheck', {
        name: received.incomeSourceName,
        date: this.i18n.formatDayHeading(received.payDate),
      });
    }
    return this.i18n.t('transactions.panel.nothingExpected');
  });

  /** "Match to a bill or debt" says what money in can be: a paycheck (0.10.2). */
  protected readonly matchLabel = computed(() =>
    this.outgoing() ? 'transactions.panel.match' : 'transactions.panel.matchIncome',
  );

  protected readonly extrasLine = computed(() => {
    const row = this.row();
    const parts = splitsOf(row).length;
    const tags = tagsOf(row).length;
    const said = [
      parts > 0 ? this.i18n.t('transactions.panel.parts', { count: parts }) : null,
      tags === 1
        ? this.i18n.t('transactions.panel.tagsOne')
        : tags > 1
          ? this.i18n.t('transactions.panel.tags', { count: tags })
          : null,
      row.note,
    ].filter((fact): fact is string => fact !== null && fact !== '');
    return said.length > 0 ? said.join(' · ') : this.i18n.t('transactions.panel.optional');
  });

  protected readonly pending = computed(() => this.row().status === 'PENDING');
}
