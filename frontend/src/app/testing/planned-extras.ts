import { PlannedExtra } from '../features/debt/data/planned-extra.models';

/** A planned extra as the server sends it: $2,000.00 for the Visa in December 2026, unpaid. */
export function extra(over: Partial<PlannedExtra> = {}): PlannedExtra {
  return {
    id: 'pe-1',
    debtId: 'deb-0001',
    debtName: 'Visa',
    month: '2026-12',
    currency: 'USD',
    amount: '2000.0000',
    note: null,
    paid: '0.0000',
    remaining: '2000.0000',
    counted: '2000.0000',
    target: { debtId: 'deb-0001', name: 'Visa', reason: null },
    version: 3,
    ...over,
  };
}
