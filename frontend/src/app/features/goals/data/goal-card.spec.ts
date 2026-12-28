import { describe, expect, it } from 'vitest';
import { goalChip, goalLines, goalMeta } from './goal-card';
import { Goal } from './goal.models';

const format = {
  money: (amount: string, currency: string) => `${currency} ${amount}`,
  month: (period: string) => `month ${period}`,
};

const JAPAN: Goal = {
  id: 'gol-0001',
  name: 'Japan',
  currency: 'USD',
  targetAmount: '3500.0000',
  targetMonth: '2027-11',
  startingAmount: '0.0000',
  saved: '890.0000',
  remaining: '2610.0000',
  reached: false,
  overdue: false,
  accountId: 'acc-1',
  thisPeriod: { period: '2026-08', planned: '175.0000', recorded: '0', stillToCome: '175.0000' },
  monthlyContribution: '175.0000',
  projection: {
    projectedMonth: '2027-10',
    projectedReason: null,
    requiredMonthly: '174.00',
    requiredReason: null,
  },
  archived: false,
  createdAt: '2026-01-05T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 1,
};

function goal(overrides: Partial<Goal>): Goal {
  return { ...JAPAN, ...overrides };
}

function projected(projectedMonth: string | null, extra: Partial<Goal['projection']> = {}) {
  return { projection: { ...JAPAN.projection, projectedMonth, ...extra } };
}

describe('goalChip, by comparing two months only', () => {
  it('is On track when the projected month is before the target month', () => {
    expect(goalChip(JAPAN)).toEqual({ said: { key: 'goals.chip.onTrack' }, tone: 'positive' });
  });

  it('is On track when the projected month is the target month', () => {
    expect(goalChip(goal(projected('2027-11')))?.said.key).toBe('goals.chip.onTrack');
  });

  it('is Behind by 1 month, in its own words', () => {
    expect(goalChip(goal(projected('2027-12')))).toEqual({
      said: { key: 'goals.chip.behindOne' },
      tone: 'warning',
    });
  });

  it('counts the months behind across a year end', () => {
    expect(goalChip(goal(projected('2028-03')))).toEqual({
      said: { key: 'goals.chip.behind', params: { count: 4 } },
      tone: 'warning',
    });
  });

  it('is Overdue when the server says so, before any comparison', () => {
    expect(goalChip(goal({ overdue: true, ...projected('2026-12') }))).toEqual({
      said: { key: 'goals.overdueTag' },
      tone: 'negative',
    });
  });

  it('is Reached when reached, archived or not', () => {
    expect(goalChip(goal({ reached: true }))?.said.key).toBe('goals.reachedTag');
    expect(goalChip(goal({ reached: true, archived: true }))?.said.key).toBe('goals.reachedTag');
  });

  it('has no chip without a target month, without a projection, or once archived unreached', () => {
    expect(goalChip(goal({ targetMonth: null }))).toBeNull();
    expect(goalChip(goal(projected(null, { projectedReason: 'no-contribution' })))).toBeNull();
    expect(goalChip(goal({ archived: true }))).toBeNull();
  });
});

describe('goalLines, one fact a line', () => {
  it('says what a month gets you there, then what is being set aside', () => {
    expect(goalLines(JAPAN, format)).toEqual([
      { key: 'goals.card.required', params: { amount: 'USD 174.00' } },
      { key: 'goals.card.settingAside', params: { amount: 'USD 175.0000' } },
    ]);
  });

  it('leaves out the setting-aside line when nothing is set aside each month', () => {
    expect(goalLines(goal({ monthlyContribution: '0.0000' }), format)).toEqual([
      { key: 'goals.card.required', params: { amount: 'USD 174.00' } },
    ]);
  });

  it('with no target month, says about when at the monthly amount', () => {
    const fund = goal({
      targetMonth: null,
      monthlyContribution: '135.0000',
      ...projected('2028-06', { requiredMonthly: null, requiredReason: 'no-target-month' }),
    });
    expect(goalLines(fund, format)).toEqual([
      { key: 'goals.card.about', params: { amount: 'USD 135.0000', month: 'month 2028-06' } },
    ]);
  });

  it('when overdue, says about when it gets there at the monthly amount', () => {
    const late = goal({
      overdue: true,
      ...projected('2026-12', { requiredMonthly: null, requiredReason: 'target-month-passed' }),
    });
    expect(goalLines(late, format)[0]?.key).toBe('goals.card.about');
  });

  it('says the reason when there is no projected month, never a blank', () => {
    const stalled = goal({
      targetMonth: null,
      monthlyContribution: '0.0000',
      ...projected(null, {
        projectedReason: 'no-contribution',
        requiredMonthly: null,
        requiredReason: 'no-target-month',
      }),
    });
    expect(goalLines(stalled, format)).toEqual([
      { key: 'goals.reason.noContribution', params: { monthly: 'USD 0.0000' } },
    ]);
  });

  it('says You made it once reached', () => {
    expect(goalLines(goal({ reached: true }), format)).toEqual([{ key: 'goals.card.madeIt' }]);
  });
});

describe('goalMeta', () => {
  it('names the target month and the account it is kept in', () => {
    expect(goalMeta(JAPAN, 'Everyday Checking', format)).toEqual({
      key: 'goals.card.metaKept',
      params: { month: 'month 2027-11', account: 'Everyday Checking' },
    });
  });

  it('says when it is kept in no account, with and without a date', () => {
    expect(goalMeta(goal({ accountId: null }), null, format)).toEqual({
      key: 'goals.card.metaNotKept',
      params: { month: 'month 2027-11' },
    });
    expect(goalMeta(goal({ accountId: null, targetMonth: null }), null, format)).toEqual({
      key: 'goals.card.metaNoDateNotKept',
    });
  });

  it('says No date beside the account', () => {
    expect(goalMeta(goal({ targetMonth: null }), 'Savings', format)).toEqual({
      key: 'goals.card.metaNoDateKept',
      params: { account: 'Savings' },
    });
  });

  it('never claims "not kept in an account" for an account it cannot name', () => {
    expect(goalMeta(JAPAN, null, format).key).toBe('goals.card.metaTarget');
    expect(goalMeta(goal({ targetMonth: null }), null, format).key).toBe('goals.card.metaNoDate');
  });
});
