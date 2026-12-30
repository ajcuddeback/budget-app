import { CreditUsage } from '../../../shared/credit-usage';
import { CheckState } from '../../bank/data/bank-check';
import { PlannedExtra } from './planned-extra.models';
import { MessageKey } from '../../../core/i18n/messages';

/**
 * The wire shapes of the debt API, as `DebtResponses.java` sends them.
 *
 * **Every amount and the rate are strings and stay strings** (ADR-0006). Nothing in this feature
 * parses one: the server computes and the client displays, and the only numbers here are counts,
 * rungs and a month stride — things that were never money.
 *
 * **Every solver figure travels with its source.** A figure the app worked out must never be
 * mistaken for one the household asserted, which is what {@link TermSource} is for and why the
 * screens render a `Solved` tag from it rather than guessing from nullability.
 */

/** How a term got its value. `FROM_PLAN` is the payment the ladder allocated. */
export const TERM_SOURCES = ['ENTERED', 'SOLVED', 'FROM_PLAN'] as const;

export type TermSource = (typeof TERM_SOURCES)[number];

const TERM_SOURCE_KEY: Readonly<Record<TermSource, MessageKey>> = {
  ENTERED: 'debt.source.ENTERED',
  SOLVED: 'debt.source.SOLVED',
  FROM_PLAN: 'debt.source.FROM_PLAN',
};

export function termSourceKey(source: string): MessageKey {
  return (TERM_SOURCES as readonly string[]).includes(source)
    ? TERM_SOURCE_KEY[source as TermSource]
    : 'debt.source.unknown';
}

export type DebtKind = 'CREDIT_CARD' | 'INSTALLMENT';

/** What the household calls a debt. A label: the arithmetic is the same for every one. */
export const DEBT_TYPES = [
  'CREDIT_CARD',
  'LINE_OF_CREDIT',
  'CAR_LOAN',
  'STUDENT_LOAN',
  'MORTGAGE',
  'PERSONAL_LOAN',
  'MEDICAL',
  'OTHER',
] as const;

export type DebtType = (typeof DEBT_TYPES)[number];

const DEBT_TYPE_KEY: Readonly<Record<DebtType, MessageKey>> = {
  CREDIT_CARD: 'debt.type.CREDIT_CARD',
  LINE_OF_CREDIT: 'debt.type.LINE_OF_CREDIT',
  CAR_LOAN: 'debt.type.CAR_LOAN',
  STUDENT_LOAN: 'debt.type.STUDENT_LOAN',
  MORTGAGE: 'debt.type.MORTGAGE',
  PERSONAL_LOAN: 'debt.type.PERSONAL_LOAN',
  MEDICAL: 'debt.type.MEDICAL',
  OTHER: 'debt.type.OTHER',
};

export function debtTypeKey(type: string): MessageKey {
  return (DEBT_TYPES as readonly string[]).includes(type)
    ? DEBT_TYPE_KEY[type as DebtType]
    : 'debt.type.unknown';
}

/**
 * The kind a type decides: a credit card and a line of credit revolve, and every other type is an
 * installment.
 */
export function kindOfType(type: DebtType): DebtKind {
  return type === 'CREDIT_CARD' || type === 'LINE_OF_CREDIT' ? 'CREDIT_CARD' : 'INSTALLMENT';
}

/**
 * Where a balance came from. **The UI never renders two of these identically.**
 *
 * `LINKED_STATEMENT` is not reachable in slice 10 and is listed because the server can send it.
 */
export const BALANCE_SOURCES = ['CONFIRMED', 'ESTIMATED', 'LINKED_STATEMENT'] as const;

export type BalanceSource = (typeof BALANCE_SOURCES)[number];

const BALANCE_SOURCE_KEY: Readonly<Record<BalanceSource, MessageKey>> = {
  CONFIRMED: 'debt.balanceSource.CONFIRMED',
  ESTIMATED: 'debt.balanceSource.ESTIMATED',
  LINKED_STATEMENT: 'debt.balanceSource.LINKED_STATEMENT',
};

export function balanceSourceKey(source: string): MessageKey {
  return (BALANCE_SOURCES as readonly string[]).includes(source)
    ? BALANCE_SOURCE_KEY[source as BalanceSource]
    : 'debt.balanceSource.unknown';
}

