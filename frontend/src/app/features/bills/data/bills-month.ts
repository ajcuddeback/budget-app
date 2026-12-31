import { daysBetween } from '../../../core/period';
import { Bill, BillOccurrence, IncomeSource, Paycheck } from './bills.models';

/**
 * The month as the redesigned Bills & income tab lists it (`bills-and-income.md`, *Redesign (A)*).
 *
 * Pure functions of what `GET /api/bills?period=` and `GET /api/income?period=` sent, so the page
 * and its tests read the same rules. **Nothing here adds money up**: the tiles' figures are the
 * server's `total`, `outstanding` and `overdue`; this file only counts rows and orders them.
 */

/** One occurrence of one bill, as a row of its own. */
export interface BillRow {
  readonly bill: Bill;
  readonly occurrence: BillOccurrence;
}

/** One paycheck of one source, as a row of its own. */
export interface PaycheckRow {
  readonly source: IncomeSource;
  readonly paycheck: Paycheck;
}

function rows(bills: readonly Bill[], status: BillOccurrence['status']): BillRow[] {
  return bills.flatMap((bill) =>
    bill.occurrences
      .filter((occurrence) => occurrence.status === status)
      .map((occurrence) => ({ bill, occurrence })),
  );
}

const byName = (left: BillRow, right: BillRow): number =>
  left.bill.name.localeCompare(right.bill.name);

/**
 * *Still to pay*: every `DUE` occurrence across the bills, **overdue first, then by date**, then by
 * name so two bills due the same day keep one order.
 */
export function stillToPay(bills: readonly Bill[]): BillRow[] {
  return rows(bills, 'DUE').sort(
    (left, right) =>
      Number(right.occurrence.overdue) - Number(left.occurrence.overdue) ||
      left.occurrence.dueDate.localeCompare(right.occurrence.dueDate) ||
      byName(left, right),
  );
}

/** The date a paid row is shown and ordered by: when it was paid, else when it was due. */
export function paidOn(occurrence: BillOccurrence): string {
  return occurrence.paidDate ?? occurrence.dueDate;
}

/** *Paid*: every `PAID` occurrence, the latest payment first. */
export function paidRows(bills: readonly Bill[]): BillRow[] {
  return rows(bills, 'PAID').sort(
    (left, right) =>
      paidOn(right.occurrence).localeCompare(paidOn(left.occurrence)) || byName(left, right),
  );
}

/**
 * Skipped occurrences, by date. They did not apply this month, so they are listed under *Not due
 * this month* rather than under *Paid*, and neither tile count includes them.
 */
export function skippedRows(bills: readonly Bill[]): BillRow[] {
  return rows(bills, 'SKIPPED').sort(
    (left, right) =>
      left.occurrence.dueDate.localeCompare(right.occurrence.dueDate) || byName(left, right),
  );
}

/** Bills with no occurrence at all in the month: a yearly bill in another month, an irregular one. */
export function notDueBills(bills: readonly Bill[]): Bill[] {
  return bills.filter((bill) => bill.occurrences.length === 0);
}

/**
 * *Still to pay*'s bills with no set date (#210): an irregular bill with nothing recorded this
 * month. Listed with the month's bills, so it is never out of sight, but counted in no figure until
 * it is paid; once paid it is a *Paid* row like any other.
 */
export function noSetDateBills(bills: readonly Bill[]): Bill[] {
  return notDueBills(bills).filter(hasNoSetDate);
}

/** *Not due this month*: the bills with nothing this month that do have a date to fall on. */
export function notDueDatedBills(bills: readonly Bill[]): Bill[] {
  return notDueBills(bills).filter((bill) => !hasNoSetDate(bill));
}

/** A bill with no date to fall on: it is recorded when it happens (*Mark paid*). */
export function hasNoSetDate(bill: Bill): boolean {
  return (
    bill.schedule.kind === 'IRREGULAR' ||
    (bill.schedule.kind === 'ONE_TIME' && !bill.schedule.anchorDate)
  );
}

/**
 * *"5 of 9 paid"*: the occurrences the bills `total` counts — paid and due. **A skipped one counts in
 * neither number**, as it counts nothing in `total` (`BillPlan.forPeriod`).
 */
export function billCounts(bills: readonly Bill[]): { paid: number; count: number } {
  const occurrences = bills.flatMap((bill) => bill.occurrences);
  const paid = occurrences.filter((one) => one.status === 'PAID').length;
  const due = occurrences.filter((one) => one.status === 'DUE').length;
  return { paid, count: paid + due };
}

/** *"1 of 3 paychecks received"*, counted from `paychecks[].received` over every source sent. */
export function paycheckCounts(sources: readonly IncomeSource[]): {
  received: number;
  count: number;
} {
  const paychecks = sources.flatMap((source) => source.paychecks);
  return {
    received: paychecks.filter((one) => one.received).length,
    count: paychecks.length,
  };
}

/** *Coming in*: each paycheck of the given sources, by pay date, then by source name. */
export function paycheckRows(sources: readonly IncomeSource[]): PaycheckRow[] {
  return sources
    .flatMap((source) => source.paychecks.map((paycheck) => ({ source, paycheck })))
    .sort(
      (left, right) =>
        left.paycheck.payDate.localeCompare(right.paycheck.payDate) ||
        left.source.name.localeCompare(right.source.name),
    );
}

/** Whole days an overdue occurrence is late, by the viewer's calendar. Never below one. */
export function daysLate(dueDate: string, today: string): number {
  return Math.max(1, daysBetween(dueDate, today));
}

/** Whether a date is today, tomorrow, or another day, by the viewer's calendar. */
export function nearDay(date: string, today: string): 'today' | 'tomorrow' | 'date' {
  const days = daysBetween(today, date);
  return days === 0 ? 'today' : days === 1 ? 'tomorrow' : 'date';
}

/** A figure the server sent that is zero, read from its digits and never from a parse. */
export function isZeroAmount(amount: string): boolean {
  return /^[-+]?0*(\.0*)?$/.test(amount.trim());
}

/** The part of a statement-name question {@link asksAbout} reads. */
interface AskAbout {
  choices: readonly { billId: string; dueDate: string | null }[];
}

/**
 * The questions about a bill still to pay: any choice naming one of `due`, each `billId:dueDate`.
 * In the order the server sent them. Needs you keeps the whole list.
 */
export function asksAbout<T extends AskAbout>(asks: readonly T[], due: ReadonlySet<string>): T[] {
  return asks.filter((ask) =>
    ask.choices.some(
      (choice) => choice.dueDate !== null && due.has(`${choice.billId}:${choice.dueDate}`),
    ),
  );
}
