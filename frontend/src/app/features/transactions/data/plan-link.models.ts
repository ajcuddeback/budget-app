/**
 * Settling an existing transaction against the bill or paycheck it paid (#112).
 * Shapes are exactly what `/api/transactions/{id}/plan-candidates` and `/plan-link` send.
 * Amounts are strings and stay strings (ADR-0006).
 */

import { knownOnTheLoan } from '../../../core/debt-box';

export type PlanLinkKind = 'BILL' | 'INCOME' | 'NONE';

/** Why a transaction cannot be attached: set only with `kind: 'NONE'`. */
export type PlanLinkReason =
  'TRANSFER' | 'FOREIGN_CURRENCY' | 'ALREADY_PLANNED' | 'BALANCE_CORRECTION';

/** Never the amount alone: a rule for the payee, or a bill named as the payee is. */
export type SuggestedBy = 'RULE_MATCH' | 'NAME_MATCH';

/** Why the server suggested something, in words; `null` for a reason this client does not know. */
export function suggestedByKey(
  by: SuggestedBy | null | undefined,
): 'planLink.suggestedRule' | 'planLink.suggestedName' | null {
  switch (by) {
    case 'RULE_MATCH':
      return 'planLink.suggestedRule';
    case 'NAME_MATCH':
      return 'planLink.suggestedName';
    default:
      return null;
  }
}

/** An unpaid bill occurrence the transaction could settle. */
export interface BillCandidate {
  billId: string;
  billName: string;
  /** `YYYY-MM-DD`. */
  dueDate: string;
  expectedAmount: string;
  /** `null` for a bill whose amount is fixed. */
  tolerance: string | null;
  overdue: boolean;
  amountMatches: boolean;
  suggested: boolean;
  suggestedBy: SuggestedBy | null;
  /** The debt this bill pays off, when a payment can be recorded on it. */
  debtId: string | null;
  debtName: string | null;
  /** True when `debtId` is set: ask whether to record a payment on the debt. */
  debtPrompt: boolean;
  /** Already paid, with no transaction behind it: linking fills it in. Absent from an old server. */
  paidWithoutTransaction?: boolean;
  /** Already logged on that debt this month: ask unticked. Absent from an old server. */
  existingPayment?: ExistingPayment | null;
}

/** A debt payment already logged that may be the one this bill would record. */
export interface ExistingPayment {
  amount: string;
  date: string;
  /**
   * True when it only may be this row's payment and the server asks in Needs you (0.8.3): the box
   * starts as with nothing logged and ticking it is not a second payment. Absent otherwise.
   */
  mayBe?: boolean;
}

/** An expected paycheck the deposit could settle. */
export interface IncomeCandidate {
  incomeSourceId: string;
  incomeSourceName: string;
  payDate: string;
  plannedAmount: string;
  amountMatches: boolean;
  suggested: boolean;
  suggestedBy: SuggestedBy | null;
  /**
   * Already received with no deposit behind it (#116): linking fills it in, and `plannedAmount` is
   * what was marked received. Absent from an old server.
   */
  receivedWithoutDeposit?: boolean;
  /**
   * The deposit less the plan figure, signed (`"150.0000"` more, `"-50.0000"` less): what linking
   * adds to, or takes from, the month's income. `null` within the plan; absent from an old server.
   */
  amountDifference?: string | null;
}

/** Why a paycheck's recorded deposit cannot give way to this row. */
export type NotReplaceable = 'RECONCILED' | 'FROM_BANK' | 'EDITED' | 'TRANSFER';

/**
 * A paycheck already marked received whose receipt recorded its own deposit (0.10.2): this row can
 * take that deposit's place ("Use this bank deposit instead"). Only from a server that sends it.
 */
export interface ReceivedPaycheck {
  incomeSourceId: string;
  incomeSourceName: string;
  payDate: string;
  receivedAmount: string;
  depositId: string;
  depositDate: string;
  depositAccountName: string | null;
  replaceable: boolean;
  notReplaceable: NotReplaceable | null;
}

export interface PlanCandidates {
  /** `null` for the form's list: the transaction is not saved yet. */
  transactionId: string | null;
  kind: PlanLinkKind;
  reason: PlanLinkReason | null;
  currency: string;
  bills: BillCandidate[];
  income: IncomeCandidate[];
  /** More were found than the 50 returned. */
  truncated: boolean;
  /** Money in (0.10.2): paychecks already received that this row may replace. Absent from old servers. */
  received?: ReceivedPaycheck[];
  /** This is the wider list asked for with `wider=true` (0.10.2). */
  wider?: boolean;
}

