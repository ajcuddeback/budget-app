import { MessageKey } from '../../../core/i18n/messages';
import { sameAmount } from '../../../core/money';
import { shiftPeriod } from '../../../core/period';
import { ScheduleFormValue, buildScheduleRequest, sameSchedule } from '../../bills/data/bill-patch';
import { Schedule, ScheduleRequest } from '../../bills/data/schedule.models';
import {
  ChangeKind,
  ChangePayload,
  Figures,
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

/** How a difference reads: more money in, less committed and more left are good. */
export type Tone = 'good' | 'worse' | 'none';

export function toneOf(name: keyof Figures, direction: Direction): Tone {
  if (direction === 'same') {
    return 'none';
  }
  const raisesLeft = name === 'income' || name === 'left';
  return raisesLeft === (direction === 'more') ? 'good' : 'worse';
}

/** The words a difference is said in, beside its amount. */
export function diffKey(name: keyof Figures, direction: Direction): MessageKey {
  if (direction === 'same') {
    return 'planner.diff.same';
  }
  if (name === 'left') {
    return direction === 'more' ? 'planner.diff.moreLeft' : 'planner.diff.lessLeft';
  }
  return direction === 'more' ? 'planner.diff.more' : 'planner.diff.less';
}

/** What the change form holds. Every field is a string, as an input gives it back. */
export interface ChangeFormValue {
  name: string;
  amount: string;
  schedule: ScheduleFormValue;
  startDate: string;
  /**
   * "From when" for an income or bill amount, and "Last pay date" for retiring income. A bill's
   * is the first due date the new amount applies to, by the real bill's rule (#85).
   */
  date: string;
  /** A bill's "Ends on", `YYYY-MM-DD` or `''` for none (#85). */
  endDate?: string;
  /** A goal's plan changes from this month on, `YYYY-MM` (#136). */
  month?: string;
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
  // And its end: only a repeating bill stops on a date (#85).
  const endDate = targetType === 'BILL' && schedule.kind !== 'ONE_TIME' ? (form.endDate ?? '') : '';

  if (targetType === 'DEBT_PLAN') {
    return base !== null && sameAmount(base.amount, amount) ? null : { extraAmount: amount };
  }
  if (targetType === 'GOAL') {
    // Both fields are always sent: a plan step is a month and an amount. An amount that is what
    // the real plan already has in force that month changes nothing.
    return base !== null && sameAmount(base.amount, amount) && base.period === form.month
      ? null
      : { fromPeriod: form.month ?? '', monthlyAmount: amount };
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
      ...(endDate ? { endDate } : {}),
    };
  }

  const payload: ChangePayload = {};
  if (base === null || name !== base.name) {
    payload.name = name;
  }
  if (base === null || !sameAmount(base.amount, amount)) {
    payload[amountField] = amount;
    // From a date, by the real rule (ADR-0044, ADR-0056): the months before it keep theirs.
    if (form.date) {
      payload.effectiveFrom = form.date;
    }
  }
  if (base === null || base.schedule === null || !sameSchedule(base.schedule, schedule)) {
    payload.schedule = schedule;
  }
  if (startDate && startDate !== (base?.startDate ?? '')) {
    payload.startDate = startDate;
  }
  if (endDate && endDate !== (base?.endDate ?? '')) {
    payload.endDate = endDate;
  }
  return Object.keys(payload).length === 0 ? null : payload;
}

/**
 * What a replacement of a bill change must say to clear a date the change had (#85): the server
 * keeps a date a replacement leaves out, so an older phone never drops one, and only an explicit
 * `null` removes it. Returns the payload with those `null`s added.
 */
export function clearingDates(
  payload: ChangePayload,
  existing: ScenarioChange | null,
  form: ChangeFormValue,
): ChangePayload {
  if (existing?.kind !== 'EDIT' || existing.targetType !== 'BILL') {
    return payload;
  }
  const cleared: ChangePayload = { ...payload };
  if (existing.payload.endDate && !form.endDate) {
    cleared.endDate = null;
  }
  if (existing.payload.effectiveFrom && cleared.expectedAmount !== undefined && !form.date) {
    cleared.effectiveFrom = null;
  }
  return cleared;
}

/** The amount a payload sets, whichever field its target keeps it in. */
export function payloadAmount(payload: ChangePayload): string | null {
  return (
    payload.expectedAmount ?? payload.amount ?? payload.extraAmount ?? payload.monthlyAmount ?? null
  );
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
  field:
    | 'name'
    | 'amount'
    | 'schedule'
    | 'startDate'
    | 'effectiveFrom'
    | 'endDate'
    | 'endsOn'
    | 'month'
    | 'fromPeriod';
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
  if (payload.effectiveFrom != null) {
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
  if (payload.fromPeriod !== undefined) {
    rows.push({ field: 'fromPeriod', from: null, to: payload.fromPeriod });
  }
  if (payload.endDate != null) {
    // A bill's end date (#85) is not income's last pay date, and is worded as its own field.
    rows.push({
      field: change.targetType === 'BILL' ? 'endsOn' : 'endDate',
      from: change.targetType === 'BILL' ? (live?.endDate ?? null) : null,
      to: payload.endDate,
    });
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
    endDate: payload.endDate ?? null,
    version: 0,
    period: payload.fromPeriod ?? null,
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
    endDate: payload.endDate ?? real.endDate ?? null,
    effectiveFrom: payload.effectiveFrom ?? null,
    version: real.version,
    period: payload.fromPeriod ?? real.period ?? null,
  };
}

/** A goal change that sets nothing aside from its month on: the goal is paused there. */
export function pausesGoal(change: ScenarioChange): boolean {
  return (
    change.targetType === 'GOAL' &&
    change.payload.monthlyAmount !== undefined &&
    sameAmount(change.payload.monthlyAmount, '0')
  );
}

/**
 * The goal changes that start after `month`, by goal id: the line shows the same real and scenario
 * amount until then, so it says when the change starts. A pause already in force is the line's own
 * `pausedFrom`, so it is not repeated here.
 */
export function goalChangesAfter(
  changes: readonly ScenarioChange[],
  month: string,
): ReadonlyMap<string, { fromPeriod: string; monthlyAmount: string; pauses: boolean }> {
  const later = new Map<string, { fromPeriod: string; monthlyAmount: string; pauses: boolean }>();
  for (const change of changes) {
    const { fromPeriod, monthlyAmount } = change.payload;
    if (
      change.targetType === 'GOAL' &&
      change.kind === 'EDIT' &&
      change.targetId !== null &&
      fromPeriod !== undefined &&
      monthlyAmount !== undefined &&
      fromPeriod > month
    ) {
      later.set(change.targetId, {
        fromPeriod,
        monthlyAmount,
        pauses: sameAmount(monthlyAmount, '0'),
      });
    }
  }
  return later;
}

/**
 * The amount a goal's plan has in force in `month`: its latest step at or before it, and nothing
 * before the first. Picks a step; it adds and subtracts no money. `steps` may be in any order.
 */
export function stepInForce(
  steps: readonly { fromPeriod: string; monthlyAmount: string }[],
  month: string,
): string {
  let found: { fromPeriod: string; monthlyAmount: string } | null = null;
  for (const step of steps) {
    // `YYYY-MM` sorts as text.
    if (step.fromPeriod <= month && (found === null || step.fromPeriod > found.fromPeriod)) {
      found = step;
    }
  }
  return found === null ? '0' : found.monthlyAmount;
}
