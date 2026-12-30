import { sameAmount, trimAmount } from '../../../core/money';
import {
  ConfirmBalanceRequest,
  CorrectPaymentRequest,
  CreateDebtRequest,
  Debt,
  DebtType,
  LogPaymentRequest,
  UpdateDebtRequest,
  kindOfType,
} from './debt.models';
import { debtPatchChangesTerms } from './debt-terms-history';

/**
 * Building the debt requests — and in particular **the three-way `PATCH`**.
 *
 * The server distinguishes three instructions per solver field, and they are three different
 * things happening to somebody's payoff date:
 *
 * | What the body carries | What it means |
 * |---|---|
 * | the key is **absent** | leave the field exactly as it is |
 * | the key is present and **`null`** | **release** it: the server solves it, and it reads `Solved` |
 * | the key carries a **value** | enter it, and the solver works around it |
 *
 * JSON cannot tell "absent" from "null" in one nullable value, so the distinction is made by
 * *whether the property is assigned at all* — `JSON.stringify` drops an absent property and keeps
 * an explicit null. Everything in this file therefore assigns keys one at a time and never spreads
 * a whole form into a body.
 *
 * Getting it wrong is silent. A client that sent the whole form would release every field the
 * household had entered, and the screen would go on showing a payoff date computed from figures
 * nobody asserted — which is why this file has its own tests.
 */

/** What a form says about one solver field. */
export type TermChange<T> =
  | { readonly kind: 'unchanged' }
  | { readonly kind: 'released' }
  | { readonly kind: 'entered'; readonly value: T };

/** The field is not mentioned: the stored value stands. */
export function unchanged<T>(): TermChange<T> {
  return { kind: 'unchanged' };
}

/** Hand the field back to the solver. Sent as an explicit `null`, never as an omission. */
export function released<T>(): TermChange<T> {
  return { kind: 'released' };
}

/** The household typed it. */
export function entered<T>(value: T): TermChange<T> {
  return { kind: 'entered', value };
}

/**
 * The solver fields a terms editor can change.
 *
 * `monthsLeft` and `payoffMonth` are **two faces of one unknown**: entering one clears the other,
 * which the server does on the stored row. The client sends only what it was told, because
 * volunteering a release the household did not ask for is the bug this whole mechanism exists to
 * prevent.
 */
export interface TermChanges {
  apr?: TermChange<string>;
  payment?: TermChange<string>;
  monthsLeft?: TermChange<number>;
  payoffMonth?: TermChange<string>;
}

/**
 * A `PATCH` body carrying the version and exactly the solver instructions it was given.
 *
 * An `unchanged` field adds no key at all. A `released` one adds the key with `null`. Nothing is
 * inferred from emptiness.
 */
export function buildTermsPatch(version: number, changes: TermChanges): UpdateDebtRequest {
  const patch: UpdateDebtRequest = { version };
  // Written out field by field rather than through a loop: the assignment *is* the mechanism.
  // `patch.apr = null` puts the key in the body; not reaching the line leaves it out, and no
  // amount of cleverness makes that clearer than four explicit branches.
  if (changes.apr?.kind === 'released') {
    patch.apr = null;
  } else if (changes.apr?.kind === 'entered') {
    patch.apr = changes.apr.value;
  }
  if (changes.payment?.kind === 'released') {
    patch.payment = null;
  } else if (changes.payment?.kind === 'entered') {
    patch.payment = changes.payment.value;
  }
  if (changes.monthsLeft?.kind === 'released') {
    patch.monthsLeft = null;
  } else if (changes.monthsLeft?.kind === 'entered') {
    patch.monthsLeft = changes.monthsLeft.value;
  }
  if (changes.payoffMonth?.kind === 'released') {
    patch.payoffMonth = null;
  } else if (changes.payoffMonth?.kind === 'entered') {
    patch.payoffMonth = changes.payoffMonth.value;
  }
  return patch;
}

