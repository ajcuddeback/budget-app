import { BillSuggestion, cadenceKey, draftFrom } from './bills.models';

const NETFLIX: BillSuggestion = {
  payeeId: 'p1',
  payeeName: 'NETFLIX.COM',
  accountId: 'a1',
  accountName: 'Checking',
  amount: '15.4900',
  amountVaries: false,
  tolerance: null,
  cadence: 'MONTHLY',
  occurrences: 3,
  lastDate: '2026-12-03',
  nextDate: '2027-01-03',
  categoryId: 'c9',
  schedule: { kind: 'MONTHLY', dayOfMonth: 3, month: null, dayOfWeek: null, anchorDate: null },
};

describe('draftFrom', () => {
  it('fills the bill form with the name, amount, schedule, category and account', () => {
    expect(draftFrom(NETFLIX)).toEqual({
      name: 'NETFLIX.COM',
      expectedAmount: '15.4900',
      amountVaries: false,
      tolerance: null,
      categoryId: 'c9',
      paidFromAccountId: 'a1',
      schedule: NETFLIX.schedule,
    });
  });

  it('cuts a long payee to the longest bill name', () => {
    expect(draftFrom({ ...NETFLIX, payeeName: 'x'.repeat(80) }).name).toHaveLength(60);
  });
});

describe('cadenceKey', () => {
  it('names every cadence', () => {
    expect(cadenceKey('FORTNIGHTLY')).toBe('bills.suggest.cadence.FORTNIGHTLY');
  });
});
