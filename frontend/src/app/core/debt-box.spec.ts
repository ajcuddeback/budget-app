import { describe, expect, it } from 'vitest';
import { debtBoxDebt, debtBoxTicked } from './debt-box';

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

describe('debtBoxDebt (#176, L6)', () => {
  it('offers the box where the server says it applies', () => {
    expect(debtBoxDebt({ debtName: 'Mortgage', debtPrompt: true })).toBe('Mortgage');
  });

  it('offers none where the server says it does not, as for a debt held at a card', () => {
    expect(debtBoxDebt({ debtName: 'Amex', debtPrompt: false })).toBeNull();
  });

  it('reads the debt alone from a server a release behind', () => {
    expect(debtBoxDebt({ debtName: 'Mortgage' })).toBe('Mortgage');
    expect(debtBoxDebt({ debtName: null })).toBeNull();
  });
});
