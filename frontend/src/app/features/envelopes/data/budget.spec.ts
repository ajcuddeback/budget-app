import { Bill, BillOccurrence, PeriodSummary } from '../../bills/data/bills.models';
import {
  daysToGo,
  furthestOver,
  repeatAll,
  stillFreeFigure,
  stillFreeSegments,
  unpaidBills,
} from './budget';
import { Envelope } from './envelope.models';

function envelope(name: string, remaining: string, extra: Partial<Envelope> = {}): Envelope {
  return {
    id: name.toLowerCase(),
    name,
    period: '2026-08',
    categoryId: null,
    categoryName: null,
    categoryParentName: null,
    amount: '30.0000',
    spent: '41.2000',
    remaining,
    currency: 'USD',
    entryCount: 1,
    empty: false,
    archived: false,
    createdAt: '2026-08-01T09:00:00Z',
    updatedAt: '2026-08-01T09:00:00Z',
    version: 1,
    ...extra,
  };
}

describe('furthestOver', () => {
  it('picks the envelope with the most negative remaining', () => {
    const picked = furthestOver([
      envelope('Groceries', '116.7000'),
      envelope('Eating Out', '-11.2000'),
      envelope('Fuel', '-40.0000'),
      envelope('Gifts', '-3.5000'),
    ]);
    expect(picked?.name).toBe('Fuel');
  });

  it('breaks a tie by name, so the same month always shows the same note', () => {
    expect(furthestOver([envelope('Pets', '-5.0000'), envelope('Coffee', '-5.00')])?.name).toBe(
      'Coffee',
    );
  });

  it('is null when nothing is over, and ignores an archived envelope', () => {
    expect(furthestOver([envelope('Groceries', '0.0000'), envelope('Fuel', '12.0000')])).toBeNull();
    expect(furthestOver([envelope('Old', '-90.0000', { archived: true })])).toBeNull();
  });
});

const SUMMARY: PeriodSummary = {
  period: '2026-08',
  income: '3640.0000',
  bills: '2301.1000',
  billsOutstanding: '608.0000',
  billsOverdue: '0.0000',
  envelopesAllocated: '700.0000',
  owed: '0.0000',
  debtCount: 0,
  debtMinimums: '0.0000',
  debtMinimumsNotInBills: '0.0000',
  goalsSetAside: '200.0000',
  goalsCounted: 1,
  debtPlanExtra: null,
  debtPlanExtraExceedsLeft: false,
  left: '25.9000',
  currency: 'USD',
  committed: '3614.1000',
  breakdown: {
    bills: { amount: '2301.1000', items: [], notCounted: [] },
    envelopes: { amount: '711.2000', items: [], notCounted: [] },
    debtPayments: { amount: '400.0000', items: [], notCounted: [] },
    goals: { amount: '200.0000', items: [], notCounted: [] },
    overPlan: { amount: '1.8000', items: [] },
    notInPlan: {
      amount: '0.0000',
      items: [],
      itemCount: 0,
      truncated: false,
      refunds: '0',
      goalWithdrawals: '0',
      notCounted: [],
    },
  },
};

describe('stillFreeSegments', () => {
  it('draws each non-zero term in order, then what is still free, as shares of income', () => {
    const segments = stillFreeSegments(SUMMARY);
    expect(segments.map((s) => s.tone)).toEqual([
      'bills',
      'envelopes',
      'debt',
      'goals',
      'over',
      'free',
    ]);
    expect(segments.map((s) => s.amount)).toEqual([
      '2301.1000',
      '711.2000',
      '400.0000',
      '200.0000',
      '1.8000',
      '25.9000',
    ]);
    expect(segments[0].share).toBeCloseTo(2301.1 / 3640, 5);
  });

  it('measures against what is committed, with no free segment, when the month is over plan', () => {
    const over = { ...SUMMARY, left: '-100.0000', committed: '3740.0000' };
    const segments = stillFreeSegments(over);
    expect(segments.some((s) => s.tone === 'free')).toBe(false);
    expect(segments[0].share).toBeCloseTo(2301.1 / 3740, 5);
  });

  it('draws no bar for a server that sends no breakdown', () => {
    expect(stillFreeSegments({ ...SUMMARY, breakdown: undefined })).toEqual([]);
  });

  it('says over plan with the magnitude, never a doubled sign', () => {
    expect(stillFreeFigure({ ...SUMMARY, left: '-12.5000' })).toEqual({
      over: true,
      shown: '12.5000',
    });
    expect(stillFreeFigure(SUMMARY)).toEqual({ over: false, shown: '25.9000' });
  });
});

describe('daysToGo', () => {
  it('counts today, and is null outside the month', () => {
    expect(daysToGo('2026-08', '2026-08-21')).toBe(11);
    expect(daysToGo('2026-02', '2026-02-28')).toBe(1);
    expect(daysToGo('2026-08', '2026-09-01')).toBeNull();
  });
});

function occurrence(dueDate: string, extra: Partial<BillOccurrence> = {}): BillOccurrence {
  return {
    billId: 'b',
    dueDate,
    expectedAmount: '50.0000',
    status: 'DUE',
    actualAmount: null,
    paidDate: null,
    transactionId: null,
    statusSource: 'MANUAL',
    recorded: false,
    overdue: false,
    surprising: false,
    version: null,
    ...extra,
  };
}

function bill(name: string, occurrences: BillOccurrence[], active = true): Bill {
  return {
    id: name,
    name,
    categoryId: null,
    categoryName: null,
    categoryParentName: null,
    expectedAmount: '50.0000',
    currency: 'USD',
    active,
    payeeName: name,
    accountId: 'a',
    accountName: 'Checking',
    accountLastFour: null,
    occurrences,
  } as unknown as Bill;
}

describe('unpaidBills', () => {
  it('lists unpaid occurrences overdue first, then by date, at most three', () => {
    const rows = unpaidBills([
      bill('Rent', [occurrence('2026-08-01', { status: 'PAID' })]),
      bill('Phone', [occurrence('2026-08-20')]),
      bill('Water', [occurrence('2026-08-10', { overdue: true })]),
      bill('Power', [occurrence('2026-08-15')]),
      bill('Gym', [occurrence('2026-08-25')]),
      bill('Old', [occurrence('2026-08-02')], false),
    ]);
    expect(rows.map((r) => r.name)).toEqual(['Water', 'Power', 'Phone']);
    expect(rows[0].overdue).toBe(true);
  });
});

describe('repeatAll', () => {
  it('repeats each in turn and says all were repeated', async () => {
    const asked: string[] = [];
    const result = await repeatAll([envelope('A', '0'), envelope('B', '0')], async (e) => {
      asked.push(e.name);
    });
    expect(asked).toEqual(['A', 'B']);
    expect(result).toEqual({ repeated: ['A', 'B'], failed: null });
  });

  it('stops at the first failure and says which were repeated', async () => {
    const asked: string[] = [];
    const refusal = new Error('409');
    const result = await repeatAll(
      [envelope('A', '0'), envelope('B', '0'), envelope('C', '0')],
      async (e) => {
        asked.push(e.name);
        if (e.name === 'B') {
          throw refusal;
        }
      },
    );
    expect(asked).toEqual(['A', 'B']);
    expect(result.repeated).toEqual(['A']);
    expect(result.failed).toEqual({ name: 'B', error: refusal });
  });
});
