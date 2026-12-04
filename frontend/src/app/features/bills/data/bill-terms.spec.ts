import { describe, expect, it } from 'vitest';
import { ENGLISH, MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TermsWords } from '../../../shared/terms-history';
import { BillFormValue, buildBillPatch, newScheduleForm } from './bill-patch';
import { billChanges, billPatchChangesAmount, billTermsHistory } from './bill-terms';
import { Bill, BillTermsRow } from './bills.models';

/** English, with the placeholders filled in, so a test reads what the household would. */
const words: TermsWords = {
  t: (key: MessageKey, params: MessageParams = {}) =>
    ENGLISH[key].replace(/\{(\w+)\}/g, (_, name: string) => String(params[name] ?? '')),
  formatMoney: (amount, currency) => `${currency} ${Number(amount).toFixed(2)}`,
  formatDate: (iso) => `d:${iso}`,
  formatMonth: (period) => `m:${period}`,
  formatRate: (rate) => String(rate),
};

const row = (over: Partial<BillTermsRow> = {}): BillTermsRow => ({
  id: 't0',
  effectiveFrom: null,
  expectedAmount: '45.0000',
  currency: 'USD',
  amountVaries: false,
  tolerance: null,
  ...over,
});

describe('billTermsHistory', () => {
  it('lists newest first, the first row as "From the start"', () => {
    const rows = billTermsHistory(
      [
        row(),
        row({ id: 't1', effectiveFrom: '2027-01-01', expectedAmount: '48.0000' }),
        row({ id: 't2', effectiveFrom: '2028-01-01', expectedAmount: '50.0000' }),
      ],
      words,
    );

    expect(rows.map((r) => r.from)).toEqual([
      'From d:2028-01-01',
      'From d:2027-01-01',
      'From the start',
    ]);
    expect(rows[1].changes).toEqual(['USD 45.00 → USD 48.00']);
    expect(rows[0].changes).toEqual(['USD 48.00 → USD 50.00']);
    expect(rows[2].changes).toEqual(['USD 45.00']);
  });

  it('never lets the first row be removed, and lets every dated one be', () => {
    const rows = billTermsHistory(
      [row(), row({ id: 't1', effectiveFrom: '2027-01-01', expectedAmount: '48.0000' })],
      words,
    );
    expect(rows.map((r) => r.removable)).toEqual([true, false]);
  });

  it('is empty for no rows', () => {
    expect(billTermsHistory([], words)).toEqual([]);
  });
});

describe('billChanges', () => {
  it('says nothing when only the scale of the figure differs', () => {
    expect(
      billChanges(row({ expectedAmount: '45' }), row({ expectedAmount: '45.0000' }), words),
    ).toEqual([]);
  });

  it('says a bill began to vary, stopped varying, or varies by another figure', () => {
    const fixed = row();
    const varies = row({ amountVaries: true, tolerance: '5.0000' });
    expect(billChanges(fixed, varies, words)).toEqual(['varies by USD 5.00']);
    expect(billChanges(varies, fixed, words)).toEqual(['no longer varies']);
    expect(billChanges(varies, row({ amountVaries: true, tolerance: '8.0000' }), words)).toEqual([
      'varies by USD 5.00 → USD 8.00',
    ]);
  });

  it('tells an amount and a tolerance changing together as two items', () => {
    const before = row({ amountVaries: true, tolerance: '5.0000' });
    const after = row({ expectedAmount: '60.0000', amountVaries: true, tolerance: '9.0000' });
    expect(billChanges(before, after, words)).toEqual([
      'USD 45.00 → USD 60.00',
      'varies by USD 5.00 → USD 9.00',
    ]);
  });
});

describe('"From when?" in the bill patch', () => {
  const bill = {
    id: 'b1',
    name: 'Phone',
    categoryId: null,
    expectedAmount: '45.0000',
    schedule: { kind: 'MONTHLY', dayOfMonth: 1, month: null, dayOfWeek: null, anchorDate: null },
    amountVaries: false,
    tolerance: null,
    startDate: null,
    paidFromAccountId: null,
    version: 4,
  } as unknown as Bill;

  const form = (over: Partial<BillFormValue> = {}): BillFormValue => ({
    name: 'Phone',
    expectedAmount: '45',
    categoryId: '',
    amountVaries: false,
    tolerance: '',
    schedule: { ...newScheduleForm(), dayOfMonth: '1' },
    startDate: '',
    paidFromAccountId: '',
    effectiveFrom: '2027-01-01',
    ...over,
  });

  it('sends the date with a changed amount', () => {
    expect(buildBillPatch(bill, form({ expectedAmount: '48' }))).toEqual({
      version: 4,
      expectedAmount: '48',
      effectiveFrom: '2027-01-01',
    });
  });

  it('sends the date with a changed tolerance, and with the flag turned on', () => {
    const patch = buildBillPatch(bill, form({ amountVaries: true, tolerance: '5' }));
    expect(patch).toMatchObject({
      amountVaries: true,
      tolerance: '5',
      effectiveFrom: '2027-01-01',
    });
  });

  it('never sends a date with nothing to date: the server answers 400', () => {
    expect(buildBillPatch(bill, form({ name: 'Mobile' }))).toEqual({ version: 4, name: 'Mobile' });
    expect(buildBillPatch(bill, form())).toEqual({ version: 4 });
  });

  it('sends no date when none was chosen, which the server reads as today', () => {
    expect(buildBillPatch(bill, form({ expectedAmount: '48', effectiveFrom: '' }))).toEqual({
      version: 4,
      expectedAmount: '48',
    });
  });

  it('knows which fields a bill dates', () => {
    expect(billPatchChangesAmount({ expectedAmount: '1' })).toBe(true);
    expect(billPatchChangesAmount({ amountVaries: false })).toBe(true);
    expect(billPatchChangesAmount({ tolerance: '1' })).toBe(true);
    expect(billPatchChangesAmount({})).toBe(false);
  });
});
