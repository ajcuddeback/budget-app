import { sameAmount } from '../../../core/money';
import { shiftPeriod } from '../../../core/period';
import { ScheduleFormValue, buildScheduleRequest, sameSchedule } from '../../bills/data/bill-patch';
import { Schedule, ScheduleRequest } from '../../bills/data/schedule.models';
import {
  ChangeKind,
  ChangePayload,
  MONTHS_AHEAD,
  RealItem,
  ScenarioChange,
  TargetType,
} from './planner.models';

/**
 * Everything here is a pure function of its arguments. None of it computes money: a figure is
 * shown as the server sent it, and a difference is the server's (ADR-0006, ADR-0061).
 */

/** This month and the 24 after it, oldest first, as the month picker lists them. */
export function monthOptions(thisMonth: string): string[] {
  return Array.from({ length: MONTHS_AHEAD + 1 }, (_, step) => shiftPeriod(thisMonth, step));
}

/** The planner opens on next month: this one is mixed with what has already been paid. */
export function defaultMonth(thisMonth: string): string {
  return shiftPeriod(thisMonth, 1);
}

export type Direction = 'more' | 'less' | 'same';

/**
 * Which way a server-computed difference points, from its sign. String inspection, no parse: any
 * non-zero digit makes it a real difference.
 */
export function directionOf(difference: string): Direction {
  if (!/[1-9]/.test(difference)) {
    return 'same';
  }
  return difference.trim().startsWith('-') ? 'less' : 'more';
}

/** The magnitude of a signed amount string, for "$120.00 more left". */
export function magnitude(difference: string): string {
  return difference.trim().replace(/^[-+]/, '');
}

/** What the change form holds. Every field is a string, as an input gives it back. */
export interface ChangeFormValue {
  name: string;
  amount: string;
  schedule: ScheduleFormValue;
  startDate: string;
  /** "From when" for an income amount, and "Last pay date" for retiring one. */
  date: string;
}

/**
 * The payload a form makes, in the planner's shape for that kind of change.
 *
 * An add sends everything. An edit sends **only what differs from the real item**, so the rest
 * keeps following the real plan (planner.md, "Fields left alone follow the real plan"). `null`
 * means nothing differs: the dialog says so rather than sending an empty edit the server refuses.
 */
export function buildPayload(
  targetType: TargetType,
  kind: ChangeKind,
  form: ChangeFormValue,
  base: RealItem | null,
  month: string,
): ChangePayload | null {
  const amount = form.amount.trim();
  const name = form.name.trim();
  const schedule = buildScheduleRequest(form.schedule);
  // A one-time item's own date is its start; the server ignores one, so none is sent.
  const startDate = schedule.kind === 'ONE_TIME' ? '' : form.startDate;

  if (targetType === 'DEBT_PLAN') {
    return base !== null && sameAmount(base.amount, amount) ? null : { extraAmount: amount };
  }
  if (kind === 'REMOVE') {
    return targetType === 'INCOME' ? { endDate: form.date } : {};
  }
  if (targetType === 'ENVELOPE') {
    return kind === 'ADD'
      ? { name, month, amount }
      : base !== null && sameAmount(base.amount, amount)
        ? null
        : { amount };
  }

  const amountField = targetType === 'BILL' ? 'expectedAmount' : 'amount';
  if (kind === 'ADD') {
    return {
      name,
      [amountField]: amount,
      schedule,
      ...(startDate ? { startDate } : {}),
    };
  }

  const payload: ChangePayload = {};
  if (base === null || name !== base.name) {
    payload.name = name;
  }
  if (base === null || !sameAmount(base.amount, amount)) {
    payload[amountField] = amount;
    if (targetType === 'INCOME' && form.date) {
      payload.effectiveFrom = form.date;
    }
  }
  if (base === null || base.schedule === null || !sameSchedule(base.schedule, schedule)) {
    payload.schedule = schedule;
  }
  if (startDate && startDate !== (base?.startDate ?? '')) {
    payload.startDate = startDate;
  }
  return Object.keys(payload).length === 0 ? null : payload;
}

/** The amount a payload sets, whichever field its target keeps it in. */
export function payloadAmount(payload: ChangePayload): string | null {
  return payload.expectedAmount ?? payload.amount ?? payload.extraAmount ?? null;
}

/** A schedule request as the schedule the sentence builder reads. */
export function requestAsSchedule(request: ScheduleRequest): Schedule {
  return {
    kind: request.kind,
    dayOfMonth: request.dayOfMonth ?? null,
    month: request.month ?? null,
    dayOfWeek: request.dayOfWeek ?? null,
    anchorDate: request.anchorDate ?? null,
  };
}

/** One row of "this is what will be written": the real value, then the new one. */
export interface PreviewRow {
  field: 'name' | 'amount' | 'schedule' | 'startDate' | 'effectiveFrom' | 'endDate' | 'month';
  /** `null` when there is nothing real to compare to: an add, or a field not on the item. */
  from: string | null;
  to: string;
}

/**
 * The fields a change will write, real beside new. Strings only: amounts and dates stay the
 * strings they arrived as, and the dialog formats them.
 */
export function previewRows(change: ScenarioChange, live: RealItem | null): PreviewRow[] {
  const payload = change.payload;
  const rows: PreviewRow[] = [];
  if (payload.name !== undefined) {
    rows.push({ field: 'name', from: live?.name ?? null, to: payload.name });
  }
  const amount = payloadAmount(payload);
  if (amount !== null) {
    rows.push({ field: 'amount', from: live?.amount ?? null, to: amount });
  }
  if (payload.effectiveFrom !== undefined) {
    rows.push({ field: 'effectiveFrom', from: null, to: payload.effectiveFrom });
  }
  if (payload.schedule !== undefined) {
    rows.push({ field: 'schedule', from: null, to: '' });
  }
  if (payload.startDate !== undefined) {
    rows.push({ field: 'startDate', from: live?.startDate ?? null, to: payload.startDate });
  }
  if (payload.month !== undefined) {
    rows.push({ field: 'month', from: null, to: payload.month });
  }
  if (payload.endDate !== undefined) {
    rows.push({ field: 'endDate', from: null, to: payload.endDate });
  }
  return rows;
}

/** Whether a change can be applied: a gone target or an unreadable payload cannot. */
export function canApply(change: ScenarioChange): boolean {
  return change.status === 'APPLIES' || change.status === 'TARGET_CHANGED';
}

/** An edit or removal carries the real item's version; an add carries none. */
export function needsVersion(change: ScenarioChange): boolean {
  return change.kind !== 'ADD';
}

/** What a form for an added item starts from: what the change already sets. */
export function addBase(payload: ChangePayload): RealItem {
  return {
    name: payload.name ?? '',
    amount: payloadAmount(payload) ?? '',
    schedule: payload.schedule ? requestAsSchedule(payload.schedule) : null,
    startDate: payload.startDate ?? null,
    version: 0,
  };
}

/** What a form for an edit starts from: the real item, with the change's own values over it. */
export function editBase(real: RealItem, payload: ChangePayload | null): RealItem {
  if (payload === null) {
    return real;
  }
  return {
    name: payload.name ?? real.name,
    amount: payloadAmount(payload) ?? real.amount,
    schedule: payload.schedule ? requestAsSchedule(payload.schedule) : real.schedule,
    startDate: payload.startDate ?? real.startDate,
    version: real.version,
  };
}
