import { MessageKey } from '../../../core/i18n/messages';
import { sameAmount } from '../../../core/money';
import { PeriodSummary, isNegative } from '../../bills/data/bills.models';

/** Which of the hero's sentences the month's summary calls for (`dashboard.md`, *The hero*). */
export type HeroCase = 'covered' | 'planned' | 'over' | 'empty';

/** "Good morning" before noon, "Good afternoon" before six, "Good evening" after, by the device. */
export function greetingKey(now: Date): MessageKey {
  const hour = now.getHours();
  if (hour < 12) {
    return 'home.hero.morning';
  }
  return hour < 18 ? 'home.hero.afternoon' : 'home.hero.evening';
}

/** The first word of a display name: "Alex" from "Alex Rivera". */
export function firstName(displayName: string): string {
  return displayName.trim().split(/\s+/)[0] ?? '';
}

/**
 * Every term of the month is zero: nothing planned yet. The same five terms Bills & income's
 * What's left is the difference of; nothing is summed here.
 */
export function nothingPlanned(summary: PeriodSummary): boolean {
  return [
    summary.income,
    summary.bills,
    summary.envelopesAllocated,
    summary.debtMinimumsNotInBills,
    summary.goalsSetAside,
  ].every((term) => sameAmount(term, '0'));
}

/** The sentence restates `left` and only `left` (ADR-0040): above, at, or below zero. */
export function heroCase(summary: PeriodSummary): HeroCase {
  if (nothingPlanned(summary)) {
    return 'empty';
  }
  if (isNegative(summary.left)) {
    return 'over';
  }
  return sameAmount(summary.left, '0') ? 'planned' : 'covered';
}

/** Days after today in today's month: 0 on its last day. */
export function daysLeft(today: string): number {
  const [year, month, day] = today.split('-').map(Number);
  return new Date(year, month, 0).getDate() - day;
}
