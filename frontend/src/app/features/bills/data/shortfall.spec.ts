import { describe, expect, it } from 'vitest';
import { overspendCausedShortfall } from './shortfall';

const base = { income: '3000.0000', committed: '3200.0000' };

describe('overspendCausedShortfall', () => {
  it('is true when the plan fit and the overspending broke it', () => {
    // Plan 2,900 of 3,000; 300 spent past it.
    expect(overspendCausedShortfall({ ...base, overPlan: '200.0000', notInPlan: '100.0000' })).toBe(
      true,
    );
  });

  it('is true when the plan used exactly all the income', () => {
    expect(overspendCausedShortfall({ ...base, overPlan: '0.0000', notInPlan: '200.0000' })).toBe(
      true,
    );
  });

  it('is false when the plan alone was already short', () => {
    expect(
      overspendCausedShortfall({
        income: '3000.0000',
        committed: '3500.0000',
        overPlan: '100.0000',
        notInPlan: '100.0000',
      }),
    ).toBe(false);
  });

  it('is false when nothing was spent past the plan', () => {
    expect(overspendCausedShortfall({ ...base, overPlan: '0.0000', notInPlan: '0.0000' })).toBe(
      false,
    );
  });

  it('is false from a server without the fields', () => {
    expect(overspendCausedShortfall(base)).toBe(false);
    expect(overspendCausedShortfall({ ...base, overPlan: '200.0000' })).toBe(false);
    expect(overspendCausedShortfall({ income: '3000.0000', overPlan: '1', notInPlan: '1' })).toBe(
      false,
    );
  });
});
