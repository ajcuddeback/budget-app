import { describe, expect, it } from 'vitest';
import { NOTHING_PLANNED, OVER_PLAN, SUMMARY, WITH_PARTS } from '../testing/home-fixtures';
import { monthBar } from './month-bar';

/** The month bar (`dashboard.md`, *The month bar*): parts as ratios, nothing summed. */
describe('monthBar', () => {
  it('fills the income with each part the summary sends, and leaves what is left empty', () => {
    const bar = monthBar(WITH_PARTS)!;

    expect(bar.over).toBe(false);
    expect(bar.incomeMark).toBeNull();
    expect(bar.parts.map((part) => part.kind)).toEqual(['bills', 'envelopes', 'debt', 'goals']);
    expect(bar.parts.map((part) => [part.key, part.amount])).toEqual([
      ['home.bar.bills', '900.0000'],
      ['home.bar.envelopes', '750.0000'],
      ['home.bar.debtPayments', '603.0000'],
      ['home.bar.goals', '110.0000'],
    ]);
    expect(bar.parts[0].fraction).toBeCloseTo(900 / 3200, 6);
    expect(bar.left).toBeCloseTo(837 / 3200, 6);
  });

  it('labels under each part only when every part is wide enough', () => {
    expect(monthBar(WITH_PARTS)!.aligned).toBe(false);
    expect(monthBar({ ...WITH_PARTS, goalsSetAside: '400.0000' })!.aligned).toBe(true);
  });

  it('over plan, measures against committed and marks where income ends', () => {
    const bar = monthBar(OVER_PLAN)!;

    expect(bar.over).toBe(true);
    expect(bar.left).toBe(0);
    expect(bar.incomeMark).toBeCloseTo(3200 / 3380, 5);
    const over = bar.parts.filter((part) => part.over);
    expect(over.map((part) => [part.key, part.amount])).toEqual([
      ['home.bar.overspent', '900.0000'],
      ['home.bar.notInPlan', '117.0000'],
    ]);
    expect(over[0].fraction).toBeCloseTo(900 / 3380, 5);
  });

  it('draws money moved to investments as a part of its own', () => {
    const bar = monthBar({ ...WITH_PARTS, movedToInvestments: '50.0000', left: '787.0000' })!;

    expect(bar.parts.map((part) => part.key)).toContain('home.bar.investments');
  });

  it('draws nothing for an older server, nothing planned, or no income to measure against', () => {
    expect(monthBar(SUMMARY)).toBeNull();
    expect(
      monthBar({ ...NOTHING_PLANNED, committed: '0', billsExcludingDebts: '0', debtPayments: '0' }),
    ).toBeNull();
    expect(monthBar({ ...WITH_PARTS, income: '0.0000', left: '0.0000' })).toBeNull();
  });

  it('never lets a part run past the track', () => {
    const bar = monthBar({ ...WITH_PARTS, billsExcludingDebts: '9000.0000' })!;

    expect(bar.parts[0].fraction).toBe(1);
  });
});