/** Exactly one target. `rememberRule` belongs to a bill and needs a payee on the transaction. */
export type AttachRequest =
  | {
      billId: string;
      dueDate: string;
      rememberRule?: boolean;
      recordDebtPayment?: boolean;
      /** The box ticked past "already logged": a second payment on the loan is meant (0.8.2). */
      secondDebtPayment?: boolean;
    }
  | {
      incomeSourceId: string;
      payDate: string;
      /** "Use this bank deposit instead": the paycheck's recorded deposit gives way (0.10.2). */
      replaceRecordedDeposit?: boolean;
    };

export interface PlanLink {
  transactionId: string;
  kind: PlanLinkKind;
  billId: string | null;
  billName: string | null;
  dueDate: string | null;
  incomeSourceId: string | null;
  incomeSourceName: string | null;
  payDate: string | null;
  amount: string;
  currency: string;
  statusSource: string | null;
  ruleRemembered: boolean;
  debtPaymentRecorded: boolean;
  /**
   * Why no payment was logged on the loan when one was asked for or certain: `ALREADY_LOGGED`, a
   * payment on the loan already answers this real payment (0.8.2); `ASKED`, one may, and Needs you
   * asks (0.8.3). Absent from an older server.
   */
  debtPaymentSkipped?: 'ALREADY_LOGGED' | 'ASKED' | null;
}

/** One unowned money-out transaction near a bill's due date. */
export interface TransactionCandidate {
  id: string;
  accountId: string;
  accountName: string;
  date: string;
  /** Signed: negative is money out. */
  amount: string;
  currency: string;
  payeeName: string | null;
  /** Negative before the due date, positive after. */
  daysFromDue: number;
  /** The one row a charge rule or the payee's name points at. Absent from an older server. */
  suggestedBy?: SuggestedBy | null;
  /**
   * With a debt prompt (0.8.2): the payment already on the loan that answers this row's real
   * payment, so linking it records none. Absent from an older server, and when none does.
   */
  existingPayment?: ExistingPayment | null;
}

/** The row to offer first: the one the server flagged, never one guessed here. */
export function suggestedRow(rows: readonly TransactionCandidate[]): TransactionCandidate | null {
  return rows.find((row) => row.suggestedBy) ?? null;
}

/**
 * `transaction-candidates` for a bill and `deposit-candidates` for a paycheck: the recorded rows
 * nothing owns near the date, nearest first.
 */
export interface RecordedCandidates {
  currency: string;
  transactions: TransactionCandidate[];
  truncated: boolean;
  /** Whether to ask about the bill's debt. Absent from an old server. */
  debtPrompt?: boolean;
  existingPayment?: ExistingPayment | null;
}

export function billChoiceKey(candidate: BillCandidate): string {
  return `bill|${candidate.billId}|${candidate.dueDate}`;
}

export function incomeChoiceKey(candidate: IncomeCandidate): string {
  return `income|${candidate.incomeSourceId}|${candidate.payDate}`;
}

/** The choice that puts this row in a received paycheck's recorded deposit's place. */
export function replaceChoiceKey(paycheck: ReceivedPaycheck): string {
  return `replace|${paycheck.incomeSourceId}|${paycheck.payDate}`;
}

/** Whether there is a question worth asking. `NONE`, or nothing to choose from, is silence. */
export function hasCandidates(candidates: PlanCandidates | null): boolean {
  if (!candidates) {
    return false;
  }
  return (
    (candidates.kind === 'BILL' && candidates.bills.length > 0) ||
    (candidates.kind === 'INCOME' &&
      (candidates.income.length > 0 || (candidates.received ?? []).length > 0))
  );
}

/** How far a deposit is from its paycheck's plan, for "$150.00 more than planned". */
export function amountDifferenceOf(
  candidate: IncomeCandidate,
): { key: 'planLink.moreThanPlanned' | 'planLink.lessThanPlanned'; amount: string } | null {
  const difference = candidate.amountDifference?.trim();
  if (!difference || Number(difference) === 0) {
    return null;
  }
  return difference.startsWith('-')
    ? { key: 'planLink.lessThanPlanned', amount: difference.slice(1) }
    : { key: 'planLink.moreThanPlanned', amount: difference };
}

