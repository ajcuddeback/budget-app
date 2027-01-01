import { describe, expect, it } from 'vitest';
import {
  NO_SIGNALS,
  RowSignals,
  dayTotalsByDate,
  dayWord,
  payeeCategoryIds,
  rowChip,
  signalsFrom,
  timelineDays,
} from './timeline';
import { Transaction } from './transaction.models';

const ROW: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Everyday Checking',
  date: '2026-08-20',
  amount: '-92.1500',
  currency: 'USD',
  payeeId: null,
  payeeName: 'Greenfield Market',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  note: null,
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-08-20T09:00:00Z',
  updatedAt: '2026-08-20T09:00:00Z',
  version: 0,
};

const FILED: Transaction = { ...ROW, categoryId: 'c1', categoryName: 'Groceries' };

function signals(extra: Partial<RowSignals>): RowSignals {
  return { ...NO_SIGNALS, ...extra };
}

describe('rowChip: one chip, the first rung that applies', () => {
  it('rung 1: a bill ask names the bill, and outranks everything below it', () => {
    const chip = rowChip(
      ROW,
      signals({ billAsks: new Map([['t1', 'Phone']]), waiting: new Set(['t1']) }),
    );
    expect(chip).toEqual({
      key: 'transactions.chip.isItBill',
      params: { name: 'Phone' },
      tone: 'accent',
      icon: 'sparkle',
    });
  });

  it('rung 1: a bill ask with several bills asks which', () => {
    expect(rowChip(ROW, signals({ billAsks: new Map([['t1', null]]) }))?.key).toBe(
      'transactions.chip.whichBill',
    );
  });

  it('rung 1: a bank "same one?" question, then a pair question', () => {
    expect(rowChip(FILED, signals({ sameOne: new Set(['t1']) }))?.key).toBe(
      'transactions.chip.alreadyTyped',
    );
    expect(rowChip(FILED, signals({ pairQuestions: new Set(['t1']) }))?.key).toBe(
      'transactions.chip.whichAccount',
    );
  });

  it("rung 2: a bank's card payment waiting for the card's side, ahead of needs a category", () => {
    expect(rowChip(ROW, signals({ waitingForCard: new Set(['t1']) }))).toMatchObject({
      key: 'bank.pairs.waitingCard',
      tone: 'warning',
    });
  });

  it('rung 2: waiting for the payment from the bank, ahead of needs a category', () => {
    expect(rowChip(ROW, signals({ waiting: new Set(['t1']) }))).toMatchObject({
      key: 'bank.pairs.waiting',
      tone: 'warning',
    });
  });

  it('rung 3: needs a category when unfiled, unsplit and not a transfer', () => {
    expect(rowChip(ROW, NO_SIGNALS)).toMatchObject({
      key: 'transactions.needsCategory',
      icon: 'tag',
    });
    expect(rowChip({ ...ROW, transfer: true, transferGroupId: 'g' }, NO_SIGNALS)).toBeNull();
    expect(rowChip({ ...ROW, balanceCorrection: true }, NO_SIGNALS)).toBeNull();
  });

  it('rung 4: what the row fulfils, positive for paid and received, brand for the rest', () => {
    const bill = rowChip(
      { ...FILED, bill: { billId: 'b', name: 'Cleaner', dueDate: '2026-08-20' }, envelope: null },
      NO_SIGNALS,
    );
    expect(bill).toMatchObject({ key: 'transactions.chip.paidBill', tone: 'positive' });
    const envelope = rowChip(
      {
        ...FILED,
        envelope: { envelopeId: 'e', entryId: 'x', name: 'Groceries', period: '2026-08' },
      },
      NO_SIGNALS,
    );
    expect(envelope).toMatchObject({ key: 'transactions.chip.envelope', tone: 'brand' });
    const income = rowChip(
      {
        ...FILED,
        amount: '3200.0000',
        income: { incomeSourceId: 'i', name: 'Salary', payDate: '2026-08-20' },
      },
      NO_SIGNALS,
    );
    expect(income).toMatchObject({ key: 'transactions.chip.received', tone: 'positive' });
    const goal = rowChip(
      { ...FILED, goal: { goalId: 'g', name: 'Japan', contributionId: 'c' } },
      NO_SIGNALS,
    );
    expect(goal).toMatchObject({ key: 'transactions.chip.setAside', tone: 'brand' });
  });

  it('names the bill, never a goal, for a set-aside into a bill’s savings (#212)', () => {
    const chip = rowChip(
      {
        ...FILED,
        transfer: true,
        savedFor: { billId: 'b9', name: 'Car insurance', setAsideId: 's1' },
      },
      NO_SIGNALS,
    );
    expect(chip).toMatchObject({
      key: 'transactions.chip.savedFor',
      params: { name: 'Car insurance' },
    });
  });

  it('rung 4: a split names two categories, then says how many more', () => {
    const line = (id: string, name: string) => ({
      id,
      categoryId: id,
      categoryName: name,
      categoryParentName: null,
      amount: '-1.0000',
    });
    const split = {
      ...ROW,
      splits: [line('1', 'Utilities'), line('2', 'Transport'), line('3', 'Pets')],
    };
    expect(rowChip(split, NO_SIGNALS)).toEqual({
      key: 'transactions.chip.splitMore',
      params: { names: 'Utilities, Transport', count: 1 },
      tone: 'brand',
      icon: 'split',
    });
  });

  it('rung 5: a filed row that fulfils nothing has no chip', () => {
    expect(rowChip(FILED, NO_SIGNALS)).toBeNull();
  });
});

