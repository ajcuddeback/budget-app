import { MessageKey } from '../../../core/i18n/messages';

/**
 * How often something recurs — a **small closed set, not a recurrence rule** (ADR-0032).
 *
 * Bills and income schedule the same way, so one set of shapes serves both: money leaving on a
 * date and money arriving on one are the same arithmetic. The server shares them too
 * (`common/schedule/web/ScheduleResponse`).
 */
export const SCHEDULE_KINDS = [
  'MONTHLY',
  'YEARLY',
  // Every 2–11 months from a first due date (#210). Shown after Every year in the picker.
  'EVERY_N_MONTHS',
  'WEEKLY',
  'FORTNIGHTLY',
  'IRREGULAR',
  'ONE_TIME',
] as const;

export type ScheduleKind = (typeof SCHEDULE_KINDS)[number];

/** ISO order, Monday first — the order the weekday picker shows and `formatWeekday` numbers. */
export const DAYS_OF_WEEK = [
  'MONDAY',
  'TUESDAY',
  'WEDNESDAY',
  'THURSDAY',
  'FRIDAY',
  'SATURDAY',
  'SUNDAY',
] as const;

export type DayOfWeek = (typeof DAYS_OF_WEEK)[number];

export const MONTHS_OF_YEAR: readonly number[] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12];

/** Day of the month a monthly or yearly schedule may name. 29–31 are clamped by the server. */
export const DAYS_OF_MONTH: readonly number[] = Array.from({ length: 31 }, (_, index) => index + 1);

const KIND_KEY: Readonly<Record<ScheduleKind, MessageKey>> = {
  MONTHLY: 'bills.kind.MONTHLY',
  YEARLY: 'bills.kind.YEARLY',
  WEEKLY: 'bills.kind.WEEKLY',
  FORTNIGHTLY: 'bills.kind.FORTNIGHTLY',
  IRREGULAR: 'bills.kind.IRREGULAR',
  ONE_TIME: 'bills.kind.ONE_TIME',
  EVERY_N_MONTHS: 'bills.kind.EVERY_N_MONTHS',
};

const SAID_KEY: Readonly<Record<ScheduleKind, MessageKey>> = {
  MONTHLY: 'bills.said.MONTHLY',
  YEARLY: 'bills.said.YEARLY',
  WEEKLY: 'bills.said.WEEKLY',
  FORTNIGHTLY: 'bills.said.FORTNIGHTLY',
  IRREGULAR: 'bills.said.IRREGULAR',
  ONE_TIME: 'bills.said.ONE_TIME',
  EVERY_N_MONTHS: 'bills.said.EVERY_N_MONTHS',
};

export function isScheduleKind(value: string): value is ScheduleKind {
  return (SCHEDULE_KINDS as readonly string[]).includes(value);
}

export function isDayOfWeek(value: string): value is DayOfWeek {
  return (DAYS_OF_WEEK as readonly string[]).includes(value);
}

/**
 * The name of a kind, typed so a template cannot ask for a key that does not exist.
 *
 * A kind this client has never heard of is a newer server, not a bug: it gets a neutral word
 * rather than a `SCREAMING_SNAKE` code.
 */
export function scheduleKindKey(kind: string): MessageKey {
  return isScheduleKind(kind) ? KIND_KEY[kind] : 'bills.kind.unknown';
}

/** The sentence that describes a schedule, before its parameters are filled in. */
export function scheduleSaidKey(kind: string): MessageKey {
  return isScheduleKind(kind) ? SAID_KEY[kind] : 'bills.kind.unknown';
}

/** `'WEDNESDAY'` → `3`, the ISO weekday number `I18nService.formatWeekday` takes. */
export function isoWeekday(day: DayOfWeek): number {
  return DAYS_OF_WEEK.indexOf(day) + 1;
}

/** The weekday a `YYYY-MM-DD` date falls on, or `null` for anything that is not one. */
export function weekdayOf(date: string): DayOfWeek | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (match === null) {
    return null;
  }
  const day = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])));
  if (Number.isNaN(day.getTime())) {
    return null;
  }
  // getUTCDay is Sunday-first; DAYS_OF_WEEK is Monday-first.
  return DAYS_OF_WEEK[(day.getUTCDay() + 6) % 7];
}

