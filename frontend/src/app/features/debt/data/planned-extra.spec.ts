import { describe, expect, it } from 'vitest';
import { buildCorrectionLink, buildLogPayment } from './debt-patch';
import { Plan } from './debt.models';
import {
  buildCreatePlannedExtra,
  buildUpdatePlannedExtra,
  defaultExtraPart,
  hasPaymentsLinked,
  isPastMonth,
  chosenExtra,
  openExtrasFor,
  plannedExtraPatchIsEmpty,
  plannedExtraProgress,
  planTopRungName,
} from './planned-extra';
import { extra } from '../../../testing/planned-extras';

describe('plannedExtraProgress', () => {
  it('says nothing paid, part paid and all paid from the server figures', () => {
    expect(plannedExtraProgress(extra())).toBe('unpaid');
    expect(plannedExtraProgress(extra({ paid: '1500.0000', remaining: '500.0000' }))).toBe(
      'partly',
    );
    expect(plannedExtraProgress(extra({ paid: '2000.0000', remaining: '0.0000' }))).toBe('paid');
  });

  it('reads scale-insensitively, as 0 and 0.0000 are the same figure', () => {
    expect(plannedExtraProgress(extra({ remaining: '0' }))).toBe('paid');
    expect(hasPaymentsLinked(extra({ paid: '0' }))).toBe(false);
    expect(hasPaymentsLinked(extra({ paid: '0.0100' }))).toBe(true);
  });
});

describe('isPastMonth', () => {
  it('compares months, so the current one is not past', () => {
    expect(isPastMonth('2026-11', '2026-12')).toBe(true);
    expect(isPastMonth('2026-12', '2026-12')).toBe(false);
    expect(isPastMonth('2027-01', '2026-12')).toBe(false);
  });
});

describe('buildCreatePlannedExtra', () => {
  it('leaves the debt out for Let the plan decide, and a blank note too', () => {
    expect(
      buildCreatePlannedExtra({ debtId: '', month: '2026-12', amount: ' 2000 ', note: '  ' }),
    ).toEqual({ month: '2026-12', amount: '2000' });
  });

  it('names the debt and keeps the note, with the amount still a string', () => {
    expect(
      buildCreatePlannedExtra({
        debtId: 'deb-0001',
        month: '2026-12',
        amount: '2000.50',
        note: ' bonus ',
      }),
    ).toEqual({ debtId: 'deb-0001', month: '2026-12', amount: '2000.50', note: 'bonus' });
  });
});

describe('buildUpdatePlannedExtra', () => {
  const row = extra({ note: 'bonus' });
  const same = { debtId: 'deb-0001', month: '2026-12', amount: '2000', note: 'bonus' };

  it('carries only the version when nothing changed, so the scale of an amount is not a change', () => {
    const patch = buildUpdatePlannedExtra(row, same);
    expect(patch).toEqual({ version: 3 });
    expect(plannedExtraPatchIsEmpty(patch)).toBe(true);
  });

  it('sends what changed and nothing else', () => {
    expect(buildUpdatePlannedExtra(row, { ...same, amount: '2500', month: '2027-01' })).toEqual({
      version: 3,
      amount: '2500',
      month: '2027-01',
    });
  });

  it('sends an explicit null to hand the row to the plan, and to clear the note', () => {
    expect(buildUpdatePlannedExtra(row, { ...same, debtId: '', note: '' })).toEqual({
      version: 3,
      debtId: null,
      note: null,
    });
  });
});