describe('timelineDays', () => {
  const out = { ...ROW, id: 'o', amount: '-500.0000', transfer: true, transferGroupId: 'g1' };
  const into = {
    ...out,
    id: 'i',
    amount: '500.0000',
    accountId: 'a2',
    accountName: 'Emergency Fund',
  };

  it('groups rows by date in the order the server sent them', () => {
    const days = timelineDays(
      [ROW, { ...ROW, id: 't2' }, { ...ROW, id: 't3', date: '2026-08-19' }],
      true,
    );
    expect(days.map((day) => [day.date, day.items.length])).toEqual([
      ['2026-08-20', 2],
      ['2026-08-19', 1],
    ]);
  });

  it('collapses a transfer with both legs on the page into one item, out leg first', () => {
    const [day] = timelineDays([into, ROW, out], true);
    expect(day.items).toEqual([
      { kind: 'transfer', out, in: into },
      { kind: 'row', row: ROW },
    ]);
  });

  it('draws only days with rows, and a day whose rows net to zero still shows (owner decision)', () => {
    const refund = { ...ROW, id: 'r', date: '2026-08-17', amount: '92.1500' };
    const spent = { ...ROW, id: 's', date: '2026-08-17', amount: '-92.1500' };
    const days = timelineDays([ROW, spent, refund], true);
    // The 18th and 19th had nothing: no day is drawn for them.
    expect(days.map((day) => day.date)).toEqual(['2026-08-20', '2026-08-17']);
    expect(days[1].items).toHaveLength(2);
  });

  it('keeps the legs apart when filtered to one account, or when a partner is off the page', () => {
    expect(timelineDays([out, into], false)[0].items.map((item) => item.kind)).toEqual([
      'row',
      'row',
    ]);
    expect(timelineDays([out], true)[0].items).toEqual([{ kind: 'row', row: out }]);
  });
});

describe('dayWord', () => {
  it('says today and yesterday, and nothing for older days', () => {
    expect(dayWord('2026-08-20', '2026-08-20', '2026-08-19')).toBe('transactions.today');
    expect(dayWord('2026-08-19', '2026-08-20', '2026-08-19')).toBe('transactions.yesterday');
    expect(dayWord('2026-08-18', '2026-08-20', '2026-08-19')).toBeNull();
  });
});

