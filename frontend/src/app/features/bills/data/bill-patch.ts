import { StatementNameDraft } from './statement-names';
import { sameAmount } from '../../../core/money';
import { billPatchChangesAmount } from './bill-terms';
import {
  Bill,
  CreateBillRequest,
  CreateIncomeRequest,
  IncomeSource,
  PayKind,
  PaysOffDebtRequest,
  PayTermsRequest,
  RecordStatusRequest,
  SaveUpRequest,
  UpdateBillRequest,
  UpdateIncomeRequest,
} from './bills.models';
import {
  DayOfWeek,
  EVERY_MONTHS_DEFAULT,
  Schedule,
  ScheduleKind,
  ScheduleRequest,
  isDayOfWeek,
  usesParameter,
} from './schedule.models';

/**
 * What the schedule editor holds.
 *
 * Every parameter is a string, because every one of them is a `<select>` or an `<input>` and that
 * is what those give back. They are turned into the numbers and the enum the wire wants in one
 * place — {@link buildScheduleRequest} — rather than in a template.
 */
export interface ScheduleFormValue {
  kind: ScheduleKind;
  dayOfMonth: string;
  month: string;
  dayOfWeek: string;
  /** `YYYY-MM-DD`. */
  anchorDate: string;
  /** Every few months: how many, as the number field gives it (#210). Absent means none. */
  everyMonths?: string;
}

/** What the bill dialog holds. `categoryId` of `''` means no category. */
export interface BillFormValue {
  name: string;
  expectedAmount: string;
  categoryId: string;
  amountVaries: boolean;
  /** Only meaningful when `amountVaries`; `''` otherwise. */
  tolerance: string;
  schedule: ScheduleFormValue;
  /**
   * "Starts on", `YYYY-MM-DD` or `''` for none. Not sent for a fortnightly bill, whose first
   * payment is its start.
   */
  startDate: string;
  /**
   * "Last payment", `YYYY-MM-DD` or `''` for none (#85): nothing falls due after it. Optional so a
   * caller without the field leaves it alone. Not sent for a one-time item, whose date is its end.
   */
  endDate?: string;
  /** "Paid from", or `''` for none. */
  paidFromAccountId: string;
  /** "Where to pay", or `''` for none. Optional so a caller without the field leaves it alone. */
  payUrl?: string;
  /**
   * "How it shows on your statement" (#163): the names to save after the bill, or null/absent to
   * leave them as they are. Never part of the bill's own create or patch.
   */
  statementNames?: StatementNameDraft[] | null;
  /** "This bill pays off a debt". Optional so a caller with no debt section leaves it out. */
  debt?: BillDebtFormValue;
  /**
   * "From when?", `YYYY-MM-DD`: the first due date a changed amount applies to (ADR-0056). Only
   * sent beside an amount change, because the server refuses a date with nothing to date. `''` or
   * absent sends nothing, which the server reads as today.
   */
  effectiveFrom?: string;
  /**
   * "Save up for it" (#212). Optional so a caller without the switch (an older server, which never
   * offers it) leaves it out, and the bill is sent exactly as before.
   */
  saveUp?: BillSaveUpFormValue;
}

/** The "Save up for it" part of the bill form. `alreadySaved` stays a string (ADR-0006). */
export interface BillSaveUpFormValue {
  on: boolean;
  accountId: string;
  alreadySaved: string;
}

/**
 * The schedules a bill may save up on (D3): every few months, yearly, and a dated one-time bill.
 * The form shows the switch only for these; the server refuses the rest (`save-up-schedule`).
 */
export function saveUpAllowed(kind: ScheduleKind, anchorDate = ''): boolean {
  return (
    kind === 'EVERY_N_MONTHS' || kind === 'YEARLY' || (kind === 'ONE_TIME' && anchorDate !== '')
  );
}

