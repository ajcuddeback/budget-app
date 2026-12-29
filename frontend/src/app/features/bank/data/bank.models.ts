/**
 * Bank connections, exactly as the server sends them (docs/features/bank-connections.md, "Shapes,
 * as built"). Amounts are decimal strings (ADR-0006) and nothing here carries a token or an id of
 * the bank's own.
 */
export interface BankStatus {
  /** The server has a usable connections key. Never the key itself. */
  configured: boolean;
  acknowledged: boolean;
  acknowledgementVersion: number;
  needsYou: number;
  /**
   * The administrator has turned bank connections on (ADR-0077). Absent from a server older than
   * 0.8.0, where a key alone turned them on: read absent as on.
   */
  enabled?: boolean;
}

/**
 * Whether the menus list Banks (0.8.0, the same rule on the phone): switched on in Admin, or
 * already in use here (an answer waiting, or the notice accepted). An older server, which has no
 * switch, reads as on.
 */
export function bankListed(status: BankStatus): boolean {
  return status.enabled !== false || status.acknowledged || status.needsYou > 0;
}

export type ConnectionStatus =
  | 'OK'
  | 'PARTIAL'
  | 'SUSPENDED'
  | 'KEY_UNAVAILABLE'
  | 'NEEDS_RECONNECT'
  | 'PROVIDER_DOWN'
  | 'RATE_LIMITED';

export type LinkFlag = 'MISSING' | 'CURRENCY_MISMATCH' | 'TOO_MANY_ROWS';

export interface BankLink {
  id: string;
  accountId: string;
  accountName: string;
  bankName: string;
  bankAccountName: string;
  syncFrom: string;
  /** A created account starts after its opening balance, so its date is not editable. */
  createdAccount: boolean;
  flag: LinkFlag | null;
  bankBalance: string | null;
  currency: string | null;
  balanceAsOf: string | null;
  unreadableRows: number;
  openQuestions: number;
  /** #184: rows left out by sync-from (rule 33e). Absent from a server a release behind. */
  leftOutRows?: number;
  /** #184: how many charges the bank holds as pending (rule 18d). */
  pendingRows?: number;
  /** #184: since when the bank has sent nothing new (rule 33f); `null` unless quiet. */
  quietSince?: string | null;
}

export interface BankConnection {
  id: string;
  status: ConnectionStatus;
  suspendReason: 'OWNER_LOST_ROLE' | 'RESTORED' | null;
  mine: boolean;
  lastSyncAt: string | null;
  lastSuccessAt: string | null;
  /** SimpleFIN's own words. Rendered as text, never as markup. */
  messages: readonly string[];
  openQuestions: number;
  links: readonly BankLink[];
  /** When Sync now is next allowed; only with `rate-limited`. */
  syncNowAllowedAt?: string | null;
  /** Why the server would refuse Sync now, as an error code; `null` when it would not. */
  syncNowBlockedReason?: string | null;
  /** Bank accounts tracked as investments (#99, rule 32a). Absent from an older server. */
  investments?: readonly InvestmentLink[];
  /** Why the last call to SimpleFIN failed (rule 33a); `null` after a success, absent from an older server. */
  lastFailure?: LastFailure | null;
  /** Bank loans tracked as debts (#165, rule 32b). Absent from an older server. */
  loans?: readonly LoanLink[];
  /**
   * When the schedule next tries it (#174); `null` when it will not (no links, stopped, switched
   * off). Absent from an older server.
   */
  nextCheckAt?: string | null;
  /**
   * When the next scheduled check runs (API gap 1); `null` when none will. Absent from a server
   * that does not send it, which then falls back to `nextCheckAt`.
   */
  nextSyncAt?: string | null;
}

/** Why the last call to SimpleFIN failed. A reason and SimpleFIN's HTTP status, nothing it wrote. */
export interface LastFailure {
  reason: LastFailureReason;
  httpStatus: number | null;
}

export type LastFailureReason =
  | 'REFUSED'
  | 'PAYMENT_REQUIRED'
  | 'REDIRECTED'
  | 'PROVIDER_ERROR'
  | 'UNREADABLE'
  | 'UNREACHABLE'
  | 'RATE_LIMITED'
  | 'SETUP_TOKEN_REJECTED';

