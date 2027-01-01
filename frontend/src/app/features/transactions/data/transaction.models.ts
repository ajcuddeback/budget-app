import { MessageKey } from '../../../core/i18n/messages';
import type { AttachRequest, PlanLink } from './plan-link.models';

/**
 * How settled a transaction is. A closed set the server also enforces.
 *
 * With no bank connection everything a person types is `CLEARED`: they watched it happen and are
 * the authority on whether it did. `PENDING` is for something expected to settle — a cheque in the
 * post — and `RECONCILED` is set by reconciliation, not by a user toggling it.
 */
export const TRANSACTION_STATUSES = ['PENDING', 'CLEARED', 'RECONCILED'] as const;

export type TransactionStatus = (typeof TRANSACTION_STATUSES)[number];

/**
 * The statuses a person may choose.
 *
 * **`RECONCILED` is deliberately absent.** It means a statement period was closed against the
 * transaction, which is reconciliation's to say and not a user's — the server refuses it with
 * `400`. It stays in {@link TRANSACTION_STATUSES} because a transaction the server has marked
 * reconciled still has to be *displayed*; the two lists answer different questions.
 */
export const SETTABLE_TRANSACTION_STATUSES = ['PENDING', 'CLEARED'] as const;

const STATUS_KEY: Readonly<Record<TransactionStatus, MessageKey>> = {
  PENDING: 'transactions.status.PENDING',
  CLEARED: 'transactions.status.CLEARED',
  RECONCILED: 'transactions.status.RECONCILED',
};

export function isTransactionStatus(value: string): value is TransactionStatus {
  return (TRANSACTION_STATUSES as readonly string[]).includes(value);
}

export function transactionStatusKey(status: string): MessageKey {
  return isTransactionStatus(status) ? STATUS_KEY[status] : 'transactions.status.unknown';
}

/**
 * The transfer this row is half of, or `null` when there is none to act on.
 *
 * Both halves of the pair carry it, so either row can edit or delete the transfer. It is read
 * through a function rather than straight off the field for the two cases that are not a transfer:
 * an ordinary transaction (`null`, as the server sends it) and the nonsense of a group id on a row
 * not marked as a transfer, which is a server this client should not act on the word of. Absent
 * information is never an id — a UI that invented one would delete a pair chosen by guesswork.
 */
export function transferGroupIdOf(transaction: Transaction): string | null {
  return transaction.transfer ? (transaction.transferGroupId ?? null) : null;
}

/**
 * One transaction, exactly as `TransactionResponse` sends it.
 *
 * **`amount` is a string and stays a string** (ADR-0006). It is signed: negative is money leaving
 * the account. There is no separate income/expense flag, because the sign already says it — and a
 * positive amount against an expense category is a refund, which is ordinary.
 *
 * **`currency` is the account's own**, never a converted one (ADR-0022). Two transactions in two
 * currencies are never added together anywhere in this client.
 *
 * **`categoryId` of `null` means "Needs a category"** — a real state the UI shows, not missing
 * data, and the work queue that turns a pile of transactions into a budget.
 */
export interface Transaction {
  id: string;
  accountId: string;
  accountName: string;
  /** On a save that linked a bill (0.8.2): what the link did on the loan. Absent on a read. */
  planLink?: Pick<PlanLink, 'debtPaymentRecorded' | 'debtPaymentSkipped'> | null;
  /** A calendar date, `YYYY-MM-DD`. Not an instant: a receipt's date is not a moment. */
  date: string;
  amount: string;
  currency: string;
  payeeId: string | null;
  payeeName: string | null;
  categoryId: string | null;
  categoryName: string | null;
  /** `null` when the category is top-level or absent; lets the client render `Bills → Utilities`. */
  categoryParentName: string | null;
  note: string | null;
  status: TransactionStatus;
  /** One half of a transfer. Reporting must not count it as income or expense. */
  transfer: boolean;
  /**
   * The `transferGroupId` this leg belongs to, and `null` on everything that is not a transfer.
   *
   * **This is how a ledger row acts on the pair.** A transfer is addressed by its group id — a
   * leg's own id names a leg, and writing to one is refused (`409 transfer-leg-not-separate`) — so
   * without this a row could say it was a transfer and offer nothing to do about it.
   *
   * Never derive it. Two legs of two different transfers, same day, same two accounts, are
   * indistinguishable from one pair, and a guess that was wrong deletes somebody else's transfer.
   * {@link transferGroupIdOf} is the only reader, and it treats a missing one as "offer nothing".
   */
  transferGroupId: string | null;
  /**
   * What this transaction fulfils, for the row's chips. Optional so a response from a server older
   * than money-flow step 1 still type-checks; absent reads as nothing.
   */
  envelope?: EnvelopeChip | null;
  bill?: BillChip | null;
  /** The paycheck this deposit counts as. Absent from an older server. */
  income?: IncomeChip | null;
  /** On a card item: whether it is paid, and by what. Absent from an older server. */
  cardItem?: CardItemChip | null;
  /** Interest or an annual fee logged on a card. */
  cardCharge?: 'INTEREST' | 'ANNUAL_FEE' | null;
  createdAt: string;
  updatedAt: string;
  /** What a `PATCH` must send back, or the optimistic lock cannot work. */
  version: number;
  /** The goal contribution this row is linked to. Absent from an older server. */
  goal?: GoalChip | null;
  /**
   * A set-aside into a bill's fund (#212): "Saved for Car insurance", linking to the bill. Never a
   * goal chip. Absent from an older server and from every other row.
   */
  savedFor?: SavedForChip | null;
  /** Money moved to or from an investment (#161). Absent from an older server. */
  investment?: InvestmentChip | null;
  /** The debt payment this row is the money of (#170). Absent from an older server. */
  debtPayment?: DebtChip | null;
  /**
   * Made the balance match the bank: not income or spending, no payee or category. Only its note
   * can change. Absent from an older server, which reads as `false`.
   */
  balanceCorrection?: boolean;
  /** Came from a bank connection. Absent otherwise, and from an older server. */
  synced?: boolean;
  /**
   * New to the caller (#184, rule 33d): brought in by the bank since they last looked. Only the
   * server can tell (a row adopted by *Same one* was typed by a person). Absent otherwise, and from
   * an older server.
   */
  newFromBank?: boolean;
  /**
   * The lines a split row is filed under (#96), in the order entered; `[]` when not split. A split
   * row's own `categoryId` is `null`: the lines say where the money went. Absent from an older
   * server, which reads as not split. Read through {@link splitsOf}.
   */
  splits?: readonly TransactionSplit[];
  /** The household's labels on this row, by name; `[]` when none. Read through {@link tagsOf}. */
  tags?: readonly TransactionTag[];
}

