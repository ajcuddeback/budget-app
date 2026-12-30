import { describe, expect, it } from 'vitest';
import {
  debtBoxDebt,
  debtBoxTicked,
  debtPaysCard,
  knownOnTheLoan,
  mayBeOnTheLoan,
} from './debt-box';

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

  it('starts as with nothing logged when the payment only may be this one (0.8.3)', () => {
    const mayBe = { amount: '300.0000', date: '2026-12-24', mayBe: true };
    expect(debtBoxTicked(true, mayBe)).toBe(true);
    expect(debtBoxTicked(false, mayBe)).toBe(false);
  });
});

describe('mayBeOnTheLoan and knownOnTheLoan (0.8.3)', () => {
  const known = { amount: '300.0000', date: '2026-12-24' };
  const mayBe = { ...known, mayBe: true };

  it('tells a payment that may be this one from one known to be on the loan', () => {
    expect(mayBeOnTheLoan(mayBe)).toBe(true);
    expect(mayBeOnTheLoan(known)).toBe(false);
    expect(mayBeOnTheLoan(null)).toBe(false);
    expect(knownOnTheLoan(known)).toBe(known);
    expect(knownOnTheLoan(mayBe)).toBeNull();
    expect(knownOnTheLoan(undefined)).toBeNull();
  });
});

describe('debtBoxDebt (#176, L6)', () => {
  it('offers the box where the server says it applies', () => {
    expect(debtBoxDebt({ debtName: 'Mortgage', debtPrompt: true })).toBe('Mortgage');
  });

  it('offers none where the server says it does not, as for a debt held at a card', () => {
    expect(debtBoxDebt({ debtName: 'Citi', debtPrompt: false })).toBeNull();
  });

  it('reads the debt alone from a server a release behind', () => {
    expect(debtBoxDebt({ debtName: 'Mortgage' })).toBe('Mortgage');
    expect(debtBoxDebt({ debtName: null })).toBeNull();
  });
});

describe('debtPaysCard (#176, G3)', () => {
  const accounts = [
    { id: 'acc-1', name: 'Everyday Checking', type: 'CHECKING' },
    { id: 'acc-3', name: 'Travel Card', type: 'CREDIT_CARD' },
  ];

  it('names the card a debt is held at', () => {
    const debts = [{ id: 'deb-1', accountId: 'acc-3' }];
    expect(debtPaysCard({ debtId: 'deb-1' }, debts, accounts)).toEqual({
      id: 'acc-3',
      name: 'Travel Card',
    });
  });

  it('names the card the plan reads its balance from', () => {
    const debts = [{ id: 'deb-1', accountId: 'acc-3', balanceFromAccount: true }];
    expect(debtPaysCard({ debtId: 'deb-1' }, debts, accounts)?.name).toBe('Travel Card');
  });

  it('is null for a loan, a debt held at no account, or no debt at all', () => {
    expect(
      debtPaysCard({ debtId: 'deb-1' }, [{ id: 'deb-1', accountId: 'acc-1' }], accounts),
    ).toBeNull();
    expect(
      debtPaysCard({ debtId: 'deb-1' }, [{ id: 'deb-1', accountId: null }], accounts),
    ).toBeNull();
    expect(debtPaysCard({ debtId: null }, [], accounts)).toBeNull();
  });

  it('is null for a debt or card the page cannot see', () => {
    expect(debtPaysCard({ debtId: 'deb-9' }, [], accounts)).toBeNull();
    expect(
      debtPaysCard({ debtId: 'deb-1' }, [{ id: 'deb-1', accountId: 'acc-9' }], accounts),
    ).toBeNull();
  });
});
