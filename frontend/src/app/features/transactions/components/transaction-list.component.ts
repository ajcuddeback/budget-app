import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DateOnlyPipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { CardCharge, localToday, unpaidAge } from '../../accounts/data/card.models';
import {
  Transaction,
  isSplit,
  needsCategory,
  splitsOf,
  tagsOf,
  transactionStatusKey,
  transferGroupIdOf,
} from '../data/transaction.models';

/** How many line categories a split row names before it says "+N". */
const SPLIT_NAMES_SHOWN = 2;

/**
 * The ledger.
 *
 * Presentational: it renders what it is given and reports what the person asked for.
 *
 * Three rules are visible in the template and are not incidental:
 *
 * - **An outflow is marked by more than colour.** Negative amounts get a class *and* the sign
 *   stays in the formatted figure, because colour alone fails for anybody who cannot distinguish
 *   it and for a printed page.
 * - **Amounts are never summed here.** The page total comes from the server and is `null` when a
 *   page mixes currencies (ADR-0022); this component has no addition in it at all.
 * - **"Needs a category" is a state, not a blank.** An uncategorised row says so, because it is
 *   the thing a person is meant to act on rather than an absence they should overlook.
 * - **A transfer leg is acted on as a pair, never on its own.** Editing or deleting one half is
 *   refused (`409 transfer-leg-not-separate`), so a transfer row's buttons report
 *   {@link transferEditRequested} and {@link transferDeleteRequested}, which the page takes to the
 *   transfer's own endpoints. It also reads as a transfer rather than as a payee-less spend: "No
 *   payee" on money moved between your own accounts looks like missing data, and it is not.
 */