describe('signalsFrom', () => {
  it('joins the Needs you reads by transaction id', () => {
    const row = {
      transactionId: 'p1',
      accountId: 'a',
      accountName: 'Visa',
      date: '2026-08-20',
      amount: '-5.0000',
      currency: 'USD',
      payeeName: null,
      note: null,
    };
    const joined = signalsFrom(
      {
        marked: [
          {
            id: 'm',
            transactionId: 'k1',
            billId: 'b',
            billName: 'Phone',
            dueDate: '',
            date: '',
            amount: '',
            accountName: '',
          },
        ],
        asks: [
          {
            id: 'x',
            reason: 'OUT_OF_RANGE',
            transactionId: 'b1',
            date: '',
            amount: '',
            payeeName: '',
            accountName: '',
            choices: [
              {
                billId: 'b',
                billName: 'Phone',
                dueDate: null,
                low: '',
                high: '',
                amountVaries: false,
              },
            ],
          },
        ],
        asksTotal: 1,
        currency: 'USD',
      },
      [
        {
          id: 'q',
          connectionId: '',
          linkId: '',
          accountId: '',
          accountName: '',
          date: '',
          amount: '',
          currency: '',
          payeeName: null,
          note: null,
          match: null,
          bankRowId: 's1',
          matchToken: '',
          createdAt: '',
        },
      ],
      {
        paired: [],
        questions: [{ row, candidates: [] }],
        waiting: [
          { row: { ...row, transactionId: 'w1' }, state: 'WAITING', askFrom: '2027-01-04' },
          { row: { ...row, transactionId: 'w2' }, state: 'ASK', askFrom: '' },
          {
            row: { ...row, transactionId: 'w3', amount: '-184.2000' },
            state: 'WAITING',
            askFrom: '2027-01-04',
            side: 'BANK',
          },
        ],
      },
    );
    expect(joined.billAsks.get('b1')).toBe('Phone');
    expect([...joined.sameOne]).toEqual(['s1']);
    expect([...joined.pairQuestions]).toEqual(['p1']);
    expect([...joined.waiting]).toEqual(['w1']);
    expect([...joined.waitingForCard]).toEqual(['w3']);
    expect([...joined.askFrom]).toEqual([['w1', '2027-01-04']]);
    expect([...joined.matched]).toEqual(['k1']);
  });
});

describe("dayTotalsByDate: the server's figure per day, never one worked out here", () => {
  it('keeps each day with a figure and drops a mixed-currency day', () => {
    const byDate = dayTotalsByDate([
      { date: '2026-08-20', total: '-92.1500', currency: 'USD' },
      { date: '2026-08-19', total: null, currency: null },
    ]);
    expect(byDate.get('2026-08-20')).toEqual({ total: '-92.1500', currency: 'USD' });
    expect(byDate.has('2026-08-19')).toBe(false);
  });

  it('is empty for an empty page', () => {
    expect(dayTotalsByDate([]).size).toBe(0);
  });
});

describe('payeeCategoryIds: what the payee was filed under before', () => {
  const MINE: Transaction = { ...FILED, id: 'mine', payeeId: 'p1', categoryId: 'c1' };
  const known = new Set(['c1', 'c2', 'c3', 'c4']);
  const at = (id: string, categoryId: string | null): Transaction => ({
    ...MINE,
    id,
    categoryId,
  });

  it('takes the newest two distinct categories of the other rows', () => {
    const history = [at('mine', 'c4'), at('a', 'c2'), at('b', 'c2'), at('c', null), at('d', 'c3')];
    expect(payeeCategoryIds(history, MINE, known)).toEqual(['c2', 'c3']);
  });

  it("never offers the row's own current category, nor the row itself", () => {
    const history = [at('mine', 'c4'), at('a', 'c1')];
    expect(payeeCategoryIds(history, MINE, known)).toEqual([]);
  });

  it('skips a category the picker does not offer (archived), without losing a place', () => {
    const history = [at('a', 'gone'), at('b', 'c2'), at('c', 'c3')];
    expect(payeeCategoryIds(history, MINE, known)).toEqual(['c2', 'c3']);
  });

  it("ignores another payee's rows, as an older server that skips payeeId would send", () => {
    const history = [{ ...at('a', 'c2'), payeeId: 'p2' }, at('b', 'c3')];
    expect(payeeCategoryIds(history, MINE, known)).toEqual(['c3']);
  });
});