/** What the add / edit dialog holds. Every amount is a string from the first keystroke. */
export interface DebtFormValue {
  name: string;
  type: DebtType;
  /** `''` means no servicer, which on an edit is a **clear**. */
  servicer: string;
  /** `''` means "the household's own", and is only offered when creating. */
  currency: string;
  balance: string;
  /** `YYYY-MM-DD` — the date the balance was true. */
  balanceDate: string;
  apr: string;
  /**
   * "Work the rate out for me" — the release, as an interaction.
   *
   * Ticking it on a debt whose rate was entered sends `apr: null`, and the sheet says the field
   * has been released and is now solved. Ticking it on a debt whose rate is *already* solved sends
   * nothing: there is nothing to release.
   */
  aprSolved: boolean;
  minimumPayment: string;
  /** `''` means absent, and progress is then absent rather than rendered as 0%. */
  originalBalance: string;
  /** `''` means no account named. */
  accountId: string;
  /** `''` means no bill carries this minimum — so it counts into Bills &amp; Income. */
  billId: string;
  /** "Where to pay", `''` for none. Optional so a caller without the field leaves it alone. */
  payUrl?: string;
  /** Per payment of the bill; `''` means none (ADR-0047). Offered only with a bill. */
  escrowPerPayment: string;
  insurancePerPayment: string;
  feesPerPayment: string;
  /** The household's own extra each month; `''` means none. */
  extraPerMonth: string;
  /** `''` means no original term. */
  originalTermMonths: string;
  noRollOver: boolean;
  /**
   * A revolving debt's own credit limit (#64), `''` for none. Absent when the form does not offer
   * it (an installment type, or a debt held at a card, whose limit is the card's): nothing is sent.
   */
  creditLimit?: string;
  /**
   * "From which month?", `YYYY-MM`: the first month changed terms apply to (ADR-0056). Only sent
   * beside a change to a dated field, because the server refuses a month with nothing to date.
   * `''` or absent sends nothing, which the server reads as the current month.
   */
  effectiveMonth?: string;
}

/** A blank form for a debt that does not exist yet. */
export function newDebtForm(): DebtFormValue {
  return {
    name: '',
    type: 'CREDIT_CARD',
    servicer: '',
    currency: '',
    balance: '',
    balanceDate: '',
    apr: '',
    aprSolved: false,
    minimumPayment: '',
    originalBalance: '',
    accountId: '',
    billId: '',
    payUrl: '',
    escrowPerPayment: '',
    insurancePerPayment: '',
    feesPerPayment: '',
    extraPerMonth: '',
    originalTermMonths: '',
    noRollOver: false,
    creditLimit: '',
  };
}

/** The server's debt as the form holds it, for an edit. */
export function debtFormFrom(debt: Debt): DebtFormValue {
  return {
    name: debt.name,
    type: debt.type,
    servicer: debt.servicer ?? '',
    currency: debt.currency,
    balance: trimAmount(debt.balance),
    balanceDate: debt.balanceAsOf,
    // A solved rate is shown as empty with the box ticked, so the field never presents a figure
    // the household did not assert as though they had.
    apr: debt.aprSource === 'ENTERED' ? trimAmount(debt.apr ?? '') : '',
    aprSolved: debt.aprSource !== 'ENTERED',
    minimumPayment: trimAmount(debt.minimumPayment),
    originalBalance: debt.originalBalance === null ? '' : trimAmount(debt.originalBalance),
    accountId: debt.accountId ?? '',
    billId: debt.billId ?? '',
    payUrl: debt.payUrl ?? '',
    escrowPerPayment: trimmedOrEmpty(debt.escrowPerPayment),
    insurancePerPayment: trimmedOrEmpty(debt.insurancePerPayment),
    feesPerPayment: trimmedOrEmpty(debt.feesPerPayment),
    extraPerMonth: trimmedOrEmpty(debt.extraPerMonth),
    originalTermMonths:
      debt.originalTermMonths === null || debt.originalTermMonths === undefined
        ? ''
        : String(debt.originalTermMonths),
    noRollOver: debt.noRollOver ?? false,
    creditLimit: trimmedOrEmpty(debt.creditLimit),
  };
}

function trimmedOrEmpty(amount: string | null | undefined): string {
  return amount === null || amount === undefined ? '' : trimAmount(amount);
}

/** The bill's three parts, three-way: `''` on a figure that was set clears it. */
const PARTS = ['escrowPerPayment', 'insurancePerPayment', 'feesPerPayment'] as const;

/**
 * The body for a new debt.
 *
 * **The rate is required here**, so `aprSolved` plays no part: solving for a rate needs a payment
 * *and* a horizon, and this form collects neither. A debt one minute old is ranked from its
 * balance, its rate and its minimum, which is what makes the ladder possible at all.
 */
