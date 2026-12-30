import { describe, expect, it } from 'vitest';
import { isNegative, valueRuleKey } from './moves.models';
import { buildRuleRequest } from '../../rules/data/rules.models';
import { MOVE_PREFIX, movedTo } from '../../transactions/data/transaction-patch';

describe('money moved (#161)', () => {
  it('says which value rule applies', () => {
    expect(valueRuleKey('FROM_BANK')).toBe('moves.rule.FROM_BANK');
    expect(valueRuleKey('CASH_LINE')).toBe('moves.rule.CASH_LINE');
    expect(valueRuleKey('VALUE_ENTRY')).toBe('moves.rule.VALUE_ENTRY');
  });

  it('reads a negative figure from its text, never through a float', () => {
    expect(isNegative('-0.0001')).toBe(true);
    expect(isNegative(' 12.50')).toBe(false);
    expect(isNegative(null)).toBe(false);
  });

  it('tells an investment in the category field from a category', () => {
    expect(movedTo({ categoryId: MOVE_PREFIX + 'ast-1' })).toBe('ast-1');
    expect(movedTo({ categoryId: 'cat-1' })).toBeNull();
    expect(movedTo({ categoryId: '' })).toBeNull();
  });

  it('sends a rule that moves money as investmentId, never as a category', () => {
    const request = buildRuleRequest({
      matchKind: 'CONTAINS',
      matchText: 'riverbank',
      accountId: '',
      amountMin: '',
      amountMax: '',
      categoryId: 'move:ast-1',
      renameTo: '',
    });
    expect(request).toEqual({
      matchKind: 'CONTAINS',
      matchText: 'riverbank',
      investmentId: 'ast-1',
    });
  });
});