/** The `saveUp` body when the form switches it on for a schedule that allows it, else none. */
function saveUpRequest(form: BillFormValue): SaveUpRequest | undefined {
  const saveUp = form.saveUp;
  if (
    !saveUp?.on ||
    saveUp.accountId === '' ||
    !saveUpAllowed(form.schedule.kind, form.schedule.anchorDate)
  ) {
    return undefined;
  }
  const already = saveUp.alreadySaved.trim();
  return {
    accountId: saveUp.accountId,
    ...(already !== '' && !/^0+(\.0+)?$/.test(already) ? { alreadySaved: already } : {}),
  };
}

/** The debt part of the bill form. Amounts and the rate stay strings (ADR-0006). */
export interface BillDebtFormValue {
  mode: 'none' | 'create' | 'link';
  debtId: string;
  name: string;
  type: string;
  balance: string;
  balanceDate: string;
  apr: string;
}

/**
 * Whether the form may send an address: https anywhere, http only to a host at home. The server
 * decides; this only saves a round trip, and errs towards letting the server say no.
 */
export function looksLikePayUrl(text: string): boolean {
  const trimmed = text.trim();
  if (trimmed === '') {
    return true;
  }
  try {
    const url = new URL(trimmed);
    return (url.protocol === 'https:' || url.protocol === 'http:') && url.hostname !== '';
  } catch {
    return false;
  }
}

/** The `paysOffDebt` body for the form, or `undefined` when the bill pays off no debt. */
export function buildPaysOffDebt(
  debt: BillDebtFormValue | undefined,
): PaysOffDebtRequest | undefined {
  if (!debt || debt.mode === 'none') {
    return undefined;
  }
  if (debt.mode === 'link') {
    return { debtId: debt.debtId };
  }
  const create: NonNullable<PaysOffDebtRequest['create']> = {
    type: debt.type,
    balance: debt.balance.trim(),
    balanceDate: debt.balanceDate,
    apr: debt.apr.trim(),
  };
  if (debt.name.trim() !== '') {
    create.name = debt.name.trim();
  }
  return { create };
}

/**
 * What the income dialog holds. `accountId` and `startDate` of `''` mean none.
 *
 * Only the pay kind's own figures are sent: `amount` for `FIXED`, the rate and hours for `HOURLY`.
 * `changeFrom` answers "from when?" for changed pay — `next` is the next paycheck, i.e. today.
 */
export interface IncomeFormValue {
  name: string;
  payKind: PayKind;
  amount: string;
  hourlyRate: string;
  minHours: string;
  maxHours: string;
  startDate: string;
  changeFrom: 'next' | 'date';
  effectiveFrom: string;
  accountId: string;
  schedule: ScheduleFormValue;
}

/**
 * What the "record a payment" sheet holds.
 *
 * `dueDate` is the occurrence being recorded against. It is chosen only for an `IRREGULAR` bill,
 * which projects nothing — there, recording against a date is what brings the occurrence into
 * being (ADR-0032). For every other bill the date comes from the row that was tapped.
 */
export interface OccurrenceFormValue {
  dueDate: string;
  actualAmount: string;
  paidDate: string;
  /** "Paid from". `''` sends nothing, which leaves whatever is linked as it is. */
  paidFromAccountId: string;
  /** The "Also record this against {debt}" box. Absent or false sends nothing. */
  recordDebtPayment?: boolean;
  /** Use the bank's row as this payment (rule 30). */
  bankMatchToken?: string;
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
}

const BLANK_SCHEDULE: Omit<ScheduleFormValue, 'kind'> = {
  dayOfMonth: '',
  month: '',
  dayOfWeek: '',
  anchorDate: '',
  everyMonths: '',
};

/** A schedule form for a brand new thing: monthly, which is what most bills are. */
export function newScheduleForm(): ScheduleFormValue {
  return { kind: 'MONTHLY', ...BLANK_SCHEDULE };
}