export function buildDebtCreate(form: DebtFormValue): CreateDebtRequest {
  const request: CreateDebtRequest = {
    name: form.name.trim(),
    kind: kindOfType(form.type),
    type: form.type,
    balance: form.balance.trim(),
    balanceDate: form.balanceDate,
    minimumPayment: form.minimumPayment.trim(),
  };
  const apr = form.apr.trim();
  if (apr !== '') {
    request.apr = apr;
  }
  const servicer = form.servicer.trim();
  if (servicer !== '') {
    request.servicer = servicer;
  }
  if (form.currency !== '') {
    request.currency = form.currency;
  }
  const originalBalance = form.originalBalance.trim();
  if (originalBalance !== '') {
    request.originalBalance = originalBalance;
  }
  if (form.accountId !== '') {
    request.accountId = form.accountId;
  }
  if (form.billId !== '') {
    request.billId = form.billId;
    // Saving a new debt with its bill is answering what the bill carries (ADR-0047): the parts
    // typed, and whatever is left counted as extra.
    for (const part of PARTS) {
      const value = form[part].trim();
      if (value !== '') {
        request[part] = value;
      }
    }
    request.billSplitConfirmed = true;
  }
  const extra = form.extraPerMonth.trim();
  if (extra !== '') {
    request.extraPerMonth = extra;
  }
  const term = form.originalTermMonths.trim();
  if (term !== '') {
    request.originalTermMonths = Number(term);
  }
  if (form.noRollOver) {
    request.noRollOver = true;
  }
  const payUrl = form.payUrl?.trim() ?? '';
  if (payUrl !== '') {
    request.payUrl = payUrl;
  }
  const creditLimit = form.creditLimit?.trim() ?? '';
  if (creditLimit !== '' && kindOfType(form.type) === 'CREDIT_CARD') {
    request.creditLimit = creditLimit;
  }
  return request;
}

/**
 * The patch for an edit: only what changed, with the rate's three-way answer made explicit.
 *
 * The balance is **not** here. It is never solved and never patched — it moves through
 * `POST /api/debts/{id}/balance`, which writes the anchor and a correction row when the statement
 * disagrees with the arithmetic. A balance edited as though it were an ordinary field would lose
 * both its date and its provenance.
 */
export function buildDebtPatch(original: Debt, form: DebtFormValue): UpdateDebtRequest {
  const patch = buildTermsPatch(original.version, { apr: aprChange(original, form) });

  const name = form.name.trim();
  if (name !== original.name) {
    patch.name = name;
  }
  if (form.type !== original.type) {
    patch.type = form.type;
  }

  const minimum = form.minimumPayment.trim();
  if (!sameAmount(minimum, original.minimumPayment)) {
    patch.minimumPayment = minimum;
  }

  // Nullable text and the three nullable links: absent keeps them, null clears them. A client
  // that sent the whole form would clear the servicer of every debt it edited.
  const servicer = form.servicer.trim() === '' ? null : form.servicer.trim();
  if (servicer !== (original.servicer ?? null)) {
    patch.servicer = servicer;
  }

  if (form.payUrl !== undefined) {
    const payUrl = form.payUrl.trim() === '' ? null : form.payUrl.trim();
    if (payUrl !== (original.payUrl ?? null)) {
      patch.payUrl = payUrl;
    }
  }

  const originalBalance = form.originalBalance.trim();
  if (originalBalance === '') {
    if (original.originalBalance !== null) {
      patch.originalBalance = null;
    }
  } else if (
    original.originalBalance === null ||
    !sameAmount(originalBalance, original.originalBalance)
  ) {
    patch.originalBalance = originalBalance;
  }

  const accountId = form.accountId === '' ? null : form.accountId;
  if (accountId !== (original.accountId ?? null)) {
    patch.accountId = accountId;
  }

  // Only on a revolving type: moving to an installment one, the server clears the limit itself.
  if (form.creditLimit !== undefined && kindOfType(form.type) === 'CREDIT_CARD') {
    const change = amountChange(form.creditLimit, original.creditLimit ?? null);
    if (change !== undefined) {
      patch.creditLimit = change;
    }
  }

  const billId = form.billId === '' ? null : form.billId;
  if (billId !== (original.billId ?? null)) {
    patch.billId = billId;
  }

  // The optional figures, each sent only when it changed. A part sent confirms the bill's split.
  for (const part of PARTS) {
    const change = amountChange(form[part], original[part] ?? null);
    if (change !== undefined) {
      patch[part] = change;
    }
  }
  const extra = amountChange(form.extraPerMonth, original.extraPerMonth ?? null);
  if (extra !== undefined) {
    patch.extraPerMonth = extra;
  }
  const term = form.originalTermMonths.trim();
  const storedTerm = original.originalTermMonths ?? null;
  if (term === '' ? storedTerm !== null : Number(term) !== storedTerm) {
    patch.originalTermMonths = term === '' ? null : Number(term);
  }
  if (form.noRollOver !== (original.noRollOver ?? false)) {
    patch.noRollOver = form.noRollOver;
  }

  // A stale month left in a hidden control must never reach the body: the server answers `400` to
  // a month with no dated change beside it.
  if (debtPatchChangesTerms(patch) && (form.effectiveMonth ?? '') !== '') {
    patch.effectiveMonth = form.effectiveMonth;
  }

  return patch;
}

