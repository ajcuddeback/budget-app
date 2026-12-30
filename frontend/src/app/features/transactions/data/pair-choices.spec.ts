import { describe, expect, it } from 'vitest';
import { Transaction } from './transaction.models';
import { couldPair, pairChoices } from './pair-choices';

/** The overdraft that left Joint Savings, as the bank synced it. Values invented. */
const OUT: Transaction = {
  id: 'out',
  accountId: 'savings',
  accountName: 'Joint Savings',
  date: '2026-12-28',
  amount: '-612.4000',
  currency: 'USD',
  payeeId: null,
  payeeName: 'Overdraft to Joint Checking',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  note: null,
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-12-28T09:00:00Z',
  updatedAt: '2026-12-28T09:00:00Z',
  version: 1,
  synced: true,
};

const row = (over: Partial<Transaction>): Transaction => ({ ...OUT, ...over });

/** Its other half, the same day, in Joint Checking. */
const EXACT = row({
  id: 'exact',
  accountId: 'checking',
  accountName: 'Joint Checking',
  amount: '612.40',
  payeeName: 'From Joint Savings Account',
});
/** Equal and opposite, but nine days off. */
const FURTHER = row({ ...EXACT, id: 'further', date: '2026-12-19' });
/** Newer rows the ledger lists first. */
const COFFEE_REFUND = row({
  id: 'refund',
  accountId: 'checking',
  date: '2026-12-29',
  amount: '4.20',
  payeeName: 'Corner Cafe refund',
});
const CARD_SPEND = row({
  id: 'card',
  accountId: 'card',
  accountName: 'Northbank Card',
  date: '2026-12-29',
  amount: '-14.72',
});
const LEG = row({ ...EXACT, id: 'leg', transfer: true, transferGroupId: 'g1' });
const CORRECTION = row({ ...EXACT, id: 'fix', balanceCorrection: true });
const SAME_ACCOUNT = row({ id: 'same', amount: '612.4000' });
const TYPED = row({ ...EXACT, id: 'typed', synced: false });

/** The ledger's own order: newest first. */
const PAGE = [COFFEE_REFUND, CARD_SPEND, EXACT, LEG, CORRECTION, SAME_ACCOUNT, TYPED, FURTHER];

describe('the hand pairing list (rule 12, amended 2026-12-30)', () => {
  it('lists only rows the pair would take: another account, the other way, not a leg or a correction', () => {
    const ids = pairChoices(OUT, PAGE).map((choice) => choice.row.id);

    expect(ids).not.toContain('card');
    expect(ids).not.toContain('leg');
    expect(ids).not.toContain('fix');
    expect(ids).not.toContain('same');
    expect(ids).not.toContain('out');
    expect(couldPair(OUT, CARD_SPEND)).toBe(false);
  });

  it('puts the exact other half first, nearest date first, tagged, then the rest in ledger order', () => {
    const choices = pairChoices(OUT, PAGE);

    expect(choices.map((choice) => choice.row.id)).toEqual(['exact', 'further', 'refund', 'typed']);
    expect(choices.map((choice) => choice.sameAmount)).toEqual([true, true, false, false]);
  });

  it('takes the server’s suggestions too, so a match off this page still leads', () => {
    const choices = pairChoices(OUT, [COFFEE_REFUND], [EXACT]);

    expect(choices.map((choice) => [choice.row.id, choice.sameAmount])).toEqual([
      ['exact', true],
      ['refund', false],
    ]);
  });

  it('never ranks for a typed or imported row: rule 12 keeps it manual', () => {
    const typedOut = row({ id: 'typed-out', synced: false });

    const choices = pairChoices(typedOut, PAGE, [EXACT]);

    expect(choices.every((choice) => !choice.sameAmount)).toBe(true);
    expect(choices.map((choice) => choice.row.id)).toEqual(['refund', 'exact', 'typed', 'further']);
  });

  it('keeps a row in another currency listed, unranked: a transfer may cross currencies', () => {
    const euros = row({ ...EXACT, id: 'eur', currency: 'EUR' });

    const choices = pairChoices(OUT, [euros]);

    expect(choices).toEqual([{ row: euros, sameAmount: false }]);
  });
});
