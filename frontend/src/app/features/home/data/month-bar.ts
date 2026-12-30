import { MessageKey } from '../../../core/i18n/messages';
import { amountFraction, isAmount, sameAmount } from '../../../core/money';
import { PeriodSummary, isNegative } from '../../bills/data/bills.models';
import { nothingPlanned } from './hero';

/** Which part of `committed` a piece of the bar is; each has its own chart colour. */
export type BarPartKind =
  'bills' | 'envelopes' | 'debt' | 'goals' | 'investments' | 'overspent' | 'notInPlan';

/** One filled part of the month bar: a field of the summary, as the server sent it. */
export interface BarPart {
  readonly kind: BarPartKind;
  readonly key: MessageKey;
  readonly amount: string;
  /** The part as a share of the bar: a dimensionless ratio, 0 to 1. Geometry, never money. */
  readonly fraction: number;
  /** Spending past the plan (ADR-0064): drawn and worded as over. */
  readonly over: boolean;
}

/**
 * The month bar (`dashboard.md`, *The month bar*): the month's income as a track, filled by the
 * parts of `committed` the summary already sends, with the empty end as `left`.
 *
 * Every amount is the summary's own string. The only arithmetic is each part's length as a ratio
 * of the whole through `amountFraction`; nothing is added up, so the bar and the figures beside it
 * come from the same response and cannot disagree.
 */
export interface MonthBar {
  readonly parts: readonly BarPart[];
  /** `left` as a share of income; 0 when the month is over plan. */
  readonly left: number;
  /** Over plan: where income ends on a track as long as `committed`, 0 to 1. Else null. */
  readonly incomeMark: number | null;
  readonly over: boolean;
  /** Every part is wide enough for its label to sit under it on a wide screen. */
  readonly aligned: boolean;
}

/** A part narrower than this gets its label in the list under the bar instead of beneath it. */
const ALIGN_FLOOR = 0.07;

/**
 * The bar for a summary, or null when there is nothing to draw: nothing planned, nothing to measure
 * against, or a server older than ADR-0049 that sends no `committed` and none of its parts.
 */
export function monthBar(summary: PeriodSummary): MonthBar | null {
  const { committed, billsExcludingDebts, debtPayments } = summary;
  if (
    committed === undefined ||
    billsExcludingDebts === undefined ||
    debtPayments === undefined ||
    nothingPlanned(summary)
  ) {
    return null;
  }
  const over = isNegative(summary.left);
  const whole = over ? committed : summary.income;
  if (!isAmount(whole) || sameAmount(whole, '0') || isNegative(whole)) {
    return null;
  }
  const share = (amount: string) => clamp(amountFraction(amount, whole));
  const fields: [BarPartKind, MessageKey, string | undefined, boolean][] = [
    ['bills', 'home.bar.bills', billsExcludingDebts, false],
    ['envelopes', 'home.bar.envelopes', summary.envelopesAllocated, false],
    ['debt', 'home.bar.debtPayments', debtPayments, false],
    ['goals', 'home.bar.goals', summary.goalsSetAside, false],
    ['investments', 'home.bar.investments', summary.movedToInvestments, false],
    ['overspent', 'home.bar.overspent', summary.overPlan, true],
    ['notInPlan', 'home.bar.notInPlan', summary.notInPlan, true],
  ];
  const parts: BarPart[] = [];
  for (const [kind, key, amount, past] of fields) {
    if (
      amount !== undefined &&
      isAmount(amount) &&
      !isNegative(amount) &&
      !sameAmount(amount, '0')
    ) {
      parts.push({ kind, key, amount, fraction: share(amount), over: past });
    }
  }
  const left = over ? 0 : share(summary.left);
  return {
    parts,
    left,
    incomeMark: over ? clamp(amountFraction(summary.income, committed)) : null,
    over,
    aligned: parts.every((part) => part.fraction >= ALIGN_FLOOR),
  };
}

function clamp(value: number | null): number {
  return Math.min(1, Math.max(0, value ?? 0));
}
