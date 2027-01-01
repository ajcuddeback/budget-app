import { MessageKey } from '../../../core/i18n/messages';
import { Schedule, ScheduleRequest } from './schedule.models';

/**
 * What a household has recorded about one occurrence.
 *
 * **There is no `OVERDUE`.** Overdue is `DUE` with a due date in the past, derived per request
 * (ADR-0025) — a stored flag would need a job to stay true and would therefore eventually be
 * false.
 */
export const OCCURRENCE_STATUSES = ['DUE', 'PAID', 'SKIPPED'] as const;

export type OccurrenceStatus = (typeof OCCURRENCE_STATUSES)[number];

const STATUS_KEY: Readonly<Record<OccurrenceStatus, MessageKey>> = {
  DUE: 'bills.status.DUE',
  PAID: 'bills.status.PAID',
  SKIPPED: 'bills.status.SKIPPED',
};

/** How a status was reached. Slice 7 only ever writes `MANUAL` (ADR-0032). */
export const STATUS_SOURCES = ['MANUAL', 'AUTO_MATCHED'] as const;

export type StatusSource = (typeof STATUS_SOURCES)[number];

const SOURCE_KEY: Readonly<Record<StatusSource, MessageKey>> = {
  MANUAL: 'bills.source.MANUAL',
  AUTO_MATCHED: 'bills.source.AUTO_MATCHED',
};

export function isOccurrenceStatus(value: string): value is OccurrenceStatus {
  return (OCCURRENCE_STATUSES as readonly string[]).includes(value);
}

export function occurrenceStatusKey(status: string): MessageKey {
  return isOccurrenceStatus(status) ? STATUS_KEY[status] : 'bills.status.unknown';
}

export function statusSourceKey(source: string): MessageKey {
  return (STATUS_SOURCES as readonly string[]).includes(source)
    ? SOURCE_KEY[source as StatusSource]
    : 'bills.source.unknown';
}

/**
 * One occurrence of a bill, on one date.
 *
 * **A bill has 0..n of these in a month** — four or five for a weekly one, none for an
 * `IRREGULAR` one or a `YEARLY` one outside its month. Each is its own thing to tick off, and is
 * addressed by its `dueDate`, because for most of its life it has no row at all (ADR-0032).
 *
 * Every amount is a string and stays one (ADR-0006).
 */
export interface BillOccurrence {
  billId: string;
  /** `YYYY-MM-DD`. The identity of the occurrence, and what the write path addresses. */
  dueDate: string;
  expectedAmount: string;
  status: OccurrenceStatus;
  /** What was really paid. `null` until somebody records a payment. */
  actualAmount: string | null;
  paidDate: string | null;
  transactionId: string | null;
  /**
   * The account the linked transaction is in — "Paid from Everyday Checking". Optional so a
   * response from a server older than money-flow step 1 still type-checks; absent reads as none.
   */
  paidFromAccountId?: string | null;
  paidFromAccountName?: string | null;
  /** True when marking it paid wrote that transaction ("Paid from"): un-paying deletes it. */
  recordedTransaction?: boolean;
  statusSource: StatusSource;
  /**
   * Whether anything is stored.
   *
   * `false` is the common case and is **not** an error: the occurrence is `DUE` because that is
   * what the schedule implies, not because anybody said so. "Forget" is only offered on a
   * recorded one — there is nothing to forget about a projection.
   */
  recorded: boolean;
  /** Derived per request: `dueDate` in the past and still `DUE`. */
  overdue: boolean;
  /** Paid further from what was budgeted than the bill says is unremarkable. */
  surprising: boolean;
  /**
   * Recorded before the bill's start date, and kept: a start date never removes a record.
   * Optional so a response from an older server still type-checks.
   */
  beforeStart?: boolean;
  /**
   * Recorded after the bill's end date, and kept: an end date never removes a record (#85).
   * Optional so a response from an older server still type-checks.
   */
  afterEnd?: boolean;
  /**
   * Set while a card payment's automatic match is what marks this paid (#66, ADR-0058): the
   * payment's transfer and its date. Absent from a server a release behind; marking it by hand
   * clears it.
   */
  paidByCardPayment?: { transferGroupId: string; date: string } | null;
  /**
   * Paid, and no transaction records it: ticked before "Mark paid" recorded or linked one (#115).
   * Shown as "Paid, no transaction" with a way to link one. An older server omits it: absent is false.
   */
  paidWithoutTransaction?: boolean;
  /**
   * On a write's answer (0.8.2): a payment on the bill's loan answers this date now. What a screen
   * may say was recorded, never the box as it was sent. Absent on a read and from an older server.
   */
  debtPaymentRecorded?: boolean;
  /** On a link's answer (0.8.2): the loan already had this payment, so none was logged. */
  debtPaymentSkipped?: 'ALREADY_LOGGED' | 'ASKED' | null;
  /**
   * A saving-up bill's payment (#212): what its fund paid of it, stored at payment. Absent from an
   * older server and from every other occurrence.
   */
  fundCovered?: string | null;
  /** The move back from savings this payment recorded or linked (#212). Absent: none. */
  fundMoveTransactionId?: string | null;
  /**
   * With a move: `true` when it was recorded here (deleting the payment removes it), `false` for
   * the bank's transfer linked (it is only unlinked). Absent with no move; a server a release
   * behind sends a move without it, which reads as recorded.
   */
  fundMoveRecorded?: boolean;
  /**
   * On a read of a saving-up bill's date (#212, N8): the bank's transfer from savings that Mark
   * paid or Move later would link instead of recording a move. For a date still due it assumes the
   * bill's own Paid from, the budgeted amount and today, so it is a hint. Absent when there is none.
   */
  bankTransferToLink?: BankTransferToLink | null;
  /** `null` for a projected occurrence, which has no row to be stale against. */
  version: number | null;
}

