import { Rule, buildRuleRequest, moved, trimAmount } from './rules.models';

const RULE: Rule = {
  id: 'r1',
  position: 0,
  matchKind: 'CONTAINS',
  matchText: 'kroger',
  payeeId: null,
  accountId: null,
  accountName: null,
  amountMin: null,
  amountMax: null,
  categoryId: 'c1',
  categoryName: 'Groceries',
  categoryArchived: false,
  renameTo: null,
  lastRun: null,
  version: 0,
};

describe('buildRuleRequest', () => {
  it('trims, and leaves every blank field out so the server reads it as none', () => {
    expect(
      buildRuleRequest({
        matchKind: 'STARTS_WITH',
        matchText: '  SQ *BLUE  ',
        accountId: '',
        amountMin: ' ',
        amountMax: '20',
        categoryId: '',
        renameTo: ' Blue Bottle ',
      }),
    ).toEqual({
      matchKind: 'STARTS_WITH',
      matchText: 'SQ *BLUE',
      amountMax: '20',
      renameTo: 'Blue Bottle',
    });
  });

  it('keeps amounts as the strings typed, never numbers', () => {
    const request = buildRuleRequest({
      matchKind: 'EXACT',
      matchText: 'x',
      accountId: 'a1',
      amountMin: '0.10',
      amountMax: '',
      categoryId: 'c1',
      renameTo: '',
    });

    expect(request.amountMin).toBe('0.10');
    expect(request.accountId).toBe('a1');
  });
});

describe('moved', () => {
  const three = [RULE, { ...RULE, id: 'r2' }, { ...RULE, id: 'r3' }];

  it('swaps a rule with its neighbour', () => {
    expect(moved(three, 1, -1)).toEqual(['r2', 'r1', 'r3']);
    expect(moved(three, 1, 1)).toEqual(['r1', 'r3', 'r2']);
  });

  it('leaves the order alone at either end', () => {
    expect(moved(three, 0, -1)).toEqual(['r1', 'r2', 'r3']);
    expect(moved(three, 2, 1)).toEqual(['r1', 'r2', 'r3']);
  });
});

describe('trimAmount', () => {
  it('drops the scale the API sends without parsing', () => {
    expect(trimAmount('20.0000')).toBe('20');
    expect(trimAmount('12.5000')).toBe('12.5');
    expect(trimAmount(null)).toBe('');
  });
});
