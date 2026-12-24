/**
 * Cash back on a credit card (docs/features/money-flow.md, "Cash back", #148). Amounts are strings
 * in the card's currency, positive; every figure is the server's.
 */

/** One cash back: its ledger row's date and amount, and where the money went. */
export interface CashBack {
  id: string;
  cardAccountId: string;
  transactionId: string;
  date: string;
  amount: string;
  currency: string;
  accountId: string;
  accountName: string;
  /** A credit on the card itself; else a deposit into `accountName`. */
  statementCredit: boolean;
  /** Whether it wrote its row, which undo deletes; else it used one already there. */
  recordedTransaction: boolean;
  /** Whether the row is the bank's (or a statement's): undo then leaves the row. */
  fromBank: boolean;
}

/** A card's cash back section. */
export interface CashBackSummary {
  cardAccountId: string;
  currency: string;
  /** This calendar year; `lastYear` is the one before. */
  year: number;
  thisYear: string;
  lastYear: string;
  /** Percent (`"1.500"`), or `null` when none was given. */
  rate: string | null;
  /** `YYYY-MM`. */
  month: string;
  purchasesThisMonth: string;
  /** `rate` percent of this month's purchases: an estimate that moves no money. */
  estimateThisMonth: string | null;
  recent: CashBack[];
}

/** **Record cash back**. Without `depositAccountId` it is a statement credit. */
export interface RecordCashBackRequest {
  amount: string;
  date: string;
  depositAccountId?: string;
  bankMatchToken?: string;
  /** Shown a bank row, and recorded a new one instead (rule 28a). */
  bankRowsDeclined?: true;
}

/** Every card's cash back, this year and last (Insights). */
export interface CashBackReport {
  year: number;
  cards: CardCashBack[];
  totals: CashBackTotal[];
}

export interface CardCashBack {
  accountId: string;
  name: string;
  lastFour: string | null;
  archived: boolean;
  currency: string;
  thisYear: string;
  lastYear: string;
}

export interface CashBackTotal {
  currency: string;
  thisYear: string;
  lastYear: string;
}

/** The rate as a person reads it: `"1.500"` is `"1.5"`. */
export function plainRate(rate: string): string {
  return rate.includes('.') ? rate.replace(/0+$/, '').replace(/\.$/, '') : rate;
}
