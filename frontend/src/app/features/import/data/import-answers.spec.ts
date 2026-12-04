import { describe, expect, it } from 'vitest';
import {
  CardChoice,
  activeCardRows,
  answersFor,
  cardPaymentsFor,
  choiceProblem,
  effectiveChoices,
  newOnesCount,
  splitSummary,
  suggestedChoice,
  unresolvedCount,
  validPartAmount,
} from './import-answers';
import { decisionsFor, rowsToImport, suspectedRows } from './import-data';
import { CardPaymentRow, ImportAttention, LikelyMatch, SameOne } from './import.models';

const match = (sameOffered = true): LikelyMatch => ({
  transactionId: 't1',
  date: '2026-11-03',
  payeeName: 'AMEX',
  amount: '-120.0000',
  adoptable: { date: true, payee: false },
  sameOffered,
});

const suspected = (row: number, likelyMatch?: LikelyMatch): ImportAttention => ({
  row,
  kind: 'SUSPECTED_DUPLICATE',
  date: '2026-11-04',
  amount: '-120.0000',
  payeeName: 'AMEX',
  code: null,
  column: null,
  text: null,
  resembles: null,
  ...(likelyMatch ? { likelyMatch } : {}),
});

const bankRow = (row: number, suggested: string | null, pairOn?: string): CardPaymentRow => ({
  row,
  date: '2026-11-03',
  amount: '-300.0000',
  payeeName: 'AMEX EPAYMENT',
  cardPayment: {
    side: 'BANK',
    suggested,
    why: suggested ? 'RULE' : null,
    pairWith: null,
    cards: [
      {
        accountId: 'amex',
        name: 'Amex',
        lastFour: '1234',
        pairWith: pairOn === 'amex' ? { transactionId: 'p', date: '2026-11-04' } : null,
      },
      { accountId: 'visa', name: 'Visa', lastFour: null, pairWith: null },
    ],
  },
});

describe('likely matches (#57)', () => {
  it('keeps a likely match out of the older include/leave-out flow', () => {
    const attention = [suspected(2, match()), suspected(3)];
    expect(suspectedRows(attention)).toEqual([3]);
    // Even with "include all", the likely match is never an override and never counted twice.
    expect(decisionsFor(attention, new Set([3]), false).overrides).toEqual([
      { row: 3, include: true },
    ]);
    expect(rowsToImport(5, attention, new Set([3]))).toBe(6);
  });

  it('answers every likely match explicitly, Skip by default', () => {
    const attention = [suspected(2, match()), suspected(4, match()), suspected(5)];
    const answers = new Map<number, SameOne>([[4, 'NEW']]);
    expect(answersFor(attention, answers)).toEqual([
      { row: 2, sameOne: 'SKIP' },
      { row: 4, sameOne: 'NEW' },
    ]);
    expect(newOnesCount(attention, answers)).toBe(1);
  });

  it('never sends Same one for a row the server did not offer it for', () => {
    const attention = [suspected(2, match(false))];
    expect(answersFor(attention, new Map([[2, 'SAME']]))).toEqual([{ row: 2, sameOne: 'SKIP' }]);
  });
});