describe('openExtrasFor', () => {
  const own = extra();
  const plan = extra({
    id: 'pe-2',
    debtId: null,
    debtName: null,
    target: { debtId: 'deb-0001', name: 'Visa', reason: null },
  });
  const other = extra({ id: 'pe-3', debtId: 'deb-0002', debtName: 'Car' });
  const elsewhere = extra({
    id: 'pe-4',
    debtId: null,
    target: { debtId: 'deb-0002', name: 'Car', reason: null },
  });
  const paid = extra({ id: 'pe-5', paid: '2000.0000', remaining: '0.0000' });
  const later = extra({ id: 'pe-6', month: '2027-01' });
  const rows = [own, plan, other, elsewhere, paid, later];

  it("finds the debt's own unpaid rows and the plan's rows that go to it now, in that month", () => {
    expect(openExtrasFor(rows, 'deb-0001', '2026-12').map((row) => row.id)).toEqual([
      'pe-1',
      'pe-2',
    ]);
  });

  it('finds nothing for another month or a debt with no row', () => {
    expect(openExtrasFor(rows, 'deb-0001', '2026-11')).toEqual([]);
    expect(openExtrasFor(rows, 'deb-9', '2026-12')).toEqual([]);
  });

  it("counts toward the row the person picked, not the month's first (#186)", () => {
    expect(chosenExtra(rows, 'deb-0001', '2026-12', 'pe-2')?.id).toBe('pe-2');
    expect(chosenExtra(rows, 'deb-0001', '2026-12', null)?.id).toBe('pe-1');
    // A pick that is paid, another debt's or another month's falls back to the first open one.
    expect(chosenExtra(rows, 'deb-0001', '2026-12', 'pe-5')?.id).toBe('pe-1');
    expect(chosenExtra(rows, 'deb-0001', '2026-12', 'pe-3')?.id).toBe('pe-1');
    expect(chosenExtra(rows, 'deb-0001', '2026-12', 'pe-6')?.id).toBe('pe-1');
    expect(chosenExtra(rows, 'deb-9', '2026-12', 'pe-1')).toBeNull();
  });
});

describe('defaultExtraPart', () => {
  it('is what is left, capped at the payment', () => {
    expect(defaultExtraPart('500.0000', '2000')).toBe('500');
    expect(defaultExtraPart('2000.0000', '445')).toBe('445');
    expect(defaultExtraPart('500.0000', '500')).toBe('500');
  });

  it('is all that is left while the payment is not yet a figure', () => {
    expect(defaultExtraPart('500.0000', '')).toBe('500');
    expect(defaultExtraPart('500.0000', '4.')).toBe('500');
  });
});

describe('planTopRungName', () => {
  const plan = (rungs: { name: string; noRollOver?: boolean }[]): Plan =>
    ({
      currencies: [
        { planCurrency: false, selected: { rungs: [{ name: 'Euro card' }] } },
        { planCurrency: true, selected: { rungs } },
      ],
    }) as unknown as Plan;

  it('is the first base-currency rung that takes roll-over', () => {
    expect(planTopRungName(plan([{ name: 'Visa', noRollOver: true }, { name: 'Amex' }]))).toBe(
      'Amex',
    );
  });

  it('is null with no plan or no rung', () => {
    expect(planTopRungName(null)).toBeNull();
    expect(planTopRungName(plan([]))).toBeNull();
  });
});

describe('buildLogPayment with a planned extra', () => {
  const form = {
    paidDate: '2026-12-10',
    amount: '2000',
    paidFromAccountId: '',
    transactionId: '',
    note: '',
  };

  it('sends no link unless the payment was linked', () => {
    const request = buildLogPayment(form);
    expect(request).not.toHaveProperty('plannedExtraId');
    expect(request).not.toHaveProperty('plannedExtraPart');
    expect(buildLogPayment({ ...form, plannedExtraId: '', plannedExtraPart: '500' })).toEqual({
      paidDate: '2026-12-10',
      amount: '2000',
    });
  });

  it('sends the id and the part as typed, trimmed', () => {
    expect(
      buildLogPayment({ ...form, plannedExtraId: 'pe-1', plannedExtraPart: ' 500.00 ' }),
    ).toMatchObject({ plannedExtraId: 'pe-1', plannedExtraPart: '500.00' });
  });

  it('sends the id alone when the part is blank, so the server fills in what is left', () => {
    const request = buildLogPayment({ ...form, plannedExtraId: 'pe-1', plannedExtraPart: ' ' });
    expect(request.plannedExtraId).toBe('pe-1');
    expect(request).not.toHaveProperty('plannedExtraPart');
  });
});

describe('buildCorrectionLink', () => {
  it('mentions nothing when the household did not touch the link', () => {
    expect(buildCorrectionLink(false, { plannedExtraId: 'pe-1', plannedExtraPart: '5' })).toEqual(
      {},
    );
    expect(buildCorrectionLink(false, null)).toEqual({});
  });

  it('sets the link when touched, and clears both with an explicit null', () => {
    expect(buildCorrectionLink(true, { plannedExtraId: 'pe-1', plannedExtraPart: ' 5 ' })).toEqual({
      plannedExtraId: 'pe-1',
      plannedExtraPart: '5',
    });
    expect(buildCorrectionLink(true, null)).toEqual({
      plannedExtraId: null,
      plannedExtraPart: null,
    });
  });
});