/** How a payment row got here. Slice 10 writes the first and the third. */
export const PAYMENT_PROVENANCES = ['USER_LOGGED', 'AUTO_MATCHED', 'STATEMENT_CORRECTION'] as const;

export type PaymentProvenance = (typeof PAYMENT_PROVENANCES)[number];

const PROVENANCE_KEY: Readonly<Record<PaymentProvenance, MessageKey>> = {
  USER_LOGGED: 'debt.provenance.USER_LOGGED',
  AUTO_MATCHED: 'debt.provenance.AUTO_MATCHED',
  STATEMENT_CORRECTION: 'debt.provenance.STATEMENT_CORRECTION',
};

export function provenanceKey(provenance: string): MessageKey {
  return (PAYMENT_PROVENANCES as readonly string[]).includes(provenance)
    ? PROVENANCE_KEY[provenance as PaymentProvenance]
    : 'debt.provenance.unknown';
}

export const PAYOFF_STRATEGIES = ['AVALANCHE', 'SNOWBALL', 'CUSTOM'] as const;

export type PayoffStrategy = (typeof PAYOFF_STRATEGIES)[number];

const STRATEGY_KEY: Readonly<Record<PayoffStrategy, MessageKey>> = {
  AVALANCHE: 'debt.strategy.AVALANCHE',
  SNOWBALL: 'debt.strategy.SNOWBALL',
  CUSTOM: 'debt.strategy.CUSTOM',
};

export function strategyKey(strategy: string): MessageKey {
  return (PAYOFF_STRATEGIES as readonly string[]).includes(strategy)
    ? STRATEGY_KEY[strategy as PayoffStrategy]
    : 'debt.strategy.unknown';
}

export function isPayoffStrategy(value: string): value is PayoffStrategy {
  return (PAYOFF_STRATEGIES as readonly string[]).includes(value);
}

/**
 * Why there is no projection. **Not an error**: `never-clears` is a fact about the terms, or about
 * a plan that pays nothing at all.
 */
export const PROJECTION_REASONS = ['never-clears'] as const;

export type ProjectionReason = (typeof PROJECTION_REASONS)[number];

const REASON_KEY: Readonly<Record<ProjectionReason, MessageKey>> = {
  'never-clears': 'debt.reason.neverClears',
};

export function projectionReasonKey(reason: string): MessageKey {
  return (PROJECTION_REASONS as readonly string[]).includes(reason)
    ? REASON_KEY[reason as ProjectionReason]
    : 'debt.reason.unknown';
}

/**
 * One debt, exactly as `DebtResponse` sends it.
 *
 * Four of these fields are the ones a screen gets wrong by rendering them as though they were
 * ordinary, and each is called out where it is used:
 *
 * - **`planExtra` can be negative** (ADR-0036) — a debt owing less than its own minimum, cleared
 *   in month 1. `planMinimum + planExtra` is what was really allocated, so the figure is true, but
 *   "extra &minus;$65" is not a sentence.
 * - **`apr` is null with `aprDerivable: false`** for a rate that was neither entered nor can be
 *   worked out. The screen says the rate is not available; it never prints 0%.
 * - **`balanceStale`** means the estimate has run past twelve months. The screen asks for a
 *   statement figure instead of showing a year of extrapolation.
 * - **`progressPercent` is null** when there is no original balance. Absent, never 0%.
 */
