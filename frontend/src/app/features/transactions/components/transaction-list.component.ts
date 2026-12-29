import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconName } from '../../../shared/components/icons.generated';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { compareAmounts } from '../../../core/money';
import { currentDate, shiftDate } from '../../../core/period';
import {
  NO_SIGNALS,
  RowChip,
  RowSignals,
  TimelineItem,
  dayWord,
  isOutgoing,
  rowChip,
  timelineDays,
  unsigned,
} from '../data/timeline';
import { Transaction, tagsOf } from '../data/transaction.models';

/** A day's total as the server sent it: a signed decimal string and its currency. */
export interface DayFigure {
  readonly total: string;
  readonly currency: string;
}

/**
 * The ledger as a day-grouped timeline (transactions.md, *Redesign (A)*).
 *
 * Presentational: every row is one button that reports which transaction was chosen; what can be
 * done with it lives in the detail panel. Three rules are visible here and are not incidental:
 *
 * - **Amounts are never summed.** A day's total is the server's (`dayTotals`), or there is none.
 * - **One chip per row**, the first rung of {@link rowChip} that applies.
 * - **A transfer is one row** when both legs are on the page and the list is not narrowed to one
 *   account; otherwise each leg shows alone with its sign.
 */
@Component({
  selector: 'app-transaction-list',
  imports: [TranslatePipe, MoneyPipe, AvatarComponent, ChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './transaction-list.component.html',
  styleUrl: './transaction-list.component.css',
})
export class TransactionListComponent {
  private readonly i18n = inject(I18nService);

  readonly transactions = input.required<readonly Transaction[]>();
  readonly signals = input<RowSignals>(NO_SIGNALS);
  /** With one account in view the account name is noise, and the legs of a transfer stay apart. */
  readonly showAccount = input(true);
  readonly selectedId = input<string | null>(null);
  /** The server's day totals by date; a day with none (mixed currencies, older server) draws none. */
  readonly dayTotals = input<ReadonlyMap<string, DayFigure>>(new Map());

  readonly opened = output<Transaction>();

  protected readonly days = computed(() => timelineDays(this.transactions(), this.showAccount()));

  private readonly today = currentDate();
  private readonly yesterday = shiftDate(this.today, -1);

  protected dayHeading(date: string): string {
    const shown = this.i18n.formatDayHeading(date);
    const word = dayWord(date, this.today, this.yesterday);
    return word === null
      ? shown
      : this.i18n.t('transactions.dayHeading', { word: this.i18n.t(word), date: shown });
  }

  /** Money in on the day reads `+`, as a row's does; out keeps its minus; zero has no sign. */
  protected dayTotalSign(figure: DayFigure): string {
    return compareAmounts(figure.total, '0') === 1 ? '+' : '';
  }

  protected itemId(item: TimelineItem): string {
    return item.kind === 'row' ? item.row.id : item.out.id;
  }

  protected chipOf(row: Transaction): RowChip | null {
    return rowChip(row, this.signals());
  }

  protected title(row: Transaction): string {
    if (row.balanceCorrection === true) {
      return this.i18n.t('transactions.balanceCorrection');
    }
    if (row.transfer) {
      return this.i18n.t(isOutgoing(row) ? 'transactions.transferOut' : 'transactions.transferIn');
    }
    return row.payeeName ?? this.i18n.t('transactions.noPayee');
  }

  /** The meta line, one fact an item; tags are drawn after it as chips. */
  protected meta(row: Transaction, chip: RowChip | null): string[] {
    const facts: string[] = [];
    if (row.balanceCorrection === true) {
      facts.push(this.i18n.t('transactions.balanceCorrectionHint'));
    } else if (row.transfer) {
      facts.push(this.i18n.t('transactions.betweenAccounts'));
    } else if (chip === null && row.categoryName) {
      facts.push(
        row.categoryParentName
          ? this.i18n.t('transactions.categoryPath', {
              parent: row.categoryParentName,
              name: row.categoryName,
            })
          : row.categoryName,
      );
    }
    if (this.showAccount()) {
      facts.push(row.accountName);
    }
    if (row.status === 'PENDING') {
      facts.push(this.i18n.t('transactions.status.PENDING'));
    }
    if (this.signals().matched.has(row.id)) {
      facts.push(this.i18n.t('transactions.matchedByOwl'));
    }
    if (row.note) {
      facts.push(row.note);
    }
    return facts;
  }

  protected readonly tagsOf = tagsOf;
  protected readonly isOutgoing = isOutgoing;
  protected readonly unsigned = unsigned;

  protected chipText(chip: RowChip): string {
    return this.i18n.t(chip.key, chip.params);
  }

  /** "Greenfield Market, minus $92.15, needs a category, today". */
  protected rowLabel(row: Transaction, chip: RowChip | null): string {
    const money = this.i18n.formatMoney(unsigned(row.amount), row.currency);
    const amount = row.transfer
      ? money
      : this.i18n.t(isOutgoing(row) ? 'transactions.minus' : 'transactions.plus', {
          amount: money,
        });
    const word = dayWord(row.date, this.today, this.yesterday);
    const date = word === null ? this.i18n.formatDayHeading(row.date) : this.i18n.t(word);
    const payee = this.title(row);
    const said =
      chip === null
        ? this.i18n.t('transactions.rowSaidPlain', { payee, amount, date })
        : this.i18n.t('transactions.rowSaid', { payee, amount, chip: this.chipText(chip), date });
    // Rule 33d: brought in by the bank since this person last looked.
    return row.newFromBank ? `${said}, ${this.i18n.t('transactions.newFromBank.said')}` : said;
  }

  protected transferLabel(out: Transaction, into: Transaction): string {
    return [
      this.i18n.t('transactions.movedTo', { name: into.accountName }),
      this.i18n.formatMoney(unsigned(out.amount), out.currency),
      this.i18n.t('transactions.transferPath', { from: out.accountName, to: into.accountName }),
    ].join(', ');
  }

  /** A transfer leg draws `repeat`, a correction a pencil; anything else its category or initials. */
  protected avatarIcon(row: Transaction): IconName | null {
    if (row.transfer) {
      return 'repeat';
    }
    return row.balanceCorrection === true ? 'pencil' : null;
  }
}