/** The server's schedule as the form holds it, for an edit. */
export function scheduleFormFrom(schedule: Schedule): ScheduleFormValue {
  return {
    kind: schedule.kind,
    dayOfMonth: schedule.dayOfMonth === null ? '' : String(schedule.dayOfMonth),
    month: schedule.month === null ? '' : String(schedule.month),
    dayOfWeek: schedule.dayOfWeek ?? '',
    anchorDate: schedule.anchorDate ?? '',
    everyMonths:
      schedule.everyMonths === null || schedule.everyMonths === undefined
        ? ''
        : String(schedule.everyMonths),
  };
}

/**
 * The same form with the parameters the new kind does not use **cleared**.
 *
 * Sending a parameter a kind has no use for is a `400` — the server refuses it rather than
 * ignoring it, because ignoring it loses an edit. So changing the kind empties the fields that
 * have just stopped applying, which is also the honest thing to show: a weekly bill does not have
 * a day of the month that is merely hidden.
 */
export function clearUnusedParameters(
  form: ScheduleFormValue,
  kind: ScheduleKind,
): ScheduleFormValue {
  return {
    kind,
    dayOfMonth: usesParameter(kind, 'dayOfMonth') ? form.dayOfMonth : '',
    month: usesParameter(kind, 'month') ? form.month : '',
    dayOfWeek: usesParameter(kind, 'dayOfWeek') ? form.dayOfWeek : '',
    anchorDate: usesParameter(kind, 'anchorDate') ? form.anchorDate : '',
    // A quarter to start from, so the row reads "Every 3 months" the moment it is chosen.
    everyMonths: usesParameter(kind, 'everyMonths')
      ? form.everyMonths || String(EVERY_MONTHS_DEFAULT)
      : '',
  };
}

/**
 * The request body for a schedule: the kind, and **only** the parameters that kind uses.
 *
 * Belt and braces with {@link clearUnusedParameters}: the form clears what stopped applying, and
 * this refuses to send it even if something was left behind. A blank parameter is omitted rather
 * than sent as `0` or `''`, so a half-filled form fails the form's own validation instead of
 * reaching the server as a different schedule.
 */
export function buildScheduleRequest(form: ScheduleFormValue): ScheduleRequest {
  const request: ScheduleRequest = { kind: form.kind };
  if (usesParameter(form.kind, 'dayOfMonth') && form.dayOfMonth !== '') {
    request.dayOfMonth = Number(form.dayOfMonth);
  }
  if (usesParameter(form.kind, 'month') && form.month !== '') {
    request.month = Number(form.month);
  }
  if (usesParameter(form.kind, 'dayOfWeek') && isDayOfWeek(form.dayOfWeek)) {
    request.dayOfWeek = form.dayOfWeek;
  }
  if (usesParameter(form.kind, 'anchorDate') && form.anchorDate !== '') {
    request.anchorDate = form.anchorDate;
  }
  if (usesParameter(form.kind, 'everyMonths') && (form.everyMonths ?? '').trim() !== '') {
    request.everyMonths = Number(form.everyMonths);
  }
  return request;
}

/** Whether a built request says the same thing the server already has. */
export function sameSchedule(schedule: Schedule, request: ScheduleRequest): boolean {
  return (
    schedule.kind === request.kind &&
    (schedule.dayOfMonth ?? null) === (request.dayOfMonth ?? null) &&
    (schedule.month ?? null) === (request.month ?? null) &&
    (schedule.dayOfWeek ?? null) === ((request.dayOfWeek as DayOfWeek | undefined) ?? null) &&
    (schedule.anchorDate ?? null) === (request.anchorDate ?? null) &&
    (schedule.everyMonths ?? null) === (request.everyMonths ?? null)
  );
}

