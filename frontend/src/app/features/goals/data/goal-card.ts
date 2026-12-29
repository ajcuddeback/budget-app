import { compareAmounts } from '../../../core/money';
import { Goal, projectedReasonKey } from './goal.models';
import { Formatters, Said, monthsBetween } from './goal-patch';

/**
 * A goal card's words (`docs/features/goals.md`, *Redesign (A)*): the meta line, the status chip and
 * one or two lines of one fact each. Every figure is the server's. The chip is a comparison of two
 * months, which is date arithmetic; nothing here subtracts two amounts.
 */

export type GoalChipTone = 'positive' | 'warning' | 'negative';

export interface GoalChip {
  readonly said: Said;
  readonly tone: GoalChipTone;
}

/** *Target October 2026 · kept in Everyday Checking*, or the no-date and no-account variants. */
export function goalMeta(goal: Goal, accountName: string | null, format: Formatters): Said {
  const month = goal.targetMonth === null ? null : format.month(goal.targetMonth);
  const kept = goal.accountId !== null;
  if (month !== null) {
    if (!kept) {
      return { key: 'goals.card.metaNotKept', params: { month } };
    }
    return accountName === null
      ? { key: 'goals.card.metaTarget', params: { month } }
      : { key: 'goals.card.metaKept', params: { month, account: accountName } };
  }
  if (!kept) {
    return { key: 'goals.card.metaNoDateNotKept' };
  }
  return accountName === null
    ? { key: 'goals.card.metaNoDate' }
    : { key: 'goals.card.metaNoDateKept', params: { account: accountName } };
}

/**
 * *Reached*, *Overdue*, *On track* when the projected month is on or before the target month, and
 * *Behind by 4 months* when after. No chip without both months, and none on an archived goal that
 * was not reached.
 */
export function goalChip(goal: Goal): GoalChip | null {
  if (goal.reached) {
    return { said: { key: 'goals.reachedTag' }, tone: 'positive' };
  }
  if (goal.archived) {
    return null;
  }
  if (goal.overdue) {
    return { said: { key: 'goals.overdueTag' }, tone: 'negative' };
  }
  const late = monthsBetween(goal.targetMonth, goal.projection.projectedMonth);
  if (late === null) {
    return null;
  }
  if (late <= 0) {
    return { said: { key: 'goals.chip.onTrack' }, tone: 'positive' };
  }
  return late === 1
    ? { said: { key: 'goals.chip.behindOne' }, tone: 'warning' }
    : { said: { key: 'goals.chip.behind', params: { count: late } }, tone: 'warning' };
}

/**
 * *$174.00 a month gets you there.* and *You're setting aside $175.00.*; with no figure to aim
 * for, *At $135.00 a month, about June 2028.*; reached, *You made it.* A missing figure gets its
 * reason's sentence, never a blank.
 */
export function goalLines(goal: Goal, format: Formatters): readonly Said[] {
  if (goal.reached) {
    return [{ key: 'goals.card.madeIt' }];
  }
  const { projection } = goal;
  const monthly = format.money(goal.monthlyContribution, goal.currency);
  if (projection.requiredMonthly !== null && goal.targetMonth !== null) {
    const lines: Said[] = [
      {
        key: 'goals.card.required',
        params: { amount: format.money(projection.requiredMonthly, goal.currency) },
      },
    ];
    if (compareAmounts(goal.monthlyContribution, '0') === 1) {
      lines.push({ key: 'goals.card.settingAside', params: { amount: monthly } });
    }
    return lines;
  }
  if (projection.projectedMonth !== null) {
    return [
      {
        key: 'goals.card.about',
        params: { amount: monthly, month: format.month(projection.projectedMonth) },
      },
    ];
  }
  return projection.projectedReason === null
    ? []
    : [{ key: projectedReasonKey(projection.projectedReason), params: { monthly } }];
}
