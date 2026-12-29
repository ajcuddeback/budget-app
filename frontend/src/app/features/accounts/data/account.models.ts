import { MessageKey } from '../../../core/i18n/messages';
import type { Transaction } from '../../transactions/data/transaction.models';

/**
 * What kind of place the money sits in. A closed set the server also enforces — an unknown value
 * is a `400` at the edge and a `CHECK` violation in the database (docs/features/accounts.md).
 */
export const ACCOUNT_TYPES = ['CHECKING', 'SAVINGS', 'CREDIT_CARD', 'CASH', 'INVESTMENT'] as const;

export type AccountType = (typeof ACCOUNT_TYPES)[number];

const ACCOUNT_TYPE_KEY: Readonly<Record<AccountType, MessageKey>> = {
  CHECKING: 'accounts.type.CHECKING',
  SAVINGS: 'accounts.type.SAVINGS',
  CREDIT_CARD: 'accounts.type.CREDIT_CARD',
  CASH: 'accounts.type.CASH',
  INVESTMENT: 'accounts.type.INVESTMENT',
};

export function isAccountType(value: string): value is AccountType {
  return (ACCOUNT_TYPES as readonly string[]).includes(value);
}

/**
 * The label for a type, typed so a template cannot ask for one that does not exist.
 *
 * A type this client has never heard of is a newer server, not a bug: it gets a neutral word
 * rather than a `SCREAMING_SNAKE` code or a blank cell.
 */
export function accountTypeKey(type: string): MessageKey {
  return isAccountType(type) ? ACCOUNT_TYPE_KEY[type] : 'accounts.type.unknown';
}

/**
 * One account, exactly as `AccountResponse` sends it.
 *
 * **`openingBalance` and `balance` are strings and stay strings** (ADR-0006). They are also *not
 * the same field*: `balance` is `openingBalance` plus the account's transaction total, computed on
 * the server. They are equal only because no transactions exist yet, and code that assumes they
 * always will breaks silently the moment slice 5 lands.
 *
 * **`name` and `lastFour` arrive separately and are never pre-joined.** The client composes
 * `name •1234` through a translated template, because a joined label cannot be re-ordered for a
 * right-to-left locale (ADR-0023, ADR-0028).
 */
export interface Account {
  id: string;
  name: string;
  /** Four digits, or `null`. Display sugar for telling two cards at one bank apart (ADR-0028). */
  lastFour: string | null;
  type: AccountType;
  /** The account's own ISO-4217 code. Never a converted one (ADR-0022). */
  currency: string;
  openingBalance: string;
  balance: string;
  archived: boolean;
  createdAt: string;
  updatedAt: string;
  /** What a `PATCH` must send back, or the optimistic lock cannot work. */
  version: number;
  /**
   * Whether the account has no transactions — the one fact that decides whether deleting it is
   * allowed and whether its currency is still changeable.
   *
   * The server sends it on every account. It reads `true` for all of them today, because there is
   * no transaction table yet — a fact about the data, not about the code.
   *
   * Optional on this type because it is the client's contract with a server that might be older
   * than it is, and {@link isKnownToHaveHistory} treats an absent value as "no history known".
   * Never infer it from `balance === openingBalance`: those two are deliberately different fields,
   * an account whose transactions net to zero still has history, and that comparison would start
   * lying at the moment it mattered.
   */
  empty?: boolean;
  /**
   * A card's optional terms (docs/features/money-flow.md, "Card items"), `null` when not set and
   * on any other type. The limit is an amount string and `apr` a percentage string. Absent from an
   * older server.
   */
  creditLimit?: string | null;
  statementDay?: number | null;
  dueDay?: number | null;
  apr?: string | null;
  /** Only on an account linked to a bank account; absent from an older server. */
  bank?: AccountBank;
  /**
   * The date of the newest transaction, a balance correction included (redesign API gap 3); `null`
   * while there is none. Absent from a server a release behind: the *By hand* chip then has no date.
   */
  lastActivityOn?: string | null;
}

/**
 * What the bank says about a linked account (docs/features/bank-connections.md, rules 31 and 32).
 * The balance fields are absent until the bank has sent one. `difference` is bank minus ours.
 */