/** One line of a split: a share of the amount and where it went. */
export interface TransactionSplit {
  id: string;
  categoryId: string | null;
  categoryName: string | null;
  categoryParentName: string | null;
  /** Signed like the transaction's own amount, at the server's scale. A string (ADR-0006). */
  amount: string;
}

/** A tag on a transaction. */
export interface TransactionTag {
  id: string;
  name: string;
}

/** A row's split lines, `[]` when it is not split or the server is older than splits. */
export function splitsOf(transaction: Transaction): readonly TransactionSplit[] {
  return transaction.splits ?? [];
}

/** Whether a row is filed under several categories. */
export function isSplit(transaction: Transaction): boolean {
  return splitsOf(transaction).length > 0;
}

export function tagsOf(transaction: Transaction): readonly TransactionTag[] {
  return transaction.tags ?? [];
}

/**
 * Whether a row is in "Needs a category": unsplit with none, or split with a line that has none.
 * A transfer or a balance correction is never asked for one; no category could be right for it.
 */
export function needsCategory(transaction: Transaction): boolean {
  if (transaction.transfer || transaction.balanceCorrection === true) {
    return false;
  }
  const lines = splitsOf(transaction);
  return lines.length > 0
    ? lines.some((line) => line.categoryId === null)
    : transaction.categoryId === null;
}

/**
 * Money moved to (`CONTRIBUTION`) or from (`WITHDRAWAL`) an investment that this row is (#161): not
 * spending or income, and it needs no category.
 */
export interface InvestmentChip {
  assetId: string;
  name: string;
  moveId: string;
  kind: 'CONTRIBUTION' | 'WITHDRAWAL';
  /** The move wrote this row (Add money / Take money out): undo it from the investment. */
  recordedTransaction: boolean;
}

/**
 * The debt payment a row is the money of (#170): "Match to a bill or debt" linked it, or the
 * payment recorded it (`recordedTransaction`, and then deleting the payment deletes the row).
 */
export interface DebtChip {
  debtId: string;
  name: string;
  paymentId: string;
  recordedTransaction: boolean;
}

/** The goal a transaction counts toward. */
/** A set-aside into a bill's fund (#212, ADR-0093). */
export interface SavedForChip {
  billId: string;
  name: string;
  setAsideId: string;
}

export interface GoalChip {
  goalId: string;
  name: string;
  contributionId: string;
}

/** The envelope entry a transaction fills. */
export interface EnvelopeChip {
  envelopeId: string;
  entryId: string;
  name: string;
  /** `YYYY-MM`. */
  period: string;
}

/**
 * A card item's standing (docs/features/money-flow.md, "Card items"). The payment fields are
 * `null` until a payment has paid any of it.
 */
export interface CardItemChip {
  /** What is still owed, positive; `"0.0000"` once paid. */
  owed: string;
  paid: boolean;
  paidOn: string | null;
  paidFromAccountId: string | null;
  paidFromAccountName: string | null;
  transferGroupId: string | null;
}

/** The paycheck a deposit is counted as received for. */
export interface IncomeChip {
  incomeSourceId: string;
  name: string;
  /** `YYYY-MM-DD`. */
  payDate: string;
}

