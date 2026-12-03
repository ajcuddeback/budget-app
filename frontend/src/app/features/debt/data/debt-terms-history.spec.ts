import { describe, expect, it } from 'vitest';
import { ENGLISH, MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TermsWords } from '../../../shared/terms-history';
import { DebtTermsRow } from './debt-history.models';
import { DebtFormValue, buildDebtPatch, debtFormFrom } from './debt-patch';
import { debtChanges, debtPatchChangesTerms, debtTermsHistory } from './debt-terms-history';
import { Debt } from './debt.models';

const words: TermsWords = {
  t: (key: MessageKey, params: MessageParams = {}) =>
    ENGLISH[key].replace(/\{(\w+)\}/g, (_, name: string) => String(params[name] ?? '')),
  formatMoney: (amount, currency) => `${currency} ${Number(amount).toFixed(2)}`,
  formatDate: (iso) => `d:${iso}`,
  formatMonth: (period) => `m:${period}`,
  formatRate: (rate) => String(rate),
};

const row = (over: Partial<DebtTermsRow> = {}): DebtTermsRow => ({
  id: 'r0',
  effectiveMonth: null,
  apr: '6.5',
  minimumPayment: '1800.0000',
  payment: null,
  monthsLeft: null,
  payoffMonth: null,
  originalTermMonths: 360,
  escrowPerPayment: '600.0000',
  insurancePerPayment: null,
  feesPerPayment: null,
  extraPerMonth: null,
  currency: 'USD',
  ...over,
});

describe('debtTermsHistory', () => {
  it('lists newest first, each row naming only the field that moved', () => {
    const rows = debtTermsHistory(
      [row(), row({ id: 'r1', effectiveMonth: '2027-01', escrowPerPayment: '650.0000' })],
      words,
    );

    expect(rows.map((r) => r.from)).toEqual(['From m:2027-01', 'From the start']);
    expect(rows[0].changes).toEqual(['escrow USD 600.00 → USD 650.00']);
  });

  it('says what the first row started with, leaving out what is none', () => {
    const [first] = debtTermsHistory([row()], words);
    expect(first.changes).toEqual([
      'rate 6.5%',
      'minimum USD 1800.00',
      'original term 360 months',
      'escrow USD 600.00',
    ]);
  });

  it('only the later rows can be removed', () => {
    const rows = debtTermsHistory([row(), row({ id: 'r1', effectiveMonth: '2027-01' })], words);
    expect(rows.map((r) => r.removable)).toEqual([true, false]);
  });
});

describe('debtChanges', () => {
  it('tells a refinance as the rate, the minimum and the term together', () => {
    const refinance = row({
      id: 'r1',
      effectiveMonth: '2027-03',
      apr: '4.25',
      minimumPayment: '1650.0000',
      originalTermMonths: 300,
    });
    expect(debtChanges(row(), refinance, words)).toEqual([
      'rate 6.5% → 4.25%',
      'minimum USD 1800.00 → USD 1650.00',
      'original term 360 months → 300 months',
    ]);
  });

  it('reads an absent figure and a zero as the same none', () => {
    const zero = row({ id: 'r1', insurancePerPayment: '0.0000', extraPerMonth: '0' });
    expect(debtChanges(row(), zero, words)).toEqual([]);
  });

  it('says a figure appeared or went, in the word none', () => {
    const added = row({ id: 'r1', extraPerMonth: '100.0000' });
    expect(debtChanges(row(), added, words)).toEqual(['extra a month none → USD 100.00']);
    expect(debtChanges(added, row(), words)).toEqual(['extra a month USD 100.00 → none']);
  });

  it('says a solved rate as worked out', () => {
    expect(debtChanges(row(), row({ id: 'r1', apr: null }), words)).toEqual([
      'rate 6.5% → worked out',
    ]);
  });

  it('is empty when nothing a reader could see changed', () => {
    expect(debtChanges(row(), row({ id: 'r1', minimumPayment: '1800' }), words)).toEqual([]);
  });
});

describe('"From which month?" in the debt patch', () => {
  const debt = {
    id: 'd1',
    name: 'Mortgage',
    kind: 'LOAN',
    type: 'MORTGAGE',
    servicer: null,
    currency: 'USD',
    balance: '250000.0000',
    balanceAsOf: '2026-11-01',
    apr: '6.500',
    aprSource: 'ENTERED',
    minimumPayment: '1800.0000',
    originalBalance: null,
    accountId: null,
    billId: null,
    payUrl: null,
    escrowPerPayment: '600.0000',
    insurancePerPayment: null,
    feesPerPayment: null,
    extraPerMonth: null,
    originalTermMonths: 360,
    noRollOver: false,
    version: 7,
  } as unknown as Debt;

  const form = (over: Partial<DebtFormValue> = {}): DebtFormValue => ({
    ...debtFormFrom(debt),
    effectiveMonth: '2027-01',
    ...over,
  });

  it('sends the month with a changed dated field', () => {
    expect(buildDebtPatch(debt, form({ escrowPerPayment: '650' }))).toEqual({
      version: 7,
      escrowPerPayment: '650',
      effectiveMonth: '2027-01',
    });
    expect(buildDebtPatch(debt, form({ apr: '6' }))).toMatchObject({
      apr: '6',
      effectiveMonth: '2027-01',
    });
    expect(buildDebtPatch(debt, form({ minimumPayment: '1700' }))).toMatchObject({
      minimumPayment: '1700',
      effectiveMonth: '2027-01',
    });
    expect(buildDebtPatch(debt, form({ originalTermMonths: '300' }))).toMatchObject({
      originalTermMonths: 300,
      effectiveMonth: '2027-01',
    });
    expect(buildDebtPatch(debt, form({ extraPerMonth: '50' }))).toMatchObject({
      extraPerMonth: '50',
      effectiveMonth: '2027-01',
    });
  });

  it('sends the month with a rate handed back to the solver', () => {
    expect(buildDebtPatch(debt, form({ aprSolved: true }))).toEqual({
      version: 7,
      apr: null,
      effectiveMonth: '2027-01',
    });
  });

  it('never sends a month with nothing to date: the server answers 400', () => {
    expect(buildDebtPatch(debt, form({ name: 'Home loan' }))).toEqual({
      version: 7,
      name: 'Home loan',
    });
    expect(buildDebtPatch(debt, form())).toEqual({ version: 7 });
  });

  it('sends no month when none was chosen, which the server reads as this month', () => {
    expect(buildDebtPatch(debt, form({ escrowPerPayment: '650', effectiveMonth: '' }))).toEqual({
      version: 7,
      escrowPerPayment: '650',
    });
  });

  it('knows which keys a debt dates, by whether the patch mentions them', () => {
    expect(debtPatchChangesTerms({ version: 1, payoffMonth: null })).toBe(true);
    expect(debtPatchChangesTerms({ version: 1, monthsLeft: 12 })).toBe(true);
    expect(debtPatchChangesTerms({ version: 1, payment: '10' })).toBe(true);
    expect(debtPatchChangesTerms({ version: 1, feesPerPayment: null })).toBe(true);
    expect(debtPatchChangesTerms({ version: 1, name: 'x', billId: 'b' })).toBe(false);
  });
});