export interface AccountBank {
  balance?: string;
  asOf?: string;
  asOfDate?: string;
  ledgerBalance?: string;
  difference?: string;
  openQuestions: number;
  lastSyncedAt?: string;
  /** The connection is not reaching the bank now (#174). Absent from an older server. */
  checkFailing?: boolean;
  /**
   * #184, rule 33g. Every one is absent from a server a release behind, and then nothing new is
   * shown. How many charges the bank holds as pending (rule 18d), and what they come to: shown,
   * never counted.
   */
  pendingCount?: number;
  pendingTotal?: string;
  /** Rows the bank brought in that are New to the viewer (rule 33d); absent when there are none. */
  newRows?: AccountBankNewRows;
  /** Rows the bank sent dated before the link's sync-from, left out (rule 33e). */
  leftOutRows?: number;
  /** The link's sync-from date, `YYYY-MM-DD`. */
  syncFrom?: string;
  /** The bank's own name, for the quiet line. */
  bankName?: string;
  /** Since when the bank has sent nothing new (rule 33f): an instant, absent unless quiet. */
  quietSince?: string;
}

/** New rows from the bank (rule 33d): how many, the dates they are filed under, and whether any sits below rows already there. */
export interface AccountBankNewRows {
  count: number;
  earliest: string;
  latest: string;
  buried: boolean;
}

/** A card is the one type with terms and a page of its own. */
export function isCard(account: Pick<Account, 'type'>): boolean {
  return account.type === 'CREDIT_CARD';
}

/**
 * True only when the server has *said* the account has transactions.
 *
 * Absent information is not a yes. The server refuses a delete (`409 account-not-empty`) and a
 * currency change (`409 account-currency-immutable`) regardless of what the UI offered, so being
 * wrong here costs a refused request and an explanation, never lost history. Being wrong the other
 * way — hiding Delete from every account forever — would make the feature unreachable.
 */
export function isKnownToHaveHistory(account: Account): boolean {
  return account.empty === false;
}

export interface CreateAccountRequest {
  name: string;
  /** Omitted entirely when there are no digits. */
  lastFour?: string;
  type: AccountType;
  currency: string;
  /** A string. A JSON number here is refused by the server with `400 malformed-request`. */
  openingBalance: string;
  /** A card's terms, each omitted when not given. Refused on any other type. */
  creditLimit?: string;
  statementDay?: number;
  dueDay?: number;
  apr?: string;
}

/**
 * A partial update. **An absent property means "leave it alone"**, which is what `PATCH` means,
 * so every field here is optional and only what changed is sent.
 *
 * `lastFour` is three-way and the three states are not interchangeable (ADR-0028):
 *
 * | property            | meaning                 |
 * | ------------------- | ----------------------- |
 * | absent              | keep the digits it has  |
 * | `null`              | clear the digits        |
 * | `"1234"`            | set the digits          |
 *
 * `JSON.stringify` drops a property whose value is `undefined` and keeps one whose value is
 * `null`, so the distinction survives the wire — but only if the absent case is built by *not
 * adding the key*. {@link buildAccountPatch} is the only place that decides.
 */
export interface UpdateAccountRequest {
  /** Required: optimistic locking only works if the caller says which version it read. */
  version: number;
  name?: string;
  lastFour?: string | null;
  type?: AccountType;
  currency?: string;
  openingBalance?: string;
  /** Three-way like `lastFour`: absent keeps it, `null` clears it. */
  creditLimit?: string | null;
  statementDay?: number | null;
  dueDay?: number | null;
  apr?: string | null;
}

/**
 * "Correct balance" (#133): the bank's figure and the day it was true. `asOf` and `note` are
 * optional; the server defaults the date to today. The preview ignores the note.
 */
export interface BalanceCorrectionRequest {
  /** A signed decimal string. Never a number (ADR-0006). */
  statedBalance: string;
  /** `YYYY-MM-DD`. */
  asOf?: string;
  note?: string;
}

/**
 * What a correction works out to. **Every figure is the server's**: the client never subtracts one
 * balance from another.
 */
export interface BalanceCorrectionPreview {
  currency: string;
  asOf: string;
  /** What Nightjar Budget had at the end of `asOf`. */
  balanceAsOf: string;
  statedBalance: string;
  /** The correction, signed. Zero when the balance already matches. */
  difference: string;
  /** Today's balance once the correction is recorded. */
  balance: string;
  /** Rows dated after `asOf` exist and still count. */
  laterEntries: boolean;
}

/** The write's answer: the same figures, and the row it recorded. */
export interface BalanceCorrectionResult extends BalanceCorrectionPreview {
  transaction: Transaction;
}
