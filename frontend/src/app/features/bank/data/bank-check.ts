import { MessageKey, MessageParams } from '../../../core/i18n/messages';

/** A sentence to render: a message key and its parameters. */
export interface CheckSaid {
  readonly key: MessageKey;
  readonly params?: MessageParams;
}

/** When Budget Owl last reached the bank behind a figure, and whether it is failing to now. */
export interface CheckState {
  readonly checkedAt: string | null;
  readonly failing: boolean;
}

/** What a page hands in, so these functions hold no locale. */
export interface CheckFormatters {
  /** A calendar date or an instant, as the page shows a date. */
  date(iso: string): string;
  /** An instant's time, in the reader's own zone. */
  time(iso: string): string;
}

/** `YYYY-MM-DD` of an instant in the reader's own zone. */
export function localDay(at: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${at.getFullYear()}-${pad(at.getMonth() + 1)}-${pad(at.getDate())}`;
}

/** "Checked with your bank today at 3:12 PM", or on another day; null before the first check. */
export function checkedSaid(
  checkedAt: string | null,
  f: CheckFormatters,
  now: Date,
): CheckSaid | null {
  if (checkedAt === null) {
    return null;
  }
  const at = new Date(checkedAt);
  return localDay(at) === localDay(now)
    ? { key: 'bank.check.today', params: { time: f.time(checkedAt) } }
    : { key: 'bank.check.on', params: { date: f.date(checkedAt), time: f.time(checkedAt) } };
}

/**
 * The two facts a figure from the bank carries, one line each (#174): the day the bank's own figure
 * is from, and when Budget Owl last reached the bank. The first is left out when it is the day of
 * the check, so a figure checked today and dated today says one thing. A failing check says so
 * plainly in place of the second. A server a release behind sends no check: only the first line.
 *
 * @param figureDay the bank's own date for the figure, `YYYY-MM-DD`; null when it sent none
 */
export function bankLines(
  figureDay: string | null,
  check: CheckState | null,
  f: CheckFormatters,
  now: Date,
): readonly CheckSaid[] {
  const checkedAt = check?.checkedAt ?? null;
  const lines: CheckSaid[] = [];
  const sameDay = checkedAt !== null && figureDay === localDay(new Date(checkedAt));
  if (figureDay !== null && !sameDay) {
    lines.push({ key: 'bank.check.figure', params: { date: f.date(figureDay) } });
  }
  if (check === null) {
    return lines;
  }
  if (check.failing) {
    lines.push(
      checkedAt === null
        ? { key: 'bank.check.failingNever' }
        : { key: 'bank.check.failing', params: { date: f.date(checkedAt) } },
    );
  } else {
    lines.push(checkedSaid(checkedAt, f, now) ?? { key: 'bank.check.never' });
  }
  return lines;
}

/** "Next check about 9:15 PM" (#174); null when the schedule will not try it. */
export function nextCheckSaid(
  nextCheckAt: string | null | undefined,
  f: CheckFormatters,
  now: Date,
): CheckSaid | null {
  if (!nextCheckAt) {
    return null;
  }
  return localDay(new Date(nextCheckAt)) === localDay(now)
    ? { key: 'bank.next.today', params: { time: f.time(nextCheckAt) } }
    : { key: 'bank.next.on', params: { date: f.date(nextCheckAt), time: f.time(nextCheckAt) } };
}
