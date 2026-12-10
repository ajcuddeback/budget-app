/**
 * Settling an existing transaction against the bill or paycheck it paid (#112).
 * Shapes are exactly what `/api/transactions/{id}/plan-candidates` and `/plan-link` send.
 * Amounts are strings and stay strings (ADR-0006).
 */

export type PlanLinkKind = 'BILL' | 'INCOME' | 'NONE';

/** Why a transaction cannot be attached: set only with `kind: 'NONE'`. */
export type PlanLinkReason = 'TRANSFER' | 'FOREIGN_CURRENCY' | 'ALREADY_PLANNED';

export type SuggestedBy = 'RULE_MATCH' | 'AMOUNT_MATCH';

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
}

export interface PlanCandidates {
  transactionId: string;
  kind: PlanLinkKind;
  reason: PlanLinkReason | null;
  currency: string;
  bills: BillCandidate[];
  income: IncomeCandidate[];
  /** More were found than the 50 returned. */
  truncated: boolean;
}

/** Exactly one target. `rememberRule` belongs to a bill and needs a payee on the transaction. */
export type AttachRequest =
  | { billId: string; dueDate: string; rememberRule?: boolean; recordDebtPayment?: boolean }
  | { incomeSourceId: string; payDate: string };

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
}

export interface BillTransactionCandidates {
  currency: string;
  transactions: TransactionCandidate[];
  truncated: boolean;
}

export function billChoiceKey(candidate: BillCandidate): string {
  return `bill|${candidate.billId}|${candidate.dueDate}`;
}

export function incomeChoiceKey(candidate: IncomeCandidate): string {
  return `income|${candidate.incomeSourceId}|${candidate.payDate}`;
}

/** The candidate to open on: the server's `suggested` one, else nothing (never guessed here). */
export function suggestedKey(candidates: PlanCandidates): string {
  const bill = candidates.bills.find((one) => one.suggested);
  if (bill) {
    return billChoiceKey(bill);
  }
  const income = candidates.income.find((one) => one.suggested);
  return income ? incomeChoiceKey(income) : '';
}

/** Whether there is a question worth asking. `NONE`, or nothing to choose from, is silence. */
export function hasCandidates(candidates: PlanCandidates | null): boolean {
  if (!candidates) {
    return false;
  }
  return (
    (candidates.kind === 'BILL' && candidates.bills.length > 0) ||
    (candidates.kind === 'INCOME' && candidates.income.length > 0)
  );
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
      ...(recordDebtPayment && bill.debtPrompt ? { recordDebtPayment: true } : {}),
    };
  }
  const income = candidates.income.find((one) => incomeChoiceKey(one) === key);
  return income ? { incomeSourceId: income.incomeSourceId, payDate: income.payDate } : null;
}