export interface Debt {
  id: string;
  /**
   * `YYYY-MM`: the month of the next change of terms already scheduled, or `null`. Absent from a
   * server a release behind, which reads as none (ADR-0056).
   */
  nextTermsChange?: string | null;
  name: string;
  kind: DebtKind;
  type: DebtType;
  servicer: string | null;
  /** The debt's own currency — an account-linked debt takes the account's (ADR-0022). */
  currency: string;
  /** Derived: the anchor rolled forward by the payments after it. Never stored. */
  balance: string;
  balanceSource: BalanceSource;
  balanceAsOf: string;
  /** How many months were assumed to reach {@link balance}. Zero for a confirmed figure. */
  estimatedMonths: number;
  /** Past the estimation cap: show the last confirmed figure and ask for a statement. */
  balanceStale: boolean;
  anchorBalance: string;
  anchorDate: string;
  /** `null` when neither entered nor derivable — see {@link aprDerivable}. A percentage. */
  apr: string | null;
  aprSource: TermSource;
  /** `false` with a null `apr` means no rate follows from the figures. Never render 0%. */
  aprDerivable: boolean;
  minimumPayment: string;
  originalBalance: string | null;
  paidOffSoFar: string | null;
  /** A percentage of {@link originalBalance}. `null` when there is none. */
  progressPercent: string | null;
  payment: string | null;
  paymentSource: TermSource;
  monthsLeft: number | null;
  /** `YYYY-MM`. Months, not days — monthly arithmetic cannot be day-accurate. */
  payoffMonth: string | null;
  horizonSource: TermSource;
  totalInterestLeft: string | null;
  /** Set when the projection is null. `never-clears` is the common real case. */
  projectionReason: string | null;
  /** `null` for a debt outside the ladder: archived, settled, or at zero. */
  rung: number | null;
  planMinimum: string | null;
  /** **Can be negative** (ADR-0036). See the type's own notes. */
  planExtra: string | null;
  accountId: string | null;
  /**
   * A card added to the plan from its own page: what it owes is the card's ledger, and it is paid
   * there, so this page records no payment and no statement for it. Absent from an older server.
   */
  balanceFromAccount?: boolean;
  /**
   * A revolving debt's own credit limit (#64), or `null`. Ignored while `creditLimitFromCard`:
   * then the limit is the card's, entered on the card. All three absent from an older server.
   */
  creditLimit?: string | null;
  creditLimitFromCard?: boolean;
  /** The balance against the limit in force, with the household's level; `null` without one. */
  creditUsage?: CreditUsage | null;
  /**
   * For a loan the bank keeps (#165), when Nightjar Budget last reached the bank and whether it is
   * failing to now (#174); `null` for any other debt, and absent from a server a release behind.
   */
  bankCheck?: CheckState | null;
  billId: string | null;
  /** "Where to pay", as stored; absent from an older server. */
  payUrl?: string | null;
  /** The address to show — the debt's own, else its bill's — and its host, the visible text. */
  payAtUrl?: string | null;
  payAtHost?: string | null;
  customOrder: number | null;
  archived: boolean;
  paidOffAt: string | null;
  paymentCount: number;
  version: number;
  // Optional below: a server that predates them sends none, and the page shows what it did.
  /** Per payment of the linked bill, none of which reduces the balance (ADR-0047). */
  escrowPerPayment?: string | null;
  insurancePerPayment?: string | null;
  feesPerPayment?: string | null;
  /** The household's own regular extra, every month. */
  extraPerMonth?: string | null;
  billSplitConfirmed?: boolean;
  /** What one payment of the linked bill is made of; null without a cadence. */
  billPayment?: BillPayment | null;
  originalTermMonths?: number | null;
  originationCheck?: OriginationCheck | null;
  /** The household rolls nothing onto this debt. */
  noRollOver?: boolean;
  /** `YYYY-MM`: when the plan clears it, beside its own `payoffMonth`. */
  planPayoffMonth?: string | null;
  rollOver?: RollOver | null;
  /**
   * The hand-kept debt this card-backed one took over from, by Follow the linked card (ADR-0092),
   * or `null`. Absent from a server a release behind.
   */
  replacesDebtId?: string | null;
}

/** What one payment of the linked bill is made of (ADR-0047). Every figure is the server's. */
export interface BillPayment {
  schedule: 'MONTHLY' | 'FORTNIGHTLY' | 'WEEKLY';
  paymentsPerYear: number;
  billAmount: string;
  minimumPerPayment: string;
  escrow: string;
  insurance: string;
  fees: string;
  towardTheLoan: string;
  extraPerPayment: string;
  partsExceedBill: boolean;
  /** The bill is above the minimum and nobody has said what the rest is: ask. */
  needsConfirming: boolean;
  unexplained: string;
}

/** The minimum against the annuity formula for the original terms. Never replaces it. */
export interface OriginationCheck {
  originalBalance: string;
  apr: string;
  termMonths: number;
  formulaPayment: string;
  minimumPayment: string;
  agrees: boolean;
}

/** When the plan's money starts rolling onto a debt. */
export interface RollOver {
  fromMonth: string;
  afterDebtId: string;
  afterName: string;
  amount: string;
  ownPayment: string;
  rolledIn: string;
}