/** The bill occurrence a transaction pays. */
export interface BillChip {
  billId: string;
  name: string;
  /** `YYYY-MM-DD`. */
  dueDate: string;
}

/**
 * A page of the ledger. The four paging fields match every other collection in this API; the
 * total is the one addition.
 *
 * `pageTotal` is `null` when the page mixes currencies — never a converted figure, because
 * conversion is display-only (ADR-0022) and a cross-currency total would be a number nobody could
 * check.
 */
export interface Ledger {
  content: Transaction[];
  pageTotal: string | null;
  pageTotalCurrency: string | null;
  /**
   * With `tagId` in the query: every matching row summed across all pages, `null` when they mix
   * currencies (never converted, ADR-0022). Absent without a tag.
   */
  tagTotal?: string | null;
  tagTotalCurrency?: string | null;
  /**
   * One per day on the page, newest first: every row the filters match on that day, on this page or
   * another, so a day split across two pages says the same figure on both (0.9.0). The client never
   * adds rows up. Absent from an older server, which is also how the client knows `source` and
   * `payeeId` would be ignored there.
   */
  dayTotals?: readonly DayTotal[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * A day's total from the server. `total` is a signed decimal string (ADR-0006); `total` and
 * `currency` are both `null` when the day's rows are in more than one currency, never converted.
 */
export interface DayTotal {
  /** `YYYY-MM-DD`. */
  date: string;
  total: string | null;
  currency: string | null;
}

/** Where a row came from: a bank sync (or adopted by one), or anything else. */
export type LedgerSource = 'BANK' | 'HAND';

export function isLedgerSource(value: string | null): value is LedgerSource {
  return value === 'BANK' || value === 'HAND';
}

/** Every field optional; all absent is "everything, newest first". */
export interface LedgerQuery {
  accountId?: string;
  categoryId?: string;
  /**
   * Only transactions with no category. Separate from `categoryId` because an absent `categoryId`
   * already means "any category", so "has none" needs its own flag.
   */
  uncategorised?: boolean;
  from?: string;
  to?: string;
  search?: string;
  /** Only rows carrying this tag; the answer then carries `tagTotal`. */
  tagId?: string;
  /** *From your bank* (`BANK`) or *Typed by hand* (`HAND`). */
  source?: LedgerSource;
  /** Only this payee's rows: the id each row carries as `payeeId`. */
  payeeId?: string;
  /** Only the rows New to the caller from the bank (#184, rule 33d). */
  newFromBank?: boolean;
  page?: number;
}

/**
 * A split line as sent. `amount` is signed by the transaction's direction; a missing `categoryId`
 * is a line that needs a category.
 */
export interface SplitLineRequest {
  categoryId?: string | null;
  amount: string;
}

export interface CreateTransactionRequest {
  accountId: string;
  date: string;
  /** A string. A JSON number here is refused by the server with `400`. */
  amount: string;
  /** Omitted when there is no payee — cash out of a machine has none. */
  payeeName?: string;
  /** Omitted for "Needs a category". */
  categoryId?: string;
  note?: string;
  status?: TransactionStatus;
  /** Also file it in this envelope, in the same save. Money leaving only. */
  envelopeId?: string;
  /**
   * "Pays a bill" / "Paycheck" (#115): saved and attached in one request, or neither. Never sent
   * with `envelopeId`: a transaction has one owner.
   */
  planLink?: AttachRequest;
  /** 2–20 lines adding up exactly to `amount`. Never sent with `categoryId`. */
  splits?: SplitLineRequest[];
  /** Tag names, at most ten. A name the household has is matched case-insensitively. */
  tags?: string[];
}

/**
 * A partial update. **An absent property means "leave it alone"**.
 *
 * `payeeName`, `categoryId` and `note` are three-way: absent keeps the value, `null` clears it, a
 * value sets it. A client that sent all three back on every save would clear whatever the user had
 * not typed into — which is why {@link buildTransactionPatch} is the only place that decides.
 *
 * There is no `accountId`: moving a transaction between accounts changes two balances and, when the
 * currencies differ, the meaning of the amount. The server does not accept it.
 */
export interface UpdateTransactionRequest {
  /** Required: optimistic locking only works if the caller says which version it read. */
  version: number;
  date?: string;
  amount?: string;
  payeeName?: string | null;
  categoryId?: string | null;
  note?: string | null;
  status?: TransactionStatus;
  /** Attached after the edit is applied; a refusal undoes the edit. */
  planLink?: AttachRequest;
  /** Three-way: absent leaves the lines, `null` unsplits (send `categoryId` with it), a list replaces. */
  splits?: SplitLineRequest[] | null;
  /** Three-way: absent leaves the tags, `null` clears them, a list replaces them. */
  tags?: string[] | null;
}

/** `GET /api/transactions/payee-choices`: a payee the jump bar can open the ledger on. */
export interface PayeeChoice {
  id: string;
  name: string;
}