/**
 * A bank account tracked as an investment: no rows synced, its value recorded each sync from the
 * bank's balance (rule 32a). A valuation, not money moving.
 */
export interface InvestmentLink {
  id: string;
  assetId: string;
  assetName: string;
  bankName: string;
  bankAccountName: string;
  createdAsset: boolean;
  flag: 'MISSING' | 'CURRENCY_MISMATCH' | 'NEGATIVE_BALANCE' | 'NOT_RECORDED' | null;
  bankValue: string | null;
  currency: string;
  valueAsOf: string | null;
  holdingsRead: number;
  holdingsSkipped: number;
}

export interface ProviderAccount {
  accountKey: string;
  bankName: string;
  name: string;
  lastFour: string | null;
  /** `null` means a currency Nightjar Budget does not hold: only "Don't sync". */
  currency: string | null;
  balance: string | null;
  balanceAsOf: string | null;
  linkId: string | null;
  linkedAccountId: string | null;
  syncFrom: string | null;
  suggestedAccountId: string | null;
  /** Rows synced from this bank account that sit in another account. */
  syncedElsewhere: number;
  /** The linked account was created by this link, so it has no sync-from date to move. */
  createdAccount: boolean;
  /** Tracked as an investment (#99); absent from an older server. */
  investmentLinkId?: string | null;
  linkedAssetId?: string | null;
  /** Tracked as a loan (#165); absent from an older server. */
  loanLinkId?: string | null;
  linkedDebtId?: string | null;
}

/** A debt a bank loan may keep: an open installment debt, not kept by another (#165). */
export interface LinkableDebt {
  debtId: string;
  name: string;
  type: string;
  currency: string;
}

/** A bank loan tracked as a debt (#165, rule 32b): its balance each sync, never a row. */
export interface LoanLink {
  id: string;
  debtId: string;
  debtName: string;
  bankName: string;
  bankAccountName: string;
  createdDebt: boolean;
  flag: 'MISSING' | 'CURRENCY_MISMATCH' | 'NOT_RECORDED' | null;
  /** What the bank says is owed, never negative. */
  bankBalance: string | null;
  currency: string;
  balanceAsOf: string | null;
}

/** An investment a bank account may be tracked as: not sold, not tracked by another (#99). */
export interface LinkableInvestment {
  assetId: string;
  name: string;
  currency: string;
}

export interface LinkableAccount {
  accountId: string;
  name: string;
  currency: string;
  defaultSyncFrom: string;
  /** Opened with the bank's balance, which already holds its earlier rows: nothing moves in. */
  openedFromBank?: boolean;
  /** The day of that balance: a sync cannot start before it. */
  openedFromBankOn?: string | null;
}

export interface ProviderList {
  accounts: readonly ProviderAccount[];
  linkableAccounts: readonly LinkableAccount[];
  messages: readonly string[];
  linkableInvestments?: readonly LinkableInvestment[];
  /** When SimpleFIN gave this list; a list from the last 15 minutes is shown again. Absent from an older server. */
  listedAt?: string | null;
  /** Debts a bank loan may keep (#165); absent from an older server. */
  linkableDebts?: readonly LinkableDebt[];
}

export type LinkChoice =
  | {
      accountKey: string;
      action: 'LINK';
      accountId: string;
      syncFrom?: string;
      moveSyncedRows?: boolean;
    }
  | {
      accountKey: string;
      action: 'CREATE';
      name: string;
      type: string;
      lastFour?: string;
      openingBalance?: string;
    }
  | { accountKey: string; action: 'INVEST'; assetId?: string; name?: string }
  | {
      accountKey: string;
      action: 'LOAN';
      debtId?: string;
      name?: string;
      debtType?: string;
      apr?: string;
      minimumPayment?: string;
    }
  | { accountKey: string; action: 'SKIP' };

export interface SavedLinks {
  connection: BankConnection;
  moved: number;
  notMoved: readonly string[];
  notMovedRows: readonly NotMovedRow[];
}

/** A synced row a relink could not move, to fix by hand. */
export interface NotMovedRow {
  id: string;
  date: string;
  payee: string | null;
  amount: string;
  currency: string;
  reason: 'CURRENCY' | 'TRANSFER' | 'RECONCILED' | 'ATTACHED';
}