/** `undefined` for no change, `null` to clear, a string to set. */
function amountChange(typed: string, stored: string | null): string | null | undefined {
  const value = typed.trim();
  if (value === '') {
    return stored === null ? undefined : null;
  }
  return stored !== null && sameAmount(value, stored) ? undefined : value;
}

/**
 * What the form says about the rate.
 *
 * Four cases, and the two in the middle are the ones a careless client gets wrong:
 *
 * - ticked, and the rate was entered → **release it**, explicitly null;
 * - ticked, and it was already solved → **nothing to say**, so the key is absent;
 * - a figure that differs from the stored one → enter it;
 * - the same figure → absent, so an edit of the name does not re-assert the rate.
 */
function aprChange(original: Debt, form: DebtFormValue): TermChange<string> {
  const typed = form.apr.trim();
  if (form.aprSolved) {
    return original.aprSource === 'ENTERED' ? released() : unchanged();
  }
  if (typed === '') {
    // The box is unticked and the field is empty: an incomplete form, not an instruction. The
    // dialog's own validation refuses it, and this refuses to invent a meaning for it.
    return unchanged();
  }
  const stored = original.aprSource === 'ENTERED' ? original.apr : null;
  return stored !== null && sameAmount(typed, stored) ? unchanged() : entered(typed);
}

/**
 * Logging a payment: the date, the amount, and optionally the ledger row it came from.
 *
 * **The split is not sent and is never computed here.** The server works out the interest and the
 * principal under the rate in force and reports them back; a client that calculated them would be
 * sending its own arithmetic to be stored as history (ADR-0006).
 */
export function buildLogPayment(form: PaymentFormValue): LogPaymentRequest {
  const request: LogPaymentRequest = {
    paidDate: form.paidDate,
    amount: form.amount.trim(),
  };
  if (form.transactionId !== '') {
    request.transactionId = form.transactionId;
  }
  // "Paid from" is **not** a transaction and is not the account the debt is held at: it records
  // where the money left, which is where a matching charge will be looked for later (slice 16).
  // Nothing is written to that account.
  if (form.paidFromAccountId !== '') {
    request.paidFromAccountId = form.paidFromAccountId;
  }
  if (form.bankMatchToken) {
    request.bankMatchToken = form.bankMatchToken;
  }
  if (form.bankRowsDeclined) {
    request.bankRowsDeclined = true;
  }
  // Only with a paid-from account and without a linked transaction: the server refuses the other
  // combinations, and a body without it is exactly what an older client sent.
  if (
    form.recordTransaction === true &&
    form.paidFromAccountId !== '' &&
    form.transactionId === ''
  ) {
    request.recordTransaction = true;
  }
  const note = form.note.trim();
  if (note !== '') {
    request.note = note;
  }
  if (form.billDueDate) {
    request.billDueDate = form.billDueDate;
  }
  if (form.confirmSecondPayment === true) {
    request.confirmSecondPayment = true;
  }
  if (form.extraPayment === true) {
    request.extraPayment = true;
  }
  // Only when the household linked it, and a part never without its id (that is a 400). A link
  // with no part is what is left of the planned extra, capped at the payment, by the server.
  const link = form.plannedExtraId ?? '';
  if (link !== '') {
    request.plannedExtraId = link;
    const part = (form.plannedExtraPart ?? '').trim();
    if (part !== '') {
      request.plannedExtraPart = part;
    }
  }
  return request;
}

/**
 * The link fields of a payment correction. A correction **mentions the link only when the
 * household touched it**: the server keeps an unmentioned link (capping the part at a lowered
 * amount) and refuses one that has stopped fitting only when the client sets it.
 */