export function buildBillCreate(form: BillFormValue): CreateBillRequest {
  const request: CreateBillRequest = {
    name: form.name.trim(),
    expectedAmount: form.expectedAmount.trim(),
    schedule: buildScheduleRequest(form.schedule),
  };
  if (form.categoryId !== '') {
    request.categoryId = form.categoryId;
  }
  // Sent together or not at all: a bill whose amount varies needs a tolerance, and a fixed one
  // refuses to carry a number that would mean nothing.
  if (form.amountVaries) {
    request.amountVaries = true;
    request.tolerance = form.tolerance.trim();
  }
  if (startsOnItsOwn(form) && form.startDate !== '') {
    request.startDate = form.startDate;
  }
  if (endsOnItsOwn(form) && (form.endDate ?? '') !== '') {
    request.endDate = form.endDate;
  }
  if (form.paidFromAccountId !== '') {
    request.paidFromAccountId = form.paidFromAccountId;
  }
  const debt = buildPaysOffDebt(form.debt);
  if (debt) {
    request.paysOffDebt = debt;
  }
  const payUrl = form.payUrl?.trim() ?? '';
  if (payUrl !== '') {
    request.payUrl = payUrl;
  }
  const saveUp = saveUpRequest(form);
  if (saveUp) {
    request.saveUp = saveUp;
  }
  return request;
}

/**
 * The account Mark paid uses for a bill: its own **Paid from**, else the one this person last paid
 * a bill from. `null` when the bill's own is archived: the payment sheet asks for another.
 */
export function markPaidAccount(bill: Bill, lastUsed: string): string | null {
  if (bill.paidFromAccountId) {
    return bill.paidFromAccountArchived ? null : bill.paidFromAccountId;
  }
  return lastUsed;
}

/**
 * Whether "Starts on" is the form's to send: a fortnightly bill starts on its first payment, and a
 * one-time item's own date is its start (the server ignores one).
 */
function startsOnItsOwn(form: BillFormValue): boolean {
  return !firstDateIsStart(form.schedule.kind) && form.schedule.kind !== 'ONE_TIME';
}

/**
 * Whether a schedule's own date is where it starts, so the form offers no "Starts on": a
 * fortnightly bill's first payment, and the first due date of one every few months (#210).
 */
export function firstDateIsStart(kind: ScheduleKind): boolean {
  return kind === 'FORTNIGHTLY' || kind === 'EVERY_N_MONTHS';
}

/**
 * Whether an income source's "Starts on" is the form's to send: a one-time source's date is its
 * own start, and one every few months starts on its first payday (#210).
 */
export function incomeStartsOnItsOwn(kind: ScheduleKind): boolean {
  return kind !== 'ONE_TIME' && kind !== 'EVERY_N_MONTHS';
}

/** Whether "Last payment" is the form's to send: a one-time item's own date is its end. */
function endsOnItsOwn(form: BillFormValue): boolean {
  return form.schedule.kind !== 'ONE_TIME';
}

/**
 * The patch for an edit: only what changed.
 *
 * `categoryId` is three-way, so the absent case has to be built by *not adding the key*. A client
 * that sent the whole form would clear the category of every bill it edited.
 */