/** Interest saved against each debt at its own minimum. Null figures carry a reason. */
export interface InterestSaved {
  baselineInterest: string | null;
  planInterest: string | null;
  saved: string | null;
  baselinePayoffMonth: string | null;
  planPayoffMonth: string | null;
  monthsSooner: number | null;
  /** `rate-unknown` for a debt with no rate, which has no saving to work out. */
  reason: string | null;
  /** In a group's or the plan's total, the debts with no rate it leaves out. Absent from an
   *  older server. */
  excludedNoRate?: number;
}

/** Before and after: each debt at its own minimum against the plan. */
export interface BeforeAfter {
  baselineBalance: SeriesPoint[];
  planBalance: SeriesPoint[];
  baselineInterest: SeriesPoint[];
  planInterest: SeriesPoint[];
  seriesMonthStride: number;
}

/**
 * A running total held at its last figure across the months another series runs on: interest
 * paid so far stops growing once the plan clears, it does not vanish. Only for cumulative series —
 * a balance that ends has ended.
 */
export function heldFlat(total: SeriesPoint[], longer: SeriesPoint[]): SeriesPoint[] {
  const last = total.at(-1);
  if (last === undefined) {
    return total;
  }
  return [
    ...total,
    ...longer
      .filter((point) => point.month > last.month)
      .map((point) => ({
        month: point.month,
        balance: last.balance,
      })),
  ];
}

/** Why there is no saving to show, worded; anything new reads as the plan not clearing. */
export function savedReasonKey(reason: string | null): MessageKey {
  return reason === 'baseline-never-clears'
    ? 'debt.saved.reason.baseline-never-clears'
    : reason === 'rate-unknown'
      ? 'debt.saved.reason.rate-unknown'
      : 'debt.saved.reason.never-clears';
}

/** "This excludes 1 debt with no rate", or nothing when a total leaves none out. */
export function excludedNoRateKey(
  saved: InterestSaved,
): { key: MessageKey; params?: { count: number } } | null {
  const count = saved.excludedNoRate ?? 0;
  if (count === 0 || saved.reason === 'rate-unknown') {
    return null;
  }
  return count === 1
    ? { key: 'debt.saved.excludesOne' }
    : { key: 'debt.saved.excludesMany', params: { count } };
}

/** One debt type the household has, sorted soonest cleared first. */
export interface TypeGroup {
  type: string;
  currency: string;
  debtCount: number;
  owed: string;
  debtFreeMonth: string | null;
  paidOffMonth: string | null;
  reason: string | null;
  series: SeriesPoint[];
  seriesMonthStride: number;
  interestSaved: InterestSaved | null;
}

/** A debt's amortization schedule, by year. */
export interface Schedule {
  source: 'PLAN' | 'OWN';
  currency: string;
  payoffMonth: string | null;
  totalInterest: string | null;
  totalPaid: string | null;
  reason: string | null;
  years: ScheduleYear[];
}

export interface ScheduleYear {
  year: number;
  paid: string;
  interest: string;
  principal: string;
  closingBalance: string;
  months: ScheduleMonth[];
}

export interface ScheduleMonth {
  month: string;
  openingBalance: string;
  paid: string;
  interest: string;
  principal: string;
  closingBalance: string;
  /** Of `paid`, what a planned extra added (ADR-0057). Absent or `null` in a month with none. */
  plannedExtra?: string | null;
}

/**
 * Every debt, with the figures Bills &amp; Income shares. **Not a page envelope**: the plan ranks
 * every debt and these totals are sums over all of them, and the per-household cap is what makes
 * that safe.
 *
 * **`debtCount` spans every currency while `owed` and `debtMinimums` are the household's base
 * currency only** (ADR-0022). A household with a foreign-currency debt therefore gets a count and
 * a total that do not correspond, and a screen must not imply they do.
 *
 * **There is deliberately no `debtMinimumsNotInBills` here.** The split of the minimums depends on
 * which bills a *given month's* bills term actually carries — a retired bill, a yearly bill
 * outside its month and a skipped occurrence all leave `bill_id` in place while contributing
 * nothing to that month — and this endpoint names no month, so it could only answer by guessing.
 * The split lives on `GET /api/periods/{period}/summary`, where it is derived from the very bills
 * the subtraction is made from, so both halves of one sum read one object.
 */
export interface DebtList {
  debts: Debt[];
  strategy: PayoffStrategy;
  /** The base currency `owed` and `debtMinimums` are in. */
  currency: string;
  owed: string;
  debtMinimums: string;
  debtCount: number;
}

