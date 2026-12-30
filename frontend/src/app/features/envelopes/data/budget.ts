import { MessageKey } from '../../../core/i18n/messages';
import { amountFraction, compareAmounts, magnitude, sameAmount } from '../../../core/money';
import { Bill, PeriodSummary, isNegative } from '../../bills/data/bills.models';
import { Envelope } from './envelope.models';

/**
 * Envelopes whose over-plan note someone answered "Leave it" for, on this browser: an id names one
 * month's copy. One person's answer, so it is forgotten when a session ends (`AuthService`).
 */
export const FIX_LEFT_KEY = 'budget-owl.budget.fix-left';

/**
 * The envelope the mascot offers to fix: the one furthest over (the most negative `remaining`),
 * ties broken by name so the same month always shows the same note. `null` when none is over.
 */
export function furthestOver(envelopes: readonly Envelope[]): Envelope | null {
  let worst: Envelope | null = null;
  for (const envelope of envelopes) {
    if (envelope.archived || !isNegative(envelope.remaining)) {
      continue;
    }
    const order = worst === null ? -1 : compareAmounts(envelope.remaining, worst.remaining);
    if (order === null) {
      continue;
    }
    if (order < 0 || (order === 0 && worst !== null && envelope.name < worst.name)) {
      worst = envelope;
    }
  }
  return worst;
}

/** The colour role a Still free segment wears; the stylesheet maps each to a token. */
export type SegmentTone = 'bills' | 'envelopes' | 'debt' | 'goals' | 'over' | 'outside' | 'free';

export interface StillFreeSegment {
  readonly tone: SegmentTone;
  readonly label: MessageKey;
  /** The server's figure for the term, shown in the legend. */
  readonly amount: string;
  /** The segment's width: a share of the bar's whole, 0 to 1. Geometry, never money. */
  readonly share: number;
}

/**
 * The Still free bar: one segment per non-zero term of the summary's breakdown, in its order, each
 * a share of `income` (or of `committed` when the month is over plan), then what is still free.
 * Every amount is the server's string; nothing is summed here. `[]` from a server older than 0.5.0,
 * which sends no breakdown, so the card shows the figure and the sentence only.
 */
export function stillFreeSegments(summary: PeriodSummary): StillFreeSegment[] {
  const breakdown = summary.breakdown;
  if (!breakdown || !summary.committed) {
    return [];
  }
  const over = isNegative(summary.left);
  const whole = over ? summary.committed : summary.income;
  const terms: [SegmentTone, MessageKey, string | undefined][] = [
    ['bills', 'bills.committed.bills', breakdown.bills.amount],
    ['envelopes', 'bills.committed.envelopes', breakdown.envelopes.amount],
    ['debt', 'bills.committed.debtPayments', breakdown.debtPayments.amount],
    ['goals', 'bills.committed.goals', breakdown.goals.amount],
    ['over', 'bills.committed.overPlan', breakdown.overPlan?.amount],
    ['outside', 'bills.committed.notInPlan', breakdown.notInPlan?.amount],
    ['outside', 'bills.summary.movedToInvestments', summary.movedToInvestments],
  ];
  if (!over) {
    terms.push(['free', 'budget.free.segment', summary.left]);
  }
  return terms
    .filter((term): term is [SegmentTone, MessageKey, string] => {
      const amount = term[2];
      return amount !== undefined && !sameAmount(amount, '0') && !isNegative(amount);
    })
    .map(([tone, label, amount]) => ({
      tone,
      label,
      amount,
      share: Math.min(1, Math.max(0, amountFraction(amount, whole) ?? 0)),
    }));
}

/** What Still free says: the figure, its sign as words, and the magnitude to show. */
export function stillFreeFigure(summary: PeriodSummary): { over: boolean; shown: string } {
  const over = isNegative(summary.left);
  return { over, shown: over ? magnitude(summary.left) : summary.left };
}

/** Days left in `period` counting today, or `null` when `today` is not in it. */
export function daysToGo(period: string, today: string): number | null {
  if (!today.startsWith(`${period}-`)) {
    return null;
  }
  const [year, month] = period.split('-').map(Number);
  const lastDay = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return lastDay - Number(today.slice(8, 10)) + 1;
}

export interface UnpaidBill {
  readonly key: string;
  readonly billId: string;
  readonly name: string;
  readonly categoryName: string | null;
  readonly categoryParentName: string | null;
  readonly dueDate: string;
  readonly amount: string;
  readonly currency: string;
  readonly overdue: boolean;
}

/** The month's unpaid occurrences, overdue first, then by due date; at most `limit`. */
export function unpaidBills(bills: readonly Bill[], limit = 3): UnpaidBill[] {
  const rows: UnpaidBill[] = [];
  for (const bill of bills) {
    if (!bill.active) {
      continue;
    }
    for (const occurrence of bill.occurrences) {
      if (occurrence.status !== 'DUE') {
        continue;
      }
      rows.push({
        key: `${bill.id}|${occurrence.dueDate}`,
        billId: bill.id,
        name: bill.name,
        categoryName: bill.categoryName,
        categoryParentName: bill.categoryParentName,
        dueDate: occurrence.dueDate,
        amount: occurrence.expectedAmount,
        currency: bill.currency,
        overdue: occurrence.overdue,
      });
    }
  }
  return rows
    .sort(
      (a, b) =>
        Number(b.overdue) - Number(a.overdue) ||
        a.dueDate.localeCompare(b.dueDate) ||
        a.name.localeCompare(b.name),
    )
    .slice(0, limit);
}

export interface RepeatAllResult {
  /** The names repeated, in the order they were asked. */
  readonly repeated: readonly string[];
  /** The envelope it stopped on, and why; `null` when every one was repeated. */
  readonly failed: { readonly name: string; readonly error: unknown } | null;
}

/**
 * Repeats each envelope in turn and **stops at the first failure**, so the person is told exactly
 * which were repeated rather than left guessing which of a burst of requests landed.
 */
export async function repeatAll(
  envelopes: readonly Envelope[],
  repeat: (envelope: Envelope) => Promise<unknown>,
): Promise<RepeatAllResult> {
  const repeated: string[] = [];
  for (const envelope of envelopes) {
    try {
      await repeat(envelope);
    } catch (error) {
      return { repeated, failed: { name: envelope.name, error } };
    }
    repeated.push(envelope.name);
  }
  return { repeated, failed: null };
}