@Component({
  selector: 'app-transaction-list',
  imports: [RouterLink, TranslatePipe, MoneyPipe, DateOnlyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './transaction-list.component.html',
  styleUrl: './transaction-list.component.css',
})
export class TransactionListComponent {
  readonly transactions = input.required<readonly Transaction[]>();
  readonly canWrite = input(false);
  /** The transaction a request is in flight for, so only its own buttons go quiet. */
  readonly busyId = input<string | null>(null);
  /** With one account in view the account column is noise, so the page can turn it off. */
  readonly showAccount = input(true);
  /** The envelopes' currency — the household's. Only spending in it can be put in an envelope. */
  readonly envelopeCurrency = input('');
  /** Card payments waiting for the bank's side (ADR-0082): said instead of "Needs a category". */
  readonly waitingIds = input<ReadonlySet<string>>(new Set());

  readonly editRequested = output<Transaction>();
  readonly deleteRequested = output<Transaction>();
  readonly categoriseRequested = output<Transaction>();
  /** "Mark cleared", on a pending row. The page sends only the status. */
  readonly markClearedRequested = output<Transaction>();
  /** Both carry the leg; the page resolves the pair it belongs to. */
  readonly transferEditRequested = output<Transaction>();
  readonly transferDeleteRequested = output<Transaction>();
  /** "This is a transfer…", on a row that is not one. Carries the row the person started from. */
  readonly pairRequested = output<Transaction>();
  /** "Split into two rows", on a transfer leg. The page resolves the pair and its version. */
  readonly splitRequested = output<Transaction>();
  readonly putInEnvelopeRequested = output<Transaction>();
  /** "Link to a bill" / "Link to a paycheck" (#112): opens the plan-link question for the row. */
  readonly planLinkRequested = output<Transaction>();

  protected isCorrection(transaction: Transaction): boolean {
    return transaction.balanceCorrection === true;
  }

  protected readonly isSplit = isSplit;
  protected readonly needsCategory = needsCategory;
  protected readonly tagsOf = tagsOf;

  /**
   * "Groceries, Household +1": the categories a split row's lines are filed under, each named
   * once, in the order entered. A line with no category is not named; the row says "Needs a
   * category" for it instead.
   */
  protected splitSummary(transaction: Transaction): { names: string; more: number } {
    const names: string[] = [];
    for (const line of splitsOf(transaction)) {
      if (line.categoryName !== null && !names.includes(line.categoryName)) {
        names.push(line.categoryName);
      }
    }
    return {
      names: names.slice(0, SPLIT_NAMES_SHOWN).join(', '),
      more: Math.max(0, names.length - SPLIT_NAMES_SHOWN),
    };
  }

  /**
   * "Add a category" is for an unsplit row with none. A split row's missing line is fixed from
   * Edit, where the lines are: one category cannot file several lines.
   */
  protected canCategorise(transaction: Transaction): boolean {
    return (
      !transaction.transfer &&
      !isSplit(transaction) &&
      // Money moved to or from an investment (#161) needs no category.
      !transaction.investment &&
      transaction.categoryId === null
    );
  }

  protected readonly statusKey = transactionStatusKey;

  /**
   * The transfer this leg belongs to, or `null` when the ledger has not said which.
   *
   * `TransactionResponse` does not carry `transferGroupId` yet, and a transfer cannot be addressed
   * without it — so the row offers no write buttons rather than buttons that would be refused.
   * See `transferGroupIdOf`.
   */
  protected groupId(transaction: Transaction): string | null {
    return transferGroupIdOf(transaction);
  }

  /** Which way this leg went, in words: the sign is the only record of it. */
  protected transferDirectionKey(transaction: Transaction): MessageKey {
    return this.outgoing(transaction) ? 'transactions.transferOut' : 'transactions.transferIn';
  }

  /** An outflow. Read from the sign, which is the only place the direction is recorded. */
  /**
   * "Put in envelope" is offered for spending that fulfils nothing yet: not a transfer, not money
   * arriving, not already in an envelope or paying a bill, and in the envelopes' currency. The
   * server refuses the rest; this only keeps the button off rows where it could not work.
   */
  protected canPutInEnvelope(transaction: Transaction): boolean {
    return (
      !transaction.transfer &&
      !transaction.investment &&
      this.outgoing(transaction) &&
      !transaction.envelope &&
      !transaction.bill &&
      // An envelope owns the whole of its row, so a split row is never put in one (rule 15).
      !isSplit(transaction) &&
      transaction.currency === this.envelopeCurrency()
    );
  }

  /**
   * The plan-link question is offered on an ordinary row nothing else has taken: not a transfer,
   * not in an envelope, not a goal's or a card item's, and in the household's currency. A row a bill
   * already counts is offered too, as "See bill link", so it can be unlinked. The server refuses the
   * rest; this only keeps the button off rows where it could not work.
   */
  protected canLinkToPlan(transaction: Transaction): boolean {
    return (
      !transaction.transfer &&
      !transaction.investment &&
      !transaction.envelope &&
      !transaction.goal &&
      !transaction.cardItem &&
      (this.envelopeCurrency() === '' || transaction.currency === this.envelopeCurrency())
    );
  }

  protected planLinkKey(transaction: Transaction): MessageKey {
    if (transaction.bill) {
      return 'planLink.open.linked';
    }
    if (transaction.income) {
      return 'planLink.open.linkedIncome';
    }
    return this.outgoing(transaction) ? 'planLink.open.bill' : 'planLink.open.income';
  }

  /** Today, as the list was made: an unpaid item's age is counted to it. */
  private readonly today = localToday();

  protected unpaidAge(date: string) {
    return unpaidAge(date, this.today);
  }

  protected chargeKey(charge: CardCharge): MessageKey {
    return charge === 'INTEREST' ? 'card.chargeInterest' : 'card.chargeAnnualFee';
  }

  /** The month a bill chip opens Bills & Income on. */
  protected periodOf(date: string): string {
    return date.slice(0, 7);
  }

  protected outgoing(transaction: Transaction): boolean {
    return transaction.amount.trimStart().startsWith('-');
  }
}