/** The bank's transfer from savings a move back would link (#212, N8): its arriving leg. */
export interface BankTransferToLink {
  transactionId: string;
  /** `YYYY-MM-DD`. */
  date: string;
  /** What it moved, as the fund would cover it. */
  amount: string;
}

/**
 * A bill saving up (#212, ADR-0093): the savings account and this month's figures, all worked out
 * by the server. Money as strings. Absent or `null` from an older server and on every other bill.
 */
export interface SaveUp {
  accountId: string;
  accountName: string;
  accountArchived: boolean;
  /** The plan's figure: "$100/mo". */
  monthly: string;
  /** Set aside this month. */
  setAside: string;
  /** Still to set aside this month: Set aside's amount. */
  toSetAside: string;
  /** What the fund holds now: "$300 of $600". */
  saved: string;
  /** The cycle's amount. */
  target: string;
  /** `YYYY-MM-DD`: the cycle's due date. */
  dueOn: string;
  /** Planned earlier in the cycle and not set aside: "$45 behind". */
  behind: string;
  /** The cycle's payment is made: "Paid · saving again from Jul". */
  paidThisCycle: boolean;
  dueThisMonth: boolean;
  /** What this month's bills count for it. */
  counts: string;
  /** What the fund pays of the due payment: Mark paid's "Also move $600". */
  covered: string;
  /** False for one switched off that still counts this month. */
  open: boolean;
}

/** "Save up for it" as a request: the savings account and what is already in it for this bill. */
export interface SaveUpRequest {
  accountId: string;
  alreadySaved?: string;
}

/** `POST /api/bills/{id}/set-asides`: record it, or link the bank's money-in row. */
export type SetAsideRequest =
  | { date: string; amount: string; fromAccountId: string; today?: string }
  | { date: string; transactionId: string; today?: string };

export interface SetAside {
  id: string;
  date: string;
  month: string;
  amount: string;
  currency: string;
  transactionId: string | null;
  recordedTransaction: boolean;
}

