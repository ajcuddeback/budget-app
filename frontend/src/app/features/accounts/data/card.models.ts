import type { PlannedExtraCount } from './card-payment.models';
import { addAmounts, compareAmounts } from '../../../core/money';
import { CreditUsage } from '../../../shared/credit-usage';

/** What a charge logged on a card is. The word for it is the client's, never the server's. */
export type CardCharge = 'INTEREST' | 'ANNUAL_FEE';

/** One unpaid card item, as `GET /api/accounts/{id}/card` lists it, oldest first. */
export interface CardItem {
  transactionId: string;
  /** `YYYY-MM-DD`: its age is counted from this. */
  date: string;
  payeeName: string | null;
  note: string | null;
  charge: CardCharge | null;
  /** The transaction's own amount, negative. */
  amount: string;
  /** What is still owed on it, positive. Less than `-amount` when a payment paid part of it. */
  owed: string;
}

/** A payment into the card. Deleting its transfer is the undo. */
export interface CardPayment {
  transferGroupId: string;
  transactionId: string;
  date: string;
  amount: string;
  currency: string;
  fromAccountId: string;
  fromAccountName: string | null;
  itemsPaid: number;
  /**
   * The lump sum this payment was part of (#66), or `null` for a payment of one card. Absent from
   * a server a release behind, which has no lump sums.
   */
  groupId?: string | null;
  /**
   * What this payment counts toward the month's planned extra (#172), or `null`. Absent from a
   * server a release behind.
   */
  plannedExtra?: PlannedExtraCount | null;
}

/** A card's page (docs/features/money-flow.md, "Card items"). Amounts in `currency`. */
export interface Card {
  accountId: string;
  name: string;
  lastFour: string | null;
  archived: boolean;
  currency: string;
  /** Its balance the other way up: positive while it owes, negative in credit. */
  owed: string;
  creditLimit: string | null;
  /** Owed ÷ limit to four places (`"0.3450"`), or `null` without a limit. */
  utilization: string | null;
  statementDay: number | null;
  dueDay: number | null;
  apr: string | null;
  unpaidTotal: string;
  unpaidCount: number;
  items: CardItem[];
  /** More unpaid items exist than `items` lists. */
  itemsTruncated: boolean;
  payments: CardPayment[];
  /** The debt this card was added to the plan as, or `null`. */
  debtId: string | null;
  /**
   * What arrived in this and last calendar month (#66), and the minimum and next due date when
   * known. All absent from a server a release behind, where the figures are simply not drawn.
   */
  paidThisMonth?: string;
  paidLastMonth?: string;
  minimumPayment?: string | null;
  /** `YYYY-MM-DD`. */
  nextDueDate?: string | null;
  /**
   * How much of the limit is used, with the available credit and the household's level (#64,
   * #31), or `null` without a limit. Absent from a server a release behind: nothing new is drawn.
   */
  usage?: CreditUsage | null;
  /**
   * The debt a payment into this card pays down (#172): its ledger debt, else the tracked debt a
   * payment is logged on; `null` for none. Pay a card offers that debt's planned extra. Absent from
   * a server a release behind.
   */
  paysDebtId?: string | null;
}

export interface PayCardRequest {
  fromAccountId: string;
  /** Unsigned, a string (ADR-0006). */
  amount: string;
  date: string;
  itemIds: string[];
  /** The bank's rows to use for legs of this payment (rule 30). */
  bankMatchTokens?: string[];
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
}

export interface CardChargeRequest {
  kind: CardCharge;
  amount: string;
  date: string;
}

export interface AddCardToPlanRequest {
  minimumPayment: string;
  /** Omitted to take the card's own APR. */
  apr?: string;
}

/**
 * Which items an amount pays in full, oldest first (Decision 3): each one it still covers is
 * ticked, and the first one it cannot cover stops the run, because the server gives what is left
 * over to the oldest unticked item.
 */
export function ticksFor(items: readonly CardItem[], amount: string): Set<string> {
  const ticked = new Set<string>();
  let used = '0';
  for (const item of items) {
    const next = addAmounts([used, item.owed]);
    if (next === null || (compareAmounts(next, amount) ?? 1) > 0) {
      break;
    }
    ticked.add(item.transactionId);
    used = next;
  }
  return ticked;
}

/** What the ticked items owe between them, or `null` if a figure is not an amount. */
export function tickedTotal(
  items: readonly CardItem[],
  ticked: ReadonlySet<string>,
): string | null {
  return addAmounts(
    items.filter((item) => ticked.has(item.transactionId)).map((item) => item.owed),
  );
}

/**
 * Whole days from an item's date to today, both `YYYY-MM-DD` in the person's calendar. Never
 * negative: an item dated tomorrow by someone east of here is 0 days old, not -1.
 */
export function ageInDays(date: string, today: string): number {
  const days = Math.round(
    (Date.parse(`${today}T00:00:00Z`) - Date.parse(`${date}T00:00:00Z`)) / 86_400_000,
  );
  return Number.isFinite(days) ? Math.max(0, days) : 0;
}

/** Today as `YYYY-MM-DD` in the person's own calendar: an age is a calendar question. */
export function localToday(now = new Date()): string {
  return `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
}

export type CardAgeKey = 'card.unpaidToday' | 'card.unpaidOneDay' | 'card.unpaidDays';

/** "Unpaid 6 days" for an item spent on `date`: the key and its parameter. */
export function unpaidAge(
  date: string,
  today: string,
): { key: CardAgeKey; params: { days: number } } {
  const days = ageInDays(date, today);
  return {
    key: days === 0 ? 'card.unpaidToday' : days === 1 ? 'card.unpaidOneDay' : 'card.unpaidDays',
    params: { days },
  };
}