/**
 * The parameters each kind uses — **and no others**.
 *
 * The server refuses a parameter the kind has no use for rather than ignoring it, because
 * ignoring it loses an edit (`ScheduleRequest.refuse`). So this table is what the form shows and
 * what the request carries; both read it, so they cannot disagree.
 */
export const SCHEDULE_PARAMETERS: Readonly<Record<ScheduleKind, readonly ScheduleParameter[]>> = {
  MONTHLY: ['dayOfMonth'],
  YEARLY: ['month', 'dayOfMonth'],
  WEEKLY: ['dayOfWeek'],
  FORTNIGHTLY: ['dayOfWeek', 'anchorDate'],
  IRREGULAR: [],
  // The date is the item's own: one anchorDate, and no repeating parameter.
  ONE_TIME: ['anchorDate'],
  // How many months, and the first due date they count from.
  EVERY_N_MONTHS: ['everyMonths', 'anchorDate'],
};

export type ScheduleParameter = 'dayOfMonth' | 'month' | 'dayOfWeek' | 'anchorDate' | 'everyMonths';

/** The month counts Every few months offers: one is Every month and twelve Every year. */
export const EVERY_MONTHS_MIN = 2;
export const EVERY_MONTHS_MAX = 11;
/** What the month count starts at when Every few months is chosen: a quarter. */
export const EVERY_MONTHS_DEFAULT = 3;

/**
 * The next due date of a schedule every `everyMonths` months from `anchorDate`, on or after
 * `today`: the anchor's day in every N-th month, clamped to the month's end as the server does, so
 * a 31 January bill every three months falls on 30 April and then 31 July. The anchor itself when
 * it has not come yet. `null` when the inputs are not dates.
 */
export function nextEveryFewMonths(
  anchorDate: string,
  everyMonths: number,
  today: string,
): string | null {
  const anchor = /^(\d{4})-(\d{2})-(\d{2})$/.exec(anchorDate);
  if (anchor === null || !/^\d{4}-\d{2}-\d{2}$/.test(today) || everyMonths < 1) {
    return null;
  }
  const start = Number(anchor[1]) * 12 + Number(anchor[2]) - 1;
  const day = Number(anchor[3]);
  const now = Number(today.slice(0, 4)) * 12 + Number(today.slice(5, 7)) - 1;
  const dateAt = (step: number): string => {
    const index = start + step * everyMonths;
    const year = Math.floor(index / 12);
    const month = index % 12;
    const last = new Date(Date.UTC(year, month + 1, 0)).getUTCDate();
    return `${year}-${`${month + 1}`.padStart(2, '0')}-${`${Math.min(day, last)}`.padStart(2, '0')}`;
  };
  // The first step whose month is today's or later; one more when that date has already gone.
  const step = Math.max(0, Math.ceil((now - start) / everyMonths));
  const date = dateAt(step);
  return date >= today ? date : dateAt(step + 1);
}

export function usesParameter(kind: ScheduleKind, parameter: ScheduleParameter): boolean {
  return SCHEDULE_PARAMETERS[kind].includes(parameter);
}

/** A schedule as the server reports one: the kind, and only the parameters that kind uses. */
export interface Schedule {
  kind: ScheduleKind;
  dayOfMonth: number | null;
  month: number | null;
  dayOfWeek: DayOfWeek | null;
  /**
   * `YYYY-MM-DD`. The date a fortnightly schedule counts from, a one-time item's own date, or the
   * first due date of one every few months.
   */
  anchorDate: string | null;
  /** 2–11 for `EVERY_N_MONTHS` (#210); absent from an older server, null for every other kind. */
  everyMonths?: number | null;
}

/**
 * A schedule as a request body carries one.
 *
 * Every parameter is optional and a kind sends only its own: an absent property and a `null` are
 * the same thing to the server, but a *present* property the kind does not use is a `400`.
 */
export interface ScheduleRequest {
  kind: ScheduleKind;
  dayOfMonth?: number;
  month?: number;
  dayOfWeek?: DayOfWeek;
  anchorDate?: string;
  everyMonths?: number;
}
