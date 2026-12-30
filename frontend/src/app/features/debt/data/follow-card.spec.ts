import { describe, expect, it } from 'vitest';
import { Account } from '../../accounts/data/account.models';
import { Debt } from './debt.models';
import { canFollowACard, followCandidates, handKeptLike, suggestedCard } from './follow-card';

/** The owner's case: a bank card owing 10,563.55 and a debt typed in by hand at 10,495.27. */
const HAND: Debt = {
  id: 'deb-hand',
  name: 'City Home Credit Card',
  kind: 'CREDIT_CARD',
  type: 'CREDIT_CARD',
  servicer: null,
  currency: 'USD',
  balance: '10495.2700',
  balanceSource: 'CONFIRMED',
  balanceAsOf: '2026-12-01',
  estimatedMonths: 0,
  balanceStale: false,
  anchorBalance: '10495.2700',
  anchorDate: '2026-12-01',
  apr: '34.990',
  aprSource: 'ENTERED',
  aprDerivable: true,
  minimumPayment: '216.0800',
  originalBalance: null,
  paidOffSoFar: null,
  progressPercent: null,
  payment: null,
  paymentSource: 'FROM_PLAN',
  monthsLeft: null,
  payoffMonth: null,
  horizonSource: 'SOLVED',
  totalInterestLeft: null,
  projectionReason: null,
  rung: 1,
  planMinimum: null,
  planExtra: null,
  accountId: null,
  balanceFromAccount: false,
  billId: null,
  customOrder: null,
  archived: false,
  paidOffAt: null,
  paymentCount: 0,
  version: 3,
};

function card(over: Partial<Account>): Account {
  return {
    id: 'acc-city',
    name: 'CITY HOME Credit Card',
    lastFour: '2136',
    type: 'CREDIT_CARD',
    currency: 'USD',
    openingBalance: '0.0000',
    balance: '-10563.5500',
    archived: false,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    version: 0,
    ...over,
  };
}

const CITY = card({});
const OTHER = card({ id: 'acc-other', name: 'Travel Rewards', lastFour: '9001' });

describe('Follow the linked card', () => {
  it('is for a hand-kept card debt in the plan, never a loan, a card-backed or an archived one', () => {
    expect(canFollowACard(HAND)).toBe(true);
    expect(canFollowACard({ ...HAND, type: 'LINE_OF_CREDIT' })).toBe(true);
    expect(canFollowACard({ ...HAND, kind: 'INSTALLMENT', type: 'CAR_LOAN' })).toBe(false);
    expect(canFollowACard({ ...HAND, balanceFromAccount: true, accountId: 'acc-city' })).toBe(
      false,
    );
    expect(canFollowACard({ ...HAND, archived: true })).toBe(false);
    expect(canFollowACard({ ...HAND, paidOffAt: '2026-11-01T00:00:00Z' })).toBe(false);
  });

  it('offers open cards in its currency that no other debt already tracks', () => {
    const checking = card({ id: 'acc-chk', type: 'CHECKING' });
    const closed = card({ id: 'acc-closed', archived: true });
    const euro = card({ id: 'acc-eur', currency: 'EUR' });
    const inPlan = card({ id: 'acc-plan' });
    const heldByAnother = card({ id: 'acc-held' });
    const debts: Debt[] = [
      HAND,
      // A card-backed debt archived still holds its card: the server's link is unique either way.
      { ...HAND, id: 'deb-plan', balanceFromAccount: true, accountId: 'acc-plan', archived: true },
      { ...HAND, id: 'deb-held', accountId: 'acc-held' },
    ];

    const offered = followCandidates(
      HAND,
      [CITY, OTHER, checking, closed, euro, inPlan, heldByAnother],
      debts,
    );

    expect(offered.map((one) => one.id)).toEqual(['acc-city', 'acc-other']);
  });

  it('keeps the card this debt is itself held at, and suggests it', () => {
    const held = { ...HAND, accountId: 'acc-other' };

    const offered = followCandidates(held, [CITY, OTHER], [held]);

    expect(offered.map((one) => one.id)).toEqual(['acc-city', 'acc-other']);
    expect(suggestedCard(held, offered)?.id).toBe('acc-other');
  });

  it('suggests the one card with the same name, ignoring case and the words credit and card', () => {
    expect(suggestedCard(HAND, [OTHER, CITY])?.id).toBe('acc-city');
    expect(suggestedCard({ ...HAND, name: 'City home' }, [OTHER, CITY])?.id).toBe('acc-city');
    expect(suggestedCard({ ...HAND, name: 'Groceries' }, [OTHER, CITY])).toBeNull();
  });

  it('suggests by last four in the name, and suggests nothing when two cards look alike', () => {
    expect(suggestedCard({ ...HAND, name: 'Visa 9001' }, [CITY, OTHER])?.id).toBe('acc-other');
    expect(suggestedCard({ ...HAND, name: 'Visa 90012' }, [CITY, OTHER])).toBeNull();
    const twin = card({ id: 'acc-twin', lastFour: null });
    expect(suggestedCard(HAND, [CITY, twin])).toBeNull();
  });

  it('finds the hand-kept debt a card row offers to follow, once', () => {
    expect(handKeptLike(CITY, [CITY, OTHER], [HAND])?.id).toBe('deb-hand');
    expect(handKeptLike(OTHER, [CITY, OTHER], [HAND])).toBeNull();
    const followed: Debt = {
      ...HAND,
      id: 'deb-new',
      balanceFromAccount: true,
      accountId: 'acc-city',
    };
    expect(handKeptLike(CITY, [CITY], [HAND, followed]), 'the card has its own debt').toBeNull();
  });
});
