import { HoldingsRange } from './investment.models';

/** Which way money moved between an account and an investment (#161). */
export type MoveKind = 'CONTRIBUTION' | 'WITHDRAWAL';

/**
 * What money moved does to the investment's value (ADR-0079): the bank's figure is the value
 * (`FROM_BANK`), a value entry follows the money (`VALUE_ENTRY`), or the cash line does
 * (`CASH_LINE`).
 */
export type ValueRule = 'FROM_BANK' | 'VALUE_ENTRY' | 'CASH_LINE';

/** One move. `amount` is positive, in the investment's currency. */
export interface Move {
  id: string;
  assetId: string;
  transactionId: string;
  kind: MoveKind;
  date: string;
  amount: string;
  currency: string;
  accountId: string;
  accountName: string;
  /** The move wrote the account's row, so undo deletes it. */
  recordedTransaction: boolean;
  filedBy: 'PERSON' | 'RULE';
  fromBank: boolean;
  valueRule: ValueRule;
  valueChanged: boolean;
}

/**
 * The investment's money in and out over a range, and its growth, worked out by the server:
 * `growth = (valueAtEnd − valueAtStart) − (putIn − takenOut)`. `growth` is `null` with no value at
 * one end.
 */
export interface Moves {
  assetId: string;
  currency: string;
  range: HoldingsRange;
  from: string;
  to: string;
  putIn: string;
  takenOut: string;
  valueAtStart: string | null;
  valueAtEnd: string | null;
  growth: string | null;
  valueRule: ValueRule;
  moves: Move[];
  count: number;
}

export interface RecordMoveRequest {
  kind: MoveKind;
  accountId: string;
  amount: string;
  date: string;
  note?: string;
  bankMatchToken?: string;
  bankRowsDeclined?: boolean;
}

/** Which sentence says what this investment's value does when money moves (ADR-0079). */
export function valueRuleKey(rule: ValueRule) {
  switch (rule) {
    case 'FROM_BANK':
      return 'moves.rule.FROM_BANK' as const;
    case 'CASH_LINE':
      return 'moves.rule.CASH_LINE' as const;
    default:
      return 'moves.rule.VALUE_ENTRY' as const;
  }
}

/** Whether a growth figure is below zero, read from its text: never through a float. */
export function isNegative(amount: string | null): boolean {
  return amount !== null && amount.trim().startsWith('-');
}