export function buildCorrectionLink(
  touched: boolean,
  link: { plannedExtraId: string; plannedExtraPart: string } | null,
): Pick<CorrectPaymentRequest, 'plannedExtraId' | 'plannedExtraPart'> {
  if (!touched) {
    return {};
  }
  return link === null
    ? { plannedExtraId: null, plannedExtraPart: null }
    : { plannedExtraId: link.plannedExtraId, plannedExtraPart: link.plannedExtraPart.trim() };
}

/** What the "log a payment" sheet holds. */
export interface PaymentFormValue {
  /** `YYYY-MM-DD`. */
  paidDate: string;
  amount: string;
  /** `''` means no account named — a payment from somewhere Nightjar Budget does not track. */
  paidFromAccountId: string;
  /** Reserved for the ledger picker, which arrives with import or matching. */
  transactionId: string;
  /** Use the bank's row as this payment (rule 30); never with `recordTransaction`. */
  bankMatchToken?: string;
  /** Take the payment out of the paid-from account (#88). Absent is the same as off. */
  recordTransaction?: boolean;
  note: string;
  /** The planned extra this payment counts toward, `''` or absent for none (ADR-0057). */
  plannedExtraId?: string;
  /** How much of the payment counts toward it, as typed. Sent only with `plannedExtraId`. */
  plannedExtraPart?: string;
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
  /** `YYYY-MM-DD`: the bill date this pays, when its month has more than one (#176). */
  billDueDate?: string;
  /** The person said this is another payment in a month its bill already paid (#176). */
  confirmSecondPayment?: boolean;
  /** "No, it's extra": the payment pays no bill date and is never asked about (#176). */
  extraPayment?: boolean;
}

/** What the confirm-or-correct sheet holds. */
export interface BalanceFormValue {
  balance: string;
  /** `YYYY-MM-DD` — the date the statement says that figure was true. */
  balanceDate: string;
  note: string;
}

/**
 * Confirming or correcting the balance from a statement.
 *
 * A separate endpoint from the terms `PATCH`, and deliberately: it writes the anchor **and** a
 * `STATEMENT_CORRECTION` row when the figure disagrees with the arithmetic. A balance edited as
 * though it were an ordinary field would lose both its date and its provenance.
 */
export function buildConfirmBalance(form: BalanceFormValue): ConfirmBalanceRequest {
  const request: ConfirmBalanceRequest = {
    balance: form.balance.trim(),
    balanceDate: form.balanceDate,
  };
  const note = form.note.trim();
  if (note !== '') {
    request.note = note;
  }
  return request;
}

/** Whether a patch would change anything beyond the version it has to carry. */
export function patchIsEmpty(patch: { version: number }): boolean {
  return Object.keys(patch).length === 1;
}

/**
 * How many months from one `YYYY-MM` to another — **the only delta the what-if states**.
 *
 * Month arithmetic, not money arithmetic: *"moves the date up 3 months"* is what the plan
 * artboards say, and a day-precision delta would be false precision over monthly compounding. A
 * money difference is never computed here; both totals are shown as the server sent them.
 *
 * `null` when either side is absent or malformed — an unknown delta is a sentence the screen
 * leaves out, not a zero.
 */
export function monthsBetween(from: string | null, to: string | null): number | null {
  const start = monthIndex(from);
  const end = monthIndex(to);
  return start === null || end === null ? null : end - start;
}

/**
 * The month before `YYYY-MM`, or `null` for anything that is not a month.
 *
 * A chart point is **what is still owed at the start of that month**, so the first point at zero
 * is the month *after* the debt cleared. The month before it is the month it actually cleared —
 * and for a debt's own pace that reproduces `payoffMonth` exactly, which is what makes this a
 * reading of the series rather than an assumption about it.
 */
export function monthBefore(month: string | null): string | null {
  const index = monthIndex(month);
  if (index === null) {
    return null;
  }
  const previous = index - 1;
  const year = Math.floor(previous / 12);
  const inYear = (previous % 12) + 1;
  return `${String(year).padStart(4, '0')}-${String(inYear).padStart(2, '0')}`;
}

function monthIndex(month: string | null): number | null {
  if (month === null || !/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) {
    return null;
  }
  const [year, inYear] = month.split('-');
  return Number(year) * 12 + Number(inYear) - 1;
}