export interface BankMatchCandidate {
  transactionId: string;
  date: string;
  amount: string;
  payeeName: string | null;
  adoptsDate: boolean;
  adoptsPayee: boolean;
  sameOffered: boolean;
  /** Same one takes the bank's amount, which is not this row's (rule 22a). Absent: older server. */
  adoptsAmount?: boolean;
  /** What keeps this row's amount when the bank's differs; Same one is then not offered. */
  amountHeldBy?: AmountHold | null;
}

export type AmountHold =
  | 'BILL'
  | 'DEBT'
  | 'GOAL'
  | 'PAYCHECK'
  | 'CARD'
  | 'TRANSFER'
  | 'RECONCILED'
  | 'SPLIT'
  | 'INVESTMENT'
  | 'OTHER';

/** A recorded row no bank line matches yet (rule 32b). */
export interface BankGapEntry {
  transactionId: string;
  date: string;
  amount: string;
  payeeName: string | null;
}

export interface BankGapGroup {
  count: number;
  total: string;
  entries: BankGapEntry[];
}

/**
 * Why a linked account differs from the bank (rule 32b). `notAtBank` is on or before the bank's
 * date and counts in our figure only; `later` is after it. `unexplained` is what `notAtBank` does
 * not account for. Every figure is the server's.
 */
export interface BankGap {
  currency: string;
  bankBalance: string;
  asOf: string;
  asOfDate: string;
  ledgerBalance: string;
  difference: string;
  openQuestions: number;
  notAtBank: BankGapGroup;
  later: BankGapGroup;
  unexplained: string;
  /**
   * #184: charges pending at the bank, in its figure and not in ours. Absent from a server a
   * release behind, and then the gap reads exactly as before.
   */
  pendingAtBank?: BankPendingGroup;
  /** #184: what neither group accounts for (`unexplained` less the pending total). */
  unexplainedAfterPending?: string;
}

/** A charge the bank still holds as pending, as the gap lists it (rule 32b). No row to open. */
export interface BankPendingGapEntry {
  date: string;
  amount: string;
  payeeName: string | null;
}

export interface BankPendingGroup {
  count: number;
  total: string;
  entries: BankPendingGapEntry[];
}

/** One pending row at the bank (rule 18d): shown, never counted. */
export interface BankPendingEntry {
  id: string;
  accountId: string;
  accountName: string;
  date: string;
  amount: string;
  currency: string;
  payeeName: string | null;
  description: string | null;
}

/** `GET /api/bank-pending?accountId=`: newest first, at most 50 entries; `count` is all of them. */
export interface BankPending {
  count: number;
  total: string | null;
  currency: string | null;
  entries: BankPendingEntry[];
}

export interface BankQuestion {
  id: string;
  connectionId: string;
  linkId: string;
  accountId: string;
  accountName: string;
  date: string;
  amount: string;
  currency: string;
  payeeName: string | null;
  note: string | null;
  match: BankMatchCandidate | null;
  /**
   * Set when the bank's row came in first and is already in the balance, and the same money was
   * then recorded (rule 28a): Same one and Skip remove it, New one keeps both.
   */
  bankRowId?: string | null;
  matchToken: string;
  createdAt: string;
}

export type BankAnswer = 'SAME' | 'NEW' | 'SKIP';

export interface BankAnswered {
  answer: BankAnswer;
  transactionId: string | null;
}

/** One leg of an action about to be saved (rule 30). `amount` is signed: negative leaves. */
export interface BankLeg {
  accountId: string;
  amount: string;
  date: string;
  /** The account's name, to tell two legs apart on screen. Never sent. */
  accountName?: string;
  /** Whether the account is linked now: then there is a connection without asking. Never sent. */
  linked?: boolean;
}

/** A synced row the action could use. `transactionId` only hides it in another list. */
export interface BankRowCandidate {
  token: string;
  transactionId: string;
  date: string;
  amount: string;
  currency: string;
  payeeName: string | null;
  note: string | null;
}

export interface BankRowOffers {
  legs: readonly { accountId: string; candidates: readonly BankRowCandidate[] }[];
}
