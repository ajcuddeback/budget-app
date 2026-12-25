/**
 * Card payments and transfers matched between bank-linked accounts (ADR-0082,
 * docs/features/bank-connections.md rule 28c). Amounts are decimal strings, signed.
 */
export interface BankPairRow {
  transactionId: string;
  accountId: string;
  accountName: string;
  date: string;
  amount: string;
  currency: string;
  payeeName: string | null;
  note: string | null;
}

/** One pair the matcher made on its own. `amount` is what arrived, positive. */
export interface BankPairNotice {
  id: string;
  transferGroupId: string;
  amount: string;
  currency: string;
  cardPayment: boolean;
  from: BankPairRow;
  to: BankPairRow;
  createdAt: string;
}

/** "Which account paid this?": the row and its candidates, closest date first. */
export interface BankPairQuestion {
  row: BankPairRow;
  candidates: readonly BankPairRow[];
}

/** A card payment with nothing to match: waiting until `askFrom`, then asked about. */
export interface BankPairWaiting {
  row: BankPairRow;
  state: 'WAITING' | 'ASK';
  askFrom: string;
}

export interface BankPairOverview {
  paired: readonly BankPairNotice[];
  questions: readonly BankPairQuestion[];
  waiting: readonly BankPairWaiting[];
}

export type BankPairAnswer = 'PAIR' | 'NONE' | 'OUTSIDE';

export interface BankPairAnswered {
  answer: BankPairAnswer;
  transferGroupId: string | null;
}

/** What a server without the matcher (a release behind) has: nothing. */
export const NO_PAIRS: BankPairOverview = { paired: [], questions: [], waiting: [] };