describe('card questions (#65)', () => {
  it('pre-selects the suggested card, pairing when that card has its own row', () => {
    expect(suggestedChoice(bankRow(1, 'amex').cardPayment)).toEqual({
      kind: 'CARD',
      cardAccountId: 'amex',
      pair: false,
    });
    expect(suggestedChoice(bankRow(1, 'amex', 'amex').cardPayment)).toEqual({
      kind: 'CARD',
      cardAccountId: 'amex',
      pair: true,
    });
    expect(suggestedChoice(bankRow(1, null).cardPayment)).toBeUndefined();
  });

  it('lets the person override the suggestion and waits for rows with neither', () => {
    const rows = [bankRow(1, 'amex'), bankRow(2, null)];
    const choices = effectiveChoices(
      rows,
      new Map<number, CardChoice>([[1, { kind: 'NOT_CARD' }]]),
    );
    expect(choices.get(1)).toEqual({ kind: 'NOT_CARD' });
    expect(choices.has(2)).toBe(false);
    expect(unresolvedCount(rows, choices)).toBe(1);
  });

  it('asks nothing about a likely match that is not written as a new row', () => {
    const attention = [suspected(1, match())];
    const rows = [bankRow(1, 'amex')];
    expect(activeCardRows(rows, attention, new Map())).toEqual([]);
    expect(activeCardRows(rows, attention, new Map([[1, 'SAME']]))).toEqual([]);
    expect(activeCardRows(rows, attention, new Map([[1, 'NEW']]))).toHaveLength(1);
  });

  it('sends each kind in the shape the server takes', () => {
    const rows = [bankRow(1, null), bankRow(2, null), bankRow(3, null), bankRow(4, null)];
    const choices = new Map<number, CardChoice>([
      [1, { kind: 'CARD', cardAccountId: 'visa', pair: false }],
      [2, { kind: 'CARD', cardAccountId: 'amex', pair: true }],
      [
        3,
        {
          kind: 'SPLIT',
          parts: [
            { cardAccountId: 'amex', amount: ' 200 ' },
            { cardAccountId: 'visa', amount: '100.00' },
          ],
        },
      ],
      [4, { kind: 'NOT_CARD' }],
    ]);
    expect(cardPaymentsFor(rows, choices)).toEqual([
      { row: 1, kind: 'CARD', cardAccountId: 'visa' },
      { row: 2, kind: 'PAIR', cardAccountId: 'amex' },
      {
        row: 3,
        kind: 'SPLIT',
        parts: [
          { cardAccountId: 'amex', amount: '200' },
          { cardAccountId: 'visa', amount: '100.00' },
        ],
      },
      { row: 4, kind: 'NOT_CARD' },
    ]);
  });

  it('sends nothing for a card statement row answered No, and a bare PAIR for Yes', () => {
    const cardSide: CardPaymentRow = {
      ...bankRow(7, null),
      amount: '300.0000',
      cardPayment: {
        side: 'CARD',
        suggested: null,
        why: null,
        cards: [],
        pairWith: {
          transactionId: 'x',
          date: '2026-11-03',
          accountId: 'chk',
          accountName: 'Checking',
        },
      },
    };
    expect(choiceProblem(cardSide, undefined)).toBeNull();
    expect(cardPaymentsFor([cardSide], new Map())).toEqual([]);
    expect(cardPaymentsFor([cardSide], new Map([[7, { kind: 'PAIR' }]]))).toEqual([
      { row: 7, kind: 'PAIR' },
    ]);
  });
});

describe('the split', () => {
  const parts = (...amounts: string[]) =>
    amounts.map((amount, index) => ({ cardAccountId: `c${index}`, amount }));

  it('shows what is left, exactly, and is exact only when the parts add up', () => {
    expect(splitSummary('-300.0000', parts('100.10', '')).remaining).toBe('199.9000');
    expect(splitSummary('-300.0000', parts('100.10', '199.90'))).toEqual({
      remaining: '0.0000',
      exact: true,
    });
    // 0.1 + 0.2 style sums are exact on decimal strings.
    expect(splitSummary('0.3', parts('0.1', '0.2')).exact).toBe(true);
  });

  it('is over, and not exact, when the parts exceed the row', () => {
    const over = splitSummary('300', parts('200', '150'));
    expect(over.remaining).toBe('-50.0000');
    expect(over.exact).toBe(false);
  });

  it('needs two to five parts, each a different card and a valid amount', () => {
    expect(splitSummary('300', parts('300')).exact).toBe(false);
    expect(splitSummary('300', parts('50', '50', '50', '50', '50', '50')).exact).toBe(false);
    expect(
      splitSummary('300', [
        { cardAccountId: 'a', amount: '150' },
        { cardAccountId: 'a', amount: '150' },
      ]).exact,
    ).toBe(false);
    expect(splitSummary('300', parts('300', '0')).exact).toBe(false);
    expect(splitSummary('300', parts('abc', '300')).exact).toBe(false);
  });

  it('accepts what the server accepts for an amount', () => {
    expect(validPartAmount('12')).toBe(true);
    expect(validPartAmount('12.5000')).toBe(true);
    expect(validPartAmount('12.50001')).toBe(false);
    expect(validPartAmount('-1')).toBe(false);
    expect(validPartAmount('1,5')).toBe(false);
    expect(validPartAmount('0')).toBe(false);
  });

  it('holds the commit until a split adds up', () => {
    const row = bankRow(1, null);
    const bad: CardChoice = { kind: 'SPLIT', parts: parts('100', '100') };
    const good: CardChoice = { kind: 'SPLIT', parts: parts('100', '200') };
    expect(choiceProblem(row, bad)).toBe('split');
    expect(choiceProblem(row, good)).toBeNull();
    expect(choiceProblem(row, undefined)).toBe('unanswered');
  });
});