export function buildBillPatch(original: Bill, form: BillFormValue): UpdateBillRequest {
  const patch: UpdateBillRequest = { version: original.version };

  const name = form.name.trim();
  if (name !== original.name) {
    patch.name = name;
  }

  const amount = form.expectedAmount.trim();
  if (!sameAmount(amount, original.expectedAmount)) {
    patch.expectedAmount = amount;
  }

  const schedule = buildScheduleRequest(form.schedule);
  if (!sameSchedule(original.schedule, schedule)) {
    patch.schedule = schedule;
  }

  const category = form.categoryId === '' ? null : form.categoryId;
  if (category !== original.categoryId) {
    patch.categoryId = category;
  }

  // `amountVaries` and `tolerance` move together in both directions: the server refuses a
  // tolerance without the flag, and a flag without a tolerance.
  const tolerance = form.tolerance.trim();
  const toleranceChanged = form.amountVaries && !sameAmount(tolerance, original.tolerance ?? '');
  if (form.amountVaries !== original.amountVaries || toleranceChanged) {
    patch.amountVaries = form.amountVaries;
    if (form.amountVaries) {
      patch.tolerance = tolerance;
    }
  }

  const start = form.startDate === '' ? null : form.startDate;
  if (startsOnItsOwn(form) && start !== (original.startDate ?? null)) {
    patch.startDate = start;
  }

  // Only when it changed: an edit that leaves it says nothing, so it is never dropped (#85).
  if (form.endDate !== undefined && endsOnItsOwn(form)) {
    const end = form.endDate === '' ? null : form.endDate;
    if (end !== (original.endDate ?? null)) {
      patch.endDate = end;
    }
  }

  const paidFrom = form.paidFromAccountId === '' ? null : form.paidFromAccountId;
  if (paidFrom !== (original.paidFromAccountId ?? null)) {
    patch.paidFromAccountId = paidFrom;
  }

  if (form.payUrl !== undefined) {
    const payUrl = form.payUrl.trim() === '' ? null : form.payUrl.trim();
    if (payUrl !== (original.payUrl ?? null)) {
      patch.payUrl = payUrl;
    }
  }

  // Only for a bill that pays off no debt yet: a linked one names its debt instead.
  const debt = original.debtId ? undefined : buildPaysOffDebt(form.debt);
  if (debt) {
    patch.paysOffDebt = debt;
  }

  // "Save up for it" (#212), three-way: sent only when it changed. Switching it on (or to another
  // account) sends the account; switching off, or a schedule that no longer allows it, sends null
  // in the same edit, which is what the server asks for (M6).
  if (form.saveUp !== undefined) {
    const saving = original.saveUp?.open === true;
    const wanted = saveUpRequest(form);
    if (wanted && (!saving || wanted.accountId !== original.saveUp?.accountId)) {
      patch.saveUp = wanted;
    } else if (!wanted && saving) {
      patch.saveUp = null;
    }
  }

  // "From when?" travels only with a change to a dated field: the server answers `400` to a date
  // with nothing to date, so a stale value left in a hidden control must never reach the body.
  if (billPatchChangesAmount(patch) && (form.effectiveFrom ?? '') !== '') {
    patch.effectiveFrom = form.effectiveFrom;
  }

  return patch;
}

/** The pay terms the form describes, with only the kind's own fields. */
export function buildPayTerms(form: IncomeFormValue): PayTermsRequest {
  if (form.payKind === 'HOURLY') {
    return {
      payKind: 'HOURLY',
      hourlyRate: form.hourlyRate.trim(),
      minHours: form.minHours.trim(),
      maxHours: form.maxHours.trim(),
    };
  }
  return { payKind: 'FIXED', amount: form.amount.trim() };
}

/** Whether the form's pay differs from the terms the source showed — the "from when?" question. */
export function payTermsChanged(original: IncomeSource, form: IncomeFormValue): boolean {
  if (form.payKind !== original.payKind) {
    return true;
  }
  if (form.payKind === 'FIXED') {
    return !sameAmount(form.amount.trim(), original.amount);
  }
  return (
    !sameAmount(form.hourlyRate.trim(), original.hourlyRate ?? '') ||
    !sameAmount(form.minHours.trim(), original.minHours ?? '') ||
    !sameAmount(form.maxHours.trim(), original.maxHours ?? '')
  );
}

export function buildIncomeCreate(form: IncomeFormValue): CreateIncomeRequest {
  const request: CreateIncomeRequest = {
    name: form.name.trim(),
    ...buildPayTerms(form),
    schedule: buildScheduleRequest(form.schedule),
  };
  if (form.accountId !== '') {
    request.accountId = form.accountId;
  }
  if (form.startDate !== '' && incomeStartsOnItsOwn(form.schedule.kind)) {
    request.startDate = form.startDate;
  }
  return request;
}

/**
 * @param today `YYYY-MM-DD` in the viewer's calendar: "from the next paycheck" is from today, and
 *   the server would otherwise use its own (UTC) date
 */
