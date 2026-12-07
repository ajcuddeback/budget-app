import { addAmounts, compareAmounts, subtractAmounts } from '../../../core/money';
import { PeriodSummary } from './bills.models';

/**
 * Whether spending past the plan, and not the plan itself, is why the month is short (ADR-0064).
 * True when `overPlan + notInPlan` is more than nothing and income still covers what was committed
 * without them. The sums only choose which note to show; no figure from them is displayed. Any
 * field missing, as from a server older than #108, is false and the usual note stays.
 */
export function overspendCausedShortfall(
  sums: Pick<PeriodSummary, 'income' | 'committed' | 'overPlan' | 'notInPlan'>,
): boolean {
  const { income, committed, overPlan, notInPlan } = sums;
  if (committed === undefined || overPlan === undefined || notInPlan === undefined) {
    return false;
  }
  const spentPast = addAmounts([overPlan, notInPlan]);
  if (spentPast === null || compareAmounts(spentPast, '0') !== 1) {
    return false;
  }
  const plan = subtractAmounts(committed, spentPast);
  const spare = plan === null ? null : subtractAmounts(income, plan);
  return spare !== null && (compareAmounts(spare, '0') ?? -1) >= 0;
}