/** The bill candidate behind a chosen key, if it is one. */
export function billCandidateOf(
  candidates: PlanCandidates | null,
  key: string,
): BillCandidate | null {
  return candidates?.bills.find((one) => billChoiceKey(one) === key) ?? null;
}

/** Turns a chosen key back into a request, from the candidates the server listed, never the key text. */
export function buildAttach(
  candidates: PlanCandidates,
  key: string,
  rememberRule: boolean,
  recordDebtPayment = false,
): AttachRequest | null {
  const bill = billCandidateOf(candidates, key);
  if (bill) {
    return {
      billId: bill.billId,
      dueDate: bill.dueDate,
      ...(rememberRule ? { rememberRule: true } : {}),
      // Said either way when the box is offered (0.8.2): absent now means "pay the loan down when
      // that is certain", so an unticked box sends false rather than nothing.
      ...(bill.debtPrompt ? { recordDebtPayment } : {}),
      // Ticked past the "already logged" note: the person says it is another payment (0.8.2).
      ...(bill.debtPrompt && recordDebtPayment && knownOnTheLoan(bill.existingPayment)
        ? { secondDebtPayment: true }
        : {}),
    };
  }
  const income = candidates.income.find((one) => incomeChoiceKey(one) === key);
  if (income) {
    return { incomeSourceId: income.incomeSourceId, payDate: income.payDate };
  }
  // Only one the server says may be replaced: a refused one is shown, never sent.
  const received = (candidates.received ?? []).find(
    (one) => one.replaceable && replaceChoiceKey(one) === key,
  );
  return received
    ? {
        incomeSourceId: received.incomeSourceId,
        payDate: received.payDate,
        replaceRecordedDeposit: true,
      }
    : null;
}

/**
 * The date each bill is offered on first (0.8.2): the server lists the dates nearest the
 * transaction first, so a bill's first candidate is the open date nearest the payment (the earlier
 * of two as near, so an overdue date before it wins over one two weeks ahead). The rest are
 * {@link otherBillDates}, behind "Another date". The AutoFin loan's $852.40 on Dec 25 was linked to
 * Jan 7 from a list that offered Dec 24, Jan 7 and Jan 21 as equals.
 */
export function nearestBillDates(bills: readonly BillCandidate[]): BillCandidate[] {
  const seen = new Set<string>();
  return bills.filter((bill) => {
    if (seen.has(bill.billId)) {
      return false;
    }
    seen.add(bill.billId);
    return true;
  });
}

/** Every bill date {@link nearestBillDates} leaves out, in the server's order. */
export function otherBillDates(bills: readonly BillCandidate[]): BillCandidate[] {
  const first = new Set(nearestBillDates(bills));
  return bills.filter((bill) => !first.has(bill));
}

/** What the entry form asks `GET /api/plan-candidates` about a transaction not yet saved (#115). */
export interface PlanCandidateQuery {
  /** `YYYY-MM-DD`. */
  date: string;
  direction: 'OUT' | 'IN';
  /** The size the person typed, for the informational `amountMatches` only. Never signed. */
  amount?: string;
  accountId?: string;
  payeeName?: string;
  currency?: string;
}

/** One recorded row that looks like the one about to be saved. */
export interface DuplicateMatch {
  id: string;
  accountId: string;
  accountName: string;
  date: string;
  /** Signed, as recorded. */
  amount: string;
  currency: string;
  payeeName: string | null;
  status: string;
  transfer: boolean;
  daysApart: number;
}

/** `GET /api/transactions/duplicates`: "Already recorded?". Advisory. */
export interface DuplicateCheck {
  windowDays: number;
  duplicates: DuplicateMatch[];
  truncated: boolean;
}

export interface DuplicateQuery {
  accountId: string;
  /** Signed, as the form would save it. */
  amount: string;
  date: string;
  payeeName?: string;
}

/** The candidate the server flagged `suggested` in the form's direction: the one to pre-fill. */
export function suggestedCandidate(
  candidates: PlanCandidates | null,
  direction: 'OUT' | 'IN',
): { key: string; by: SuggestedBy | null } | null {
  if (!candidates) {
    return null;
  }
  if (direction === 'OUT') {
    const bill = candidates.bills.find((one) => one.suggested);
    return bill ? { key: billChoiceKey(bill), by: bill.suggestedBy } : null;
  }
  const income = candidates.income.find((one) => one.suggested);
  return income ? { key: incomeChoiceKey(income), by: income.suggestedBy } : null;
}
