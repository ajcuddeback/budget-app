import { describe, expect, it } from 'vitest';
import { debtBoxTicked } from './debt-box';

describe('debtBoxTicked', () => {
  it('ticks the box for a bill that pays a debt', () => {
    expect(debtBoxTicked(true, null)).toBe(true);
    expect(debtBoxTicked(true, undefined)).toBe(true);
  });

  it('leaves it unticked when a payment is already logged that month', () => {
    expect(debtBoxTicked(true, { amount: { amount: '1800.0000', currency: 'USD' } })).toBe(false);
  });

  it('never ticks a box that is not offered', () => {
    expect(debtBoxTicked(false, null)).toBe(false);
  });
});