/** One point on a chart: what is still owed at the start of that month. */
export interface SeriesPoint {
  /** `YYYY-MM`. */
  month: string;
  balance: string;
}

/**
 * One debt and the two lines its chart draws.
 *
 * `seriesMonthStride` is how many months one point stands for — more than 1 for a plan that runs
 * long, because the line is **thinned rather than truncated**. A client that assumed one point per
 * month would mislabel the axis of exactly the long plan the cap exists for.
 */
export interface DebtDetail {
  debt: Debt;
  pace: SeriesPoint[];
  atMinimum: SeriesPoint[];
  /**
   * The plan with the household's planned extra payments added. Non-empty only when a planned extra
   * reaches this debt. An older server omits it, so read a missing field as empty.
   */
  inYourPlan?: SeriesPoint[] | null;
  seriesMonthStride: number;
  /** True when paying the minimum *is* the plan, so one line is the whole story. */
  atMinimumIsTheSameLine: boolean;
  interestSaved?: InterestSaved | null;
  beforeAfter?: BeforeAfter | null;
}

/** One payment, with the split as it was recorded and how the row got here. */
export interface DebtPayment {
  id: string;
  debtId: string;
  paidDate: string;
  currency: string;
  amount: string;
  /** Stored as at the time: a later rate change must not rewrite history. */
  interest: string;
  principal: string;
  balanceAfter: string;
  provenance: PaymentProvenance;
  /** Evidence of a real movement, never the authority for it (ADR-0035). */
  transactionId: string | null;
  billOccurrenceId: string | null;
  /**
   * Which account the money left — **not** the account the debt is held at.
   *
   * A card is *at* Northbank (`Debt.accountId`) and *paid from* checking (this). Conflating the two
   * would send slice 16's matching to the wrong ledger. Nothing is written to the named account:
   * logging a payment moves no balance and writes no transaction (ADR-0035).
   */
  paidFromAccountId: string | null;
  note: string | null;
  /** The planned extra this payment counts toward, and how much of it does (ADR-0057). */
  plannedExtraId?: string | null;
  plannedExtraPart?: string | null;
  /**
   * Set when a card payment logged this one (#66, ADR-0058): it is the card payment's, so it has no
   * Edit and no Delete of its own and the server refuses both (`409 debt-payment-from-card`). Undo
   * the card payment instead. Absent from a server a release behind.
   */
  fromCardPayment?: FromCardPayment | null;
  /**
   * True when logging this payment also wrote the money-out transaction (#88), so deleting the
   * payment deletes it and the paid-from account's balance moves back. Absent from an older server.
   */
  recordedTransaction?: boolean;
  version: number;
}

/** The card payment that logged a debt payment. The name is `null` once its account is gone. */
export interface FromCardPayment {
  transferGroupId: string;
  fromAccountName: string | null;
}

/**
 * What logging a payment **would** record, without recording it.
 *
 * Built by the server through the same code as logging, so it cannot disagree with what gets
 * stored. The browser holds no second copy of `balance × apr ÷ 1200` to drift from it — which is
 * the whole reason this is a request rather than a calculation.
 */
export interface PaymentPreview {
  currency: string;
  interest: string;
  principal: string;
  balanceBefore: string;
  balanceAfter: string;
  /**
   * Why the interest is what it is (ADR-0043: interest is charged once per debt per month).
   * `CARRIED` — the first payment dated in `interestMonth`, so it carries that month's interest;
   * `ALREADY_CARRIED` — an earlier payment did, so this one is all principal; `NONE` — nothing to
   * charge. Optional so an older server's preview still renders its split.
   */
  monthInterest?: 'CARRIED' | 'ALREADY_CARRIED' | 'NONE';
  /** `YYYY-MM`: the month that decision was taken for. */
  interestMonth?: string;
  /**
   * `YYYY-MM-DD` dates of the debt's bill still due in the payment's month (#176): one is
   * answered by a payment that moves money; with more, the sheet asks which. Absent from an
   * older server, and empty for a debt with no bill.
   */
  billDatesDue?: string[];
  /**
   * The next bill date this payment may pay when it is near none (#176): the sheet asks "Is this
   * the {date} payment?", and Yes sends it as `billDueDate`. Absent from an older server.
   */
  possibleDueDate?: string | null;
  /**
   * `YYYY-MM-DD` bill dates still open near the payment when two or more are (0.8.3), nearest
   * first: the payment's bill date is decided once, as it is logged, so the sheet asks "Which bill
   * date is this for?" and sends the answer as `billDueDate`. Absent from an older server.
   */
  billDatesNear?: string[];
  /**
   * What the debt's bill already recorded in the payment's month (#176): a statement name, a
   * charge rule or a Mark paid paid it down. The sheet says so, and sends `confirmSecondPayment`
   * only when the person says this is another payment. Absent or `null` when there is none, and
   * from an older server.
   */
  /** `dueDate`: the bill date it paid; absent from a server a release behind. */
  paidByItsBill?: { amount: string; paidDate: string; dueDate?: string | null } | null;
}