/** One bill, exactly as `BillResponse` sends it. */
export interface Bill {
  id: string;
  name: string;
  categoryId: string | null;
  categoryName: string | null;
  categoryParentName: string | null;
  expectedAmount: string;
  /** The household's base currency. Every bill shares it, so totals are safe (ADR-0022). */
  currency: string;
  schedule: Schedule;
  amountVaries: boolean;
  /** `null` unless the amount varies. The two move together, in the form and in a patch. */
  tolerance: string | null;
  /** A retired bill stops projecting and keeps every period already recorded. */
  active: boolean;
  /**
   * `YYYY-MM-DD`: nothing falls before it. A fortnightly bill's is never before its first
   * payment. Optional so an older server's response still type-checks; absent reads as none.
   */
  startDate?: string | null;
  /**
   * `YYYY-MM-DD`: the last day an occurrence can fall on (#85). Nothing falls after it. Not
   * retiring: the bill stays active. Absent from an older server, which reads as none.
   */
  endDate?: string | null;
  /**
   * The end date has gone by today, so the bill reads as ended. The server's answer, in the
   * household's day. Absent from an older server, which reads as not ended.
   */
  ended?: boolean;
  /**
   * "Paid from": the account Mark paid preselects, a card included. Optional so an older server's
   * response still type-checks; absent reads as none. An archived one is still named, and marked.
   */
  paidFromAccountId?: string | null;
  paidFromAccountName?: string | null;
  paidFromAccountArchived?: boolean;
  paidFromCard?: boolean;
  /** The debt this bill pays off, named. Absent from an older server. */
  debtId?: string | null;
  debtName?: string | null;
  /**
   * Whether marking it paid offers "Also record this against {debtName}" (#176, L6): the server's
   * rule, false for a debt held at a card. Absent from an older server; read it with `debtBoxDebt`.
   */
  debtPrompt?: boolean;
  /** Logged on that debt this month already: ask unticked. Absent from an older server. */
  existingPayment?: { amount: string; date: string } | null;
  /** "Where to pay", as stored. Absent from an older server. */
  payUrl?: string | null;
  /** The address to show — the bill's own, else its debt's — and its host, the visible text. */
  payAtUrl?: string | null;
  payAtHost?: string | null;
  /** This month's, in date order. Empty is ordinary — see {@link BillOccurrence}. */
  occurrences: BillOccurrence[];
  /**
   * The charge rules a weekly check-in created for this bill: *"COMCAST XFINITY · Northbank •4412"*.
   * Optional so a fixture written before slice 14 still type-checks; absent reads as none.
   */
  mappings?: BillMapping[];
  /**
   * `YYYY-MM-DD`: the date of the next change of amount already scheduled, or `null`. Absent from
   * a server a release behind, which reads as none (ADR-0056). The amount above is today's.
   */
  nextTermsChange?: string | null;
  /** Saving up for it (#212), this month's figures; `null` or absent when it is not. */
  saveUp?: SaveUp | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

/** A payee and account a check-in remembered as paying this bill. Removed with Unmap. */
export interface BillMapping {
  ruleId: string;
  /** From a bank file: rendered in its own `dir="auto"` element. */
  payeeName: string;
  accountId: string;
  accountName: string;
  accountLastFour: string | null;
}

/** One month's bills and what they come to. */
export interface BillsPage {
  content: Bill[];
  /** The month's bills in all, paid ones included at what was really paid. */
  total: string;
  /** What is still to pay. Reported alongside {@link total}, never in place of it. */
  outstanding: string;
  overdue: string;
  currency: string;
  /** The bills each account pays, and what they come to this month. Absent from an older server. */
  byAccount?: AccountBills[];
  /** Whether this server offers "Save up for it" (#212). Absent from an older server: not offered. */
  saveUpOffered?: boolean;
}

/** "On CITI: Netflix, Spotify, Phone · $187.00 this month". */
export interface AccountBills {
  accountId: string;
  accountName: string;
  archived: boolean;
  billIds: string[];
  /** By the rule `total` uses: paid at what was paid, skipped not at all. */
  total: string;
}

export interface CreateBillRequest {
  name: string;
  expectedAmount: string;
  schedule: ScheduleRequest;
  categoryId?: string;
  amountVaries?: boolean;
  /** Required when `amountVaries`, refused when not: the server will not guess either way. */
  tolerance?: string;
  startDate?: string;
  /** The last day it falls due (#85). Absent: it goes on. */
  endDate?: string;
  paidFromAccountId?: string;
  paysOffDebt?: PaysOffDebtRequest;
  payUrl?: string;
  /** "Save up for it" (#212). Sent only when switched on, and only to a server that offers it. */
  saveUp?: SaveUpRequest;
}

/** "This bill pays off a debt": link one, or create one from the bill. Exactly one. */
export interface PaysOffDebtRequest {
  debtId?: string;
  create?: {
    name?: string;
    type: string;
    servicer?: string;
    balance: string;
    balanceDate: string;
    apr: string;
  };
}

/**
 * A partial update. An absent property means "leave it alone".
 *
 * `categoryId` is three-way: absent keeps it, `null` clears it, a value sets it. `amountVaries`
 * and `tolerance` move together — a tolerance without the flag is a `400`.
 */
export interface UpdateBillRequest {
  version: number;
  name?: string;
  expectedAmount?: string;
  schedule?: ScheduleRequest;
  categoryId?: string | null;
  amountVaries?: boolean;
  tolerance?: string;
  active?: boolean;
  /** Three-way, as `categoryId` is. */
  startDate?: string | null;
  /**
   * Three-way, as `categoryId` is (#85). Sent only when it changed, so an edit that leaves it alone
   * says nothing about it, as an older phone's edit does.
   */
  endDate?: string | null;
  /** Three-way, as `categoryId` is. */
  paidFromAccountId?: string | null;
  paysOffDebt?: PaysOffDebtRequest;
  /** Three-way, as `categoryId` is. */
  payUrl?: string | null;
  /** "Save up for it" (#212), three-way: absent leaves it, `null` switches it off. */
  saveUp?: SaveUpRequest | null;
  /**
   * `YYYY-MM-DD`: the first due date a change to the amount applies to (ADR-0056). Sent only with
   * an amount change beside it — the server answers `400` to a date with nothing to date. Absent
   * is today. Earlier dates are allowed, from 1900.
   */
  effectiveFrom?: string;
}

/**
 * One row of a bill's amount history, oldest first from the server (ADR-0056).
 *
 * `effectiveFrom` is `null` for the first row, which has always applied and cannot be removed.
 */
export interface BillTermsRow {
  id: string;
  effectiveFrom: string | null;
  expectedAmount: string;
  currency: string;
  amountVaries: boolean;
  tolerance: string | null;
}

/**
 * What a household is recording about one occurrence.
 *
 * **No version**: the URL is valid before anything exists at it, and recording the same status
 * twice is the same request twice (ADR-0032). `actualAmount` and `paidDate` belong to `PAID` and
 * are both optional there — the one-tap case is "I paid it", which means what was budgeted.
 *
 * `today` is the device's own date, which is what "today" means when `paidDate` is absent. The
 * server's clock is UTC; without it, the morning of the 1st east of UTC is the month before.
 */
export interface RecordStatusRequest {
  status: OccurrenceStatus;
  actualAmount?: string;
  paidDate?: string;
  today?: string;
  /** "Paid from": the same save records the spending in this account. `PAID` only. */
  paidFromAccountId?: string;
  /** "Use a transaction already recorded": links one nothing owns. Sent alone, `PAID` only. */
  transactionId?: string;
  /**
   * This client's opt-in (#115): a `PAID` that would leave the occurrence with no transaction is
   * refused (`bill-paid-needs-transaction`) rather than ticked. Always sent by this client.
   */
  requireTransaction?: boolean;
  /**
   * Also logs the payment on the debt the bill pays (#127). `PAID` only, and only with
   * `paidFromAccountId` or `transactionId`; omitted, the server behaves as before.
   */
  recordDebtPayment?: boolean;
  /**
   * With `recordDebtPayment` and `transactionId` or `bankMatchToken` (0.8.2): the box was ticked
   * past "already logged", so a second payment is recorded on purpose. Omitted, a link the loan
   * already has logs none and answers `debtPaymentSkipped: 'ALREADY_LOGGED'`.
   */
  secondDebtPayment?: boolean;
  /** The offered bank row to use instead of recording one (rule 30). */
  bankMatchToken?: string;
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
  /** "Also move $600 from Savings" (#212): what the fund covered, back in the same save. */
  moveFromSavings?: boolean;
}

/** Where an income figure came from. Only `MANUAL_ESTIMATE` is written until slice 13. */
export const SOURCES_OF_TRUTH = ['MANUAL_ESTIMATE', 'AUTO'] as const;

export type SourceOfTruth = (typeof SOURCES_OF_TRUTH)[number];

const TRUTH_KEY: Readonly<Record<SourceOfTruth, MessageKey>> = {
  MANUAL_ESTIMATE: 'bills.truth.MANUAL_ESTIMATE',
  AUTO: 'bills.truth.AUTO',
};

export function sourceOfTruthKey(source: string): MessageKey {
  return (SOURCES_OF_TRUTH as readonly string[]).includes(source)
    ? TRUTH_KEY[source as SourceOfTruth]
    : 'bills.truth.unknown';
}

/** How a paycheck's plan figure is worked out (ADR-0044). */
export type PayKind = 'FIXED' | 'HOURLY';

/**
 * One paycheck of a source in the month: a projected row, like a bill occurrence. Received rows
 * carry what really arrived, which replaces the plan figure for that paycheck.
 */
export interface Paycheck {
  incomeSourceId: string;
  /** `YYYY-MM-DD` — the paycheck's identity, and the date its `PUT` and `DELETE` address. */
  payDate: string;
  /** The plan figure under the terms in effect on `payDate`: the low end for hourly pay. */
  plannedAmount: string;
  receivedAmount: string | null;
  currency: string;
  transactionId: string | null;
  received: boolean;
  /** The deposit was written by this receipt (#87), so Undo removes it. Absent from an older server. */
  recordedTransaction?: boolean;
  /** Received with no deposit behind it (#116): a deposit can still be linked. Absent from an older server. */
  receivedWithoutDeposit?: boolean;
}

/**
 * One income source, with what it is worth in the month asked about.
 *
 * **Income projects paychecks** (ADR-0044): one per date the schedule implies — **three for a
 * fortnightly wage in some months**, which is the month the household actually has and not a
 * figure to be averaged flat. Each can be marked received with what really arrived.
 */
export interface IncomeSource {
  id: string;
  name: string;
  /**
   * One paycheck's plan figure under the terms in effect at the month's end — the low end for
   * hourly pay. Not the month's total — see {@link expectedForPeriod}.
   */
  amount: string;
  currency: string;
  payKind: PayKind;
  /** Take-home per hour; with `minHours` and `maxHours`, null unless hourly. */
  hourlyRate: string | null;
  minHours: string | null;
  maxHours: string | null;
  /** The high-end paycheck of hourly terms. */
  maxAmount: string | null;
  schedule: Schedule;
  accountId: string | null;
  accountName: string | null;
  sourceOfTruth: SourceOfTruth;
  active: boolean;
  /** No paycheck before it. */
  startDate: string | null;
  /** A retired source's last day: its paychecks on or before it still count. */
  endDate: string | null;
  /** When it arrives this month, `YYYY-MM-DD`. */
  dates: string[];
  paychecks: Paycheck[];
  /** Received amounts plus the plan for the rest, computed on the server. */
  expectedForPeriod: string;
  createdAt: string;
  updatedAt: string;
  version: number;
}

/** One month's income sources and what they come to. An expectation, not money that arrived. */
export interface IncomeList {
  content: IncomeSource[];
  total: string;
  currency: string;
}

/** Pay terms travel together: `FIXED` with `amount`, or `HOURLY` with the rate and hours. */
export interface PayTermsRequest {
  payKind: PayKind;
  amount?: string;
  hourlyRate?: string;
  minHours?: string;
  maxHours?: string;
}

export interface CreateIncomeRequest extends PayTermsRequest {
  name: string;
  schedule: ScheduleRequest;
  accountId?: string;
  startDate?: string;
}

export interface UpdateIncomeRequest extends Partial<PayTermsRequest> {
  version: number;
  name?: string;
  /** The first pay date new terms apply to. Sent only with them. */
  effectiveFrom?: string;
  schedule?: ScheduleRequest;
  accountId?: string | null;
  startDate?: string | null;
  active?: boolean;
  /** With `active: false`: the last day a paycheck still counts. */
  endDate?: string;
}

/** Marks a paycheck received. No amount means the plan figure arrived. */
export interface ReceivePaycheckRequest {
  receivedAmount?: string;
  transactionId?: string;
  /** Record the deposit in the source's account (#87). Never sent with `transactionId`. */
  recordDeposit?: boolean;
  /** The offered bank row to use as the deposit (rule 30). */
  bankMatchToken?: string;
  /** This client's opt-in (#115): a receipt with no deposit behind it is refused. Always sent. */
  requireDeposit?: boolean;
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
}

/**
 * The **five** terms and the subtraction — the figure the page exists for.
 *
 * **`left` goes negative** and this client renders that rather than clamping it: "you are £180
 * short this month" is the information. The terms are shown beneath it so that a plan counted
 * twice — rent as a bill *and* as an envelope — is visible rather than hidden.
 *
 * **The fourth term is `debtMinimumsNotInBills`** (`debt-plan.md`, decision 2), which changed a
 * figure that had already shipped. Only the minimums *not* already carried by a bill row come off,
 * so a card's minimum is counted once; the rest is already inside `bills`.
 *
 * **The fifth term is `goalsSetAside`** (`goals.md`, decision 2), which changed the figure again in
 * slice 11. A household with no goals has a fifth term of zero.
 *
 * **`owed` is never part of the subtraction.** It is a balance, not a monthly commitment, and
 * taking it off would tell a household owing £26,000 that it has nothing to spend this month.
 */
export interface PeriodSummary {
  /** `YYYY-MM`. */
  period: string;
  income: string;
  /** The month's bills, paid or not: a paid bill is not money still available. */
  bills: string;
  billsOutstanding: string;
  billsOverdue: string;
  envelopesAllocated: string;
  /** The total debt balance — the **Owed** card. Not subtracted; see the type's own notes. */
  owed: string;
  /**
   * How many debts there are, **in every currency**.
   *
   * `owed`, `debtMinimums` and `debtMinimumsNotInBills` are the household's base currency only
   * (ADR-0022), so a household with a foreign-currency debt gets a count and a total that do not
   * describe the same set. The card says so rather than implying they match.
   */
  debtCount: number;
  /** Every active debt's minimum, in the base currency. Reported so the fourth term adds up. */
  debtMinimums: string;
  /** The only debt figure `left` loses: the minimums no bill row already carries this month. */
  debtMinimumsNotInBills: string;
  /**
   * The fifth term (`goals.md`, decision 2): what the month's goals set aside — each unarchived,
   * base-currency goal counting the greater of its plan and what was recorded. `left` loses it.
   */
  goalsSetAside: string;
  /** How many goals that figure was summed over. */
  goalsCounted: number;
  /**
   * What the debt plan puts towards debt beyond its minimums, or `null` with no plan or one below
   * them. Counted in `debtPayments` and taken off `left` (ADR-0052).
   */
  debtPlanExtra: string | null;
  /** Always false since ADR-0052: the extra is inside `left`. Kept so the shape does not change. */
  debtPlanExtraExceedsLeft: boolean;
  /** Negative when the month does not add up. Never clamp it. */
  left: string;
  currency: string;
  /**
   * `income − left`, as one figure with four parts (ADR-0049). Absent from a server older than
   * 0.5.0, so every reader falls back to the five terms above.
   */
  committed?: string;
  /** `bills` less the bills that pay a debt's minimum. */
  billsExcludingDebts?: string;
  /** Every debt's payment this month: by its bill, or at its minimum. */
  debtPayments?: string;
  breakdown?: CommittedBreakdown;
  /** Envelopes spent past their allocation (ADR-0064). Absent from a server older than #108. */
  overPlan?: string;
  /** Spending nothing in the plan owns (ADR-0064). Absent from a server older than #108. */
  notInPlan?: string;
  /**
   * #161: money moved into investments this month, less what came back out, never below zero.
   * Not spending, but it comes off what's left. Absent from an older server.
   */
  movedToInvestments?: string;
}

/** Why an item adds nothing to the month. A reason this client does not know shows no words. */
export type NotCountedReason =
  'NOTHING_THIS_MONTH' | 'OTHER_CURRENCY' | 'ARCHIVED' | 'COVERED_BY_PLAN' | 'PAID_OFF_BY_PLAN';

export interface CommittedItem {
  id: string;
  name: string;
  amount: string;
}

export interface NotCountedItem {
  id: string;
  name: string;
  reason: NotCountedReason | string;
  /** An envelope that repeats every month from this later month, `YYYY-MM`; else null. */
  repeatsFrom?: string | null;
}

export interface CommittedLine {
  amount: string;
  items: CommittedItem[];
  notCounted: NotCountedItem[];
}

export interface DebtPaymentItem extends CommittedItem {
  /** The bill that pays it this month, or `null` when it counts at its minimum. */
  billId: string | null;
  billName: string | null;
}

/**
 * One planned extra debt payment in the viewed month (ADR-0057). `counted` is the part the budget
 * counts, whether or not it is paid yet; a payment never moves What's left. Base currency only.
 */
export interface BreakdownPlannedExtra {
  id: string;
  /** `null` is *Let the plan decide*. */
  debtId: string | null;
  debtName: string | null;
  /** Where the money goes now: a debt, or none with a `reason`. */
  target: { debtId: string | null; name: string | null; reason: string | null } | null;
  amount: string;
  counted: string;
}

export interface CommittedBreakdown {
  bills: CommittedLine;
  envelopes: CommittedLine;
  debtPayments: CommittedLine & {
    items: DebtPaymentItem[];
    /** The payoff plan's monthly extra, counted in `amount` as its own row; absent or `null`. */
    planExtra?: string | null;
    /** This month's planned extras, each its own row. Absent from a server a release behind. */
    plannedExtras?: BreakdownPlannedExtra[];
  };
  goals: CommittedLine;
  /** New with ADR-0064; absent from an older server, which renders as before. */
  overPlan?: OverPlanLine;
  notInPlan?: NotInPlanLine;
}

/** One envelope spent past its allocation, or an archived one that was spent from. */
export interface OverPlanItem {
  id: string;
  name: string;
  allocated: string;
  spent: string;
  /** The part over: `spent − allocated`, or all of `spent` when archived. */
  amount: string;
  archived: boolean;
}

export interface OverPlanLine {
  amount: string;
  items: OverPlanItem[];
}

/** One outflow no bill, envelope, debt, goal or paycheck owns. */
export interface NotInPlanItem {
  transactionId: string;
  /** `YYYY-MM-DD`. */
  date: string;
  payeeName: string | null;
  accountName: string;
  amount: string;
}

export interface NotInPlanLine {
  amount: string;
  /** The largest outflows, at most 50. */
  items: NotInPlanItem[];
  itemCount: number;
  truncated: boolean;
  /** Always "0.0000" since ADR-0064's amendment; still sent, never shown. */
  refunds: string;
  /** Money taken out of a goal, netted against the spending. */
  goalWithdrawals: string;
  /** Always empty since ADR-0064's amendment; still sent, never shown. */
  notCounted: NotCountedItem[];
}

/** Whether a figure the server sent is negative, read from its sign and never from a parse. */
export function isNegative(amount: string): boolean {
  return amount.trimStart().startsWith('-');
}

/** How often a steady charge comes (#98). A bill has no quarterly schedule, so none is offered. */
export type SuggestionCadence = 'WEEKLY' | 'FORTNIGHTLY' | 'MONTHLY' | 'YEARLY';

/**
 * "Looks like a bill" (#98, `docs/features/bills-and-income.md`): one payee's steady charges on one
 * account, with no bill covering them. Worked out by the server from the household's own rows;
 * nothing is created until the person adds it. Amounts are strings (ADR-0006).
 */
export interface BillSuggestion {
  payeeId: string;
  payeeName: string;
  accountId: string;
  accountName: string | null;
  amount: string;
  amountVaries: boolean;
  tolerance: string | null;
  cadence: SuggestionCadence;
  occurrences: number;
  lastDate: string;
  nextDate: string;
  categoryId: string | null;
  schedule: Schedule;
}

/** What "Add it" fills the bill form with. */
export interface BillDraft {
  name: string;
  expectedAmount: string;
  amountVaries: boolean;
  tolerance: string | null;
  categoryId: string | null;
  paidFromAccountId: string | null;
  schedule: Schedule;
}

export function cadenceKey(cadence: SuggestionCadence): MessageKey {
  switch (cadence) {
    case 'WEEKLY':
      return 'bills.suggest.cadence.WEEKLY';
    case 'FORTNIGHTLY':
      return 'bills.suggest.cadence.FORTNIGHTLY';
    case 'MONTHLY':
      return 'bills.suggest.cadence.MONTHLY';
    case 'YEARLY':
      return 'bills.suggest.cadence.YEARLY';
  }
}

/** The bill form's starting point for a suggestion: its name, amount and schedule. */
export function draftFrom(suggestion: BillSuggestion): BillDraft {
  return {
    name: suggestion.payeeName.slice(0, 60),
    expectedAmount: suggestion.amount,
    amountVaries: suggestion.amountVaries,
    tolerance: suggestion.tolerance,
    categoryId: suggestion.categoryId,
    paidFromAccountId: suggestion.accountId,
    schedule: suggestion.schedule,
  };
}
