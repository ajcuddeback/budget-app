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

/**
 * "Which account paid this?": the row and its candidates, closest date first. `IS_TRANSFER` (2026-12-30)
 * is money that left a bank account with its one candidate in another: "Is this a transfer to
 * {account}?". Absent from an older server, which reads as `WHICH_ACCOUNT`.
 */
export interface BankPairQuestion {
  row: BankPairRow;
  candidates: readonly BankPairRow[];
  kind?: 'WHICH_ACCOUNT' | 'IS_TRANSFER';
}

/**
 * A card payment with nothing to match: waiting until `askFrom`, then asked about. `side` (2026-12-30)
 * is `BANK` for a bank's row waiting for the linked card's side, which is never asked about; absent
 * from an older server, which reads as `CARD`.
 */
export interface BankPairWaiting {
  row: BankPairRow;
  state: 'WAITING' | 'ASK';
  askFrom: string;
  side?: 'CARD' | 'BANK';
}

/** Whether a question is "Is this a transfer to {account}?" with its one candidate. */
export function isTransferQuestion(question: BankPairQuestion): boolean {
  return question.kind === 'IS_TRANSFER' && question.candidates.length === 1;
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