export function buildIncomePatch(
  original: IncomeSource,
  form: IncomeFormValue,
  today: string,
): UpdateIncomeRequest {
  const patch: UpdateIncomeRequest = { version: original.version };

  const name = form.name.trim();
  if (name !== original.name) {
    patch.name = name;
  }

  // Terms move wholesale, dated: each paycheck uses the terms in effect on its pay date.
  if (payTermsChanged(original, form)) {
    Object.assign(patch, buildPayTerms(form));
    patch.effectiveFrom = form.changeFrom === 'date' ? form.effectiveFrom : today;
  }

  const start = form.startDate === '' ? null : form.startDate;
  if (incomeStartsOnItsOwn(form.schedule.kind) && start !== original.startDate) {
    patch.startDate = start;
  }

  const schedule = buildScheduleRequest(form.schedule);
  if (!sameSchedule(original.schedule, schedule)) {
    patch.schedule = schedule;
  }

  const account = form.accountId === '' ? null : form.accountId;
  if (account !== original.accountId) {
    patch.accountId = account;
  }

  return patch;
}

/**
 * Recording a payment that was not what was budgeted.
 *
 * Both fields are optional to the server and are omitted when empty rather than sent blank: the
 * one-tap case is "I paid it", which means what was budgeted, today. An actual amount is a string
 * from the keystroke to the database (ADR-0006) — nothing here parses it.
 */
export function buildPaidRecord(form: OccurrenceFormValue): RecordStatusRequest {
  // `requireTransaction` always: Mark paid records a payment or links one, never a bare tick.
  const request: RecordStatusRequest = { status: 'PAID', requireTransaction: true };
  const actual = form.actualAmount.trim();
  if (actual !== '') {
    request.actualAmount = actual;
  }
  if (form.paidDate !== '') {
    request.paidDate = form.paidDate;
  }
  if (form.paidFromAccountId !== '') {
    request.paidFromAccountId = form.paidFromAccountId;
    if (form.bankMatchToken) {
      request.bankMatchToken = form.bankMatchToken;
    }
    if (form.bankRowsDeclined) {
      request.bankRowsDeclined = true;
    }
    if (form.recordDebtPayment) {
      request.recordDebtPayment = true;
    }
  }
  return request;
}

/**
 * The one-tap "I paid it": what was budgeted, on the device's own today.
 *
 * No amount and no `paidDate` — the server defaults both — but the date the server defaults to is
 * the one sent as `today`, in the viewer's calendar, because the server's is UTC.
 *
 * @param paidFromAccountId the account this person last paid bills from, or `''` for none — so the
 *     tap also records the payment in that account
 */
export function buildMarkPaidRecord(
  now: Date = new Date(),
  paidFromAccountId = '',
  recordDebtPayment = false,
): RecordStatusRequest {
  const today = `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
  const request: RecordStatusRequest = { status: 'PAID', today, requireTransaction: true };
  if (paidFromAccountId !== '') {
    request.paidFromAccountId = paidFromAccountId;
    if (recordDebtPayment) {
      request.recordDebtPayment = true;
    }
  }
  return request;
}

/**
 * "Use a transaction already recorded": the occurrence is paid by that transaction as it stands.
 * Sent alone: the amount and date are the transaction's, so none is sent beside it.
 *
 * @param recordDebtPayment the debt box, when it was offered: sent either way (0.8.2), because an
 *   absent one now pays the loan down when that is certain. Leave it undefined when no box was
 *   shown.
 * @param secondDebtPayment the box was ticked past "already logged" (0.8.2).
 */
export function buildLinkRecord(
  transactionId: string,
  now: Date = new Date(),
  recordDebtPayment?: boolean,
  secondDebtPayment = false,
): RecordStatusRequest {
  const today = `${now.getFullYear()}-${`${now.getMonth() + 1}`.padStart(2, '0')}-${`${now.getDate()}`.padStart(2, '0')}`;
  return {
    status: 'PAID',
    today,
    transactionId,
    requireTransaction: true,
    ...(recordDebtPayment === undefined ? {} : { recordDebtPayment }),
    ...(recordDebtPayment === true && secondDebtPayment ? { secondDebtPayment: true } : {}),
  };
}

/** Whether a patch would change anything beyond the version it has to carry. */
export function patchIsEmpty(patch: { version: number }): boolean {
  return Object.keys(patch).length === 1;
}