/**
 * Whether a response really is a preview.
 *
 * `unknown` plus a guard rather than a cast: this figure goes straight onto the screen beside the
 * word "interest", and a body that is merely *shaped* like JSON would render as a split with
 * three blanks in it. Anything that does not answer in amounts is treated as no preview at all,
 * and the sheet says the split will come once the payment is recorded.
 */
export function isPaymentPreview(value: unknown): value is PaymentPreview {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    typeof candidate['currency'] === 'string' &&
    isAmount(candidate['interest']) &&
    isAmount(candidate['principal']) &&
    isAmount(candidate['balanceAfter'])
  );
}

function isAmount(value: unknown): boolean {
  return typeof value === 'string' && /^-?\d{1,15}(\.\d{1,4})?$/.test(value);
}

/** One page of a debt's history — the envelope every collection returns. */
export interface DebtPaymentPage {
  content: DebtPayment[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** One debt's place in the ladder, and what the plan allocates it in the first month. */
export interface Rung {
  rung: number;
  debtId: string;
  name: string;
  kind: DebtKind;
  servicer: string | null;
  balance: string;
  apr: string | null;
  aprDerivable: boolean;
  minimum: string;
  /** **Negative** where a rung owes less than its minimum and clears at once (ADR-0036). */
  extra: string;
  /** `minimum + extra`, computed by the server. The figure the household will act on. */
  monthlyAmount: string;
  payoffMonth: string | null;
  totalInterest: string | null;
  type?: string;
  interestSaved?: InterestSaved | null;
  noRollOver?: boolean;
  rollOver?: RollOver | null;
}

/**
 * One strategy's answer. **Both named strategies are projected whichever is selected** — the
 * comparison card is a product requirement, not a view of the selection.
 */
export interface StrategyProjection {
  strategy: PayoffStrategy;
  /** `YYYY-MM`, or null when a debt does not clear — never a date that ignores it. */
  debtFreeMonth: string | null;
  /** When rung 1 clears. Reported on its own because it is snowball's whole argument. */
  firstWinMonth: string | null;
  totalInterest: string | null;
  reason: string | null;
  /** Empty on the two comparison projections: the table is drawn once, for the selection. */
  rungs: Rung[];
  series: SeriesPoint[];
  seriesMonthStride: number;
  /** From which month the plan no longer needs part of its money, and how much. */
  returned?: { fromMonth: string; amount: string } | null;
}

/**
 * One currency's ladder.
 *
 * `monthlyAmount` is what **this group's** projection assumed: its minimums, plus the household's
 * extra for its own currency. Any other currency is projected at its minimums, because an extra
 * exists in one currency and cannot be allocated in another without a rate the instance may not
 * have (ADR-0022). `surplus` is the extra the group allocates.
 */
export interface CurrencyGroup {
  currency: string;
  planCurrency: boolean;
  monthlyAmount: string;
  minimums: string;
  surplus: string;
  owed: string;
  /** Always false: minimums are always planned. Sent for a client that still reads it. */
  belowMinimums: boolean;
  selected: StrategyProjection;
  avalanche: StrategyProjection;
  snowball: StrategyProjection;
  /** The selected order with no extra — the chart's comparison line. Null with no extra. */
  minimumsOnly: StrategyProjection | null;
  /** How much sooner, and cheaper, the extra clears the group. Null unless both clear. */
  monthsSavedByExtra: number | null;
  interestSavedByExtra: string | null;
  interestSaved?: InterestSaved | null;
  beforeAfter?: BeforeAfter | null;
}

/** A paid-off debt whose minimum the plan keeps. */
export interface FreedMinimum {
  debtId: string;
  name: string;
  minimum: string;
}

/** The plan: the selection, the order, both projections and the comparison. */
export interface Plan {
  strategy: PayoffStrategy;
  currency: string;
  /**
   * The total: the minimums, plus the minimums paid-off debts freed, plus `extraAmount`, worked out
   * by the server on every read.
   */
  monthlyAmount: string;
  /** What the household puts towards debt each month on top of its minimums. */
  extraAmount: string;
  /** The sum of every ranked debt's minimum, in the base currency. */
  minimums: string;
  /** The minimums of the debts the plan has paid off, kept in it and rolling down (ADR-0046). */
  freedAmount: string;
  /** The debts `freedAmount` came from, so the page can name them. */
  freedFrom: FreedMinimum[];
  /** Zero is the empty state: the page says what it is for rather than charting nothing. */
  debtCount: number;
  mixedCurrency: boolean;
  /** One per currency, the household's base currency first. */
  currencies: CurrencyGroup[];
  version: number;
  /** One per debt type, soonest cleared first. Absent from an older server. */
  groups?: TypeGroup[];
  /** Planned extras for this month and later, nearest first. Absent from an older server. */
  plannedExtras?: PlannedExtra[];
}

/** A solved term set, with the one field that was derived named. */
export interface SolvedTerms {
  currency: string;
  balance: string;
  apr: string | null;
  payment: string | null;
  monthsLeft: number | null;
  payoffMonth: string | null;
  totalInterest: string | null;
  solvedField: string | null;
  reason: string | null;
  series: SeriesPoint[];
  seriesMonthStride: number;
  bisectionSteps: number;
}

// ------------------------------------------------------------------------------------ requests

/**
 * A debt to record.
 *
 * `apr` is required **unless** a payment and a horizon are both given — the installment-loan case,
 * where the statement names a balance, a payment and a term but never the rate.
 */
export interface CreateDebtRequest {
  name: string;
  payUrl?: string;
  /** Sent beside `type`, which decides it: the server refuses a pair that disagrees. */
  kind: DebtKind;
  type: DebtType;
  servicer?: string;
  currency?: string;
  balance: string;
  /** `YYYY-MM-DD` — the date the balance was true, which is what makes it an anchor. */
  balanceDate: string;
  apr?: string;
  minimumPayment: string;
  originalBalance?: string;
  payment?: string;
  monthsLeft?: number;
  /** `YYYY-MM`. One unknown with two faces: sending this *and* `monthsLeft` is a `400`. */
  payoffMonth?: string;
  accountId?: string;
  billId?: string;
  escrowPerPayment?: string;
  insurancePerPayment?: string;
  feesPerPayment?: string;
  extraPerMonth?: string;
  billSplitConfirmed?: boolean;
  originalTermMonths?: number;
  noRollOver?: boolean;
  /** A revolving debt's own limit (#64); refused on a debt held at a card. */
  creditLimit?: string;
}

/**
 * The terms editor's change, and **the three-way `PATCH` this feature turns on**.
 *
 * For every solver field: **absent** leaves it exactly as it was, an **explicit `null`** releases
 * it so the server solves it, and a **value** enters it. The server never infers "absent means
 * release" — a field dropped by accident would silently change what the household believes about
 * its own payoff date, which is why {@link buildDebtPatch} builds this key by key.
 *
 * In TypeScript that distinction is `'apr' in patch` versus `patch.apr === null`, and it survives
 * `JSON.stringify` because an absent property is not serialized while an explicit null is.
 */
export interface UpdateDebtRequest {
  version: number;
  name?: string;
  /** Three-way: absent keeps it, `null` clears it. */
  payUrl?: string | null;
  /** Sets the kind as well. */
  type?: DebtType;
  /** Three-way. A blank string is a clear, which the server treats as a cleared servicer. */
  servicer?: string | null;
  minimumPayment?: string;
  /** Three-way. */
  originalBalance?: string | null;
  /** Three-way (#64). Only on a revolving debt not held at a card. */
  creditLimit?: string | null;
  /** Three-way. `null` **releases the rate to the solver** — the field becomes `Solved`. */
  apr?: string | null;
  /** Three-way. `null` hands the payment back to the plan's allocation. */
  payment?: string | null;
  /** Three-way, and one unknown with `payoffMonth`: entering one face clears the other. */
  monthsLeft?: number | null;
  /** Three-way. `YYYY-MM`. */
  payoffMonth?: string | null;
  /** Three-way. */
  accountId?: string | null;
  /** Three-way. Clearing it starts counting that minimum into Bills &amp; Income. */
  billId?: string | null;
  /** Three-way. Only `CUSTOM` stores an order. */
  customOrder?: number | null;
  /** Three-way, each. Sending any of the three parts confirms the bill's split. */
  escrowPerPayment?: string | null;
  insurancePerPayment?: string | null;
  feesPerPayment?: string | null;
  extraPerMonth?: string | null;
  billSplitConfirmed?: boolean;
  originalTermMonths?: number | null;
  noRollOver?: boolean;
  /**
   * `YYYY-MM`: the first month a change to the dated terms applies to (ADR-0056). Sent only with
   * a dated change beside it — the server answers `400` to a month with nothing to date. Absent is
   * the current month. Earlier months are allowed.
   */
  effectiveMonth?: string;
}

/** The amount a sheet is about to record, asked about before it is. */
export interface PreviewPaymentRequest {
  amount: string;
  /**
   * `YYYY-MM-DD`: the date the sheet will record. Which month's interest the payment carries
   * depends on it (ADR-0043), so a back-dated payment is previewed for its own month.
   */
  paidDate?: string;
}

/** A payment to log. `transactionId` is evidence of a real movement, not authority for it. */
export interface LogPaymentRequest {
  paidDate: string;
  amount: string;
  transactionId?: string;
  billOccurrenceId?: string;
  /** Where a matching charge will be looked for later. Writes nothing to that account. */
  paidFromAccountId?: string;
  /**
   * Also record the money-out transaction on `paidFromAccountId` (#88). Needs the account, and is
   * never combined with `transactionId` or `billOccurrenceId`. Left out when not asked for.
   */
  recordTransaction?: boolean;
  /** The offered bank row to use instead of recording one (rule 30). */
  bankMatchToken?: string;
  note?: string;
  /** Both or neither, and only when the household linked the payment (ADR-0057). */
  plannedExtraId?: string;
  plannedExtraPart?: string;
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
  /** `YYYY-MM-DD`: which of the bill's dates this answers, when the month has two (#176). */
  billDueDate?: string;
  /**
   * The person said this is another payment, although the debt's bill already recorded one that
   * month (#176). Without it such a payment is `409 debt-already-paid-this-month`.
   */
  confirmSecondPayment?: boolean;
  /**
   * "No, it's extra" to *"Is this the {date} payment?"* (#176): on top of the regular payment, it
   * pays no bill date and is never asked about. Absent: matched to a date as before.
   */
  extraPayment?: boolean;
}

/** A correction to a payment. `transactionId` and `note` are three-way. */
export interface CorrectPaymentRequest {
  version: number;
  paidDate?: string;
  amount?: string;
  /** Three-way. */
  transactionId?: string | null;
  /** Three-way. */
  paidFromAccountId?: string | null;
  /** Three-way. */
  note?: string | null;
  /**
   * The link to a planned extra, set **only when the household touched it**: a correction that does
   * not mention it keeps it, and the server refuses a link that no longer fits (ADR-0057).
   */
  plannedExtraId?: string | null;
  plannedExtraPart?: string | null;
}

/** What a statement says is owed, and when that was true. A statement wins. */
export interface ConfirmBalanceRequest {
  balance: string;
  balanceDate: string;
  note?: string;
}

/**
 * The plan's two figures and the household's own order.
 *
 * `customOrder` is debt ids from rung 1 down, or **absent to leave every position alone**: the list
 * is the whole order, so a debt it omits has its position cleared.
 */
export interface UpdatePlanRequest {
  version: number;
  strategy?: PayoffStrategy;
  /** On top of the minimums. The server still reads an older client's `monthlyAmount`. */
  extraAmount?: string;
  customOrder?: string[];
}

/**
 * A term set to solve and not save. Exactly one of `apr`, `payment` and the horizon is left out;
 * the balance is always supplied and never solved.
 */
export interface SolveTermsRequest {
  balance: string;
  currency?: string;
  apr?: string;
  payment?: string;
  monthsLeft?: number;
  payoffMonth?: string;
  firstPaymentMonth?: string;
}

/** **Follow the linked card** (ADR-0092): the card account, and the debt's version as read. */
export interface FollowCardRequest {
  accountId: string;
  version: number;
}
