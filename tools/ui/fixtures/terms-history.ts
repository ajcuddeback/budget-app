/**
 * Amount history and terms history for the UI harness (#61, ADR-0056), written by hand.
 *
 * Like `debt-plan-history.ts`, a *shape* fixture and not read back from the backend: the
 * `DemoFixtureIT` generator has not been taught the `/terms` endpoints. Every figure here is one
 * the demo household already shows elsewhere, so nothing is a claim about the application's
 * arithmetic. The frozen demo day is 2026-08-20, so "scheduled" means after that.
 *
 * - **Phone** (`bil-0003`) has one amount change in the past: $110.00 from the start, $120.00
 *   from 1 July 2026. It is what the guide's Phone bill already shows today.
 * - **Rent** (`bil-0001`) has a change scheduled with `scheduledTerms`: $1,450.00 now, $1,500.00
 *   from 1 January 2027.
 * - **The mortgage** (`deb-9003`, escrow answered) has a scheduled rise with `scheduledTerms`:
 *   escrow $600.00 now, $650.00 from January 2027.
 */

/** The demo's frozen today. */
export const DEMO_TERMS_TODAY = '2026-08-20';

export interface BillTermsFixture {
  id: string;
  effectiveFrom: string | null;
  expectedAmount: string;
  currency: string;
  amountVaries: boolean;
  tolerance: string | null;
}

export interface DebtTermsFixture {
  id: string;
  effectiveMonth: string | null;
  apr: string | null;
  minimumPayment: string;
  payment: string | null;
  monthsLeft: number | null;
  payoffMonth: string | null;
  originalTermMonths: number | null;
  escrowPerPayment: string | null;
  insurancePerPayment: string | null;
  feesPerPayment: string | null;
  extraPerMonth: string | null;
  currency: string;
}

/** The rows a bill starts the run with, oldest first; `null` for a bill with no story to tell. */
export function demoBillTerms(billId: string, scheduled: boolean): BillTermsFixture[] | null {
  if (billId === 'bil-0003') {
    return [
      {
        id: 'bt-0003-0',
        effectiveFrom: null,
        expectedAmount: '110.0000',
        currency: 'USD',
        amountVaries: true,
        tolerance: '22.0000',
      },
      {
        id: 'bt-0003-1',
        effectiveFrom: '2026-07-01',
        expectedAmount: '120.0000',
        currency: 'USD',
        amountVaries: true,
        tolerance: '22.0000',
      },
    ];
  }
  if (billId === 'bil-0001' && scheduled) {
    return [
      {
        id: 'bt-0001-0',
        effectiveFrom: null,
        expectedAmount: '1450.0000',
        currency: 'USD',
        amountVaries: false,
        tolerance: null,
      },
      {
        id: 'bt-0001-1',
        effectiveFrom: '2027-01-01',
        expectedAmount: '1500.0000',
        currency: 'USD',
        amountVaries: false,
        tolerance: null,
      },
    ];
  }
  return null;
}

/** The mortgage's rows: its answered terms from the start, then a rise in escrow from January. */
export function demoMortgageTerms(scheduled: boolean): DebtTermsFixture[] {
  const start: DebtTermsFixture = {
    id: 'dt-9003-0',
    effectiveMonth: null,
    apr: '5.625',
    minimumPayment: '1346.6800',
    payment: null,
    monthsLeft: null,
    payoffMonth: null,
    originalTermMonths: null,
    escrowPerPayment: '600.0000',
    insurancePerPayment: null,
    feesPerPayment: null,
    extraPerMonth: null,
    currency: 'USD',
  };
  return scheduled
    ? [
        start,
        { ...start, id: 'dt-9003-1', effectiveMonth: '2027-01', escrowPerPayment: '650.0000' },
      ]
    : [start];
}

/** The row in force on `day` (`YYYY-MM-DD`): the last one that has started. Rows are oldest first. */
export function billRowInForce<T extends { effectiveFrom: string | null }>(
  rows: readonly T[],
  day: string,
): T {
  return [...rows].reverse().find((row) => row.effectiveFrom === null || row.effectiveFrom <= day)!;
}

/** The date of the first row that has not started yet, or `null`. */
export function nextBillChange(
  rows: readonly { effectiveFrom: string | null }[],
  day: string,
): string | null {
  return (
    rows.find((row) => row.effectiveFrom !== null && row.effectiveFrom > day)?.effectiveFrom ?? null
  );
}

/** The month of the first debt row that has not started yet, or `null`. `month` is `YYYY-MM`. */
export function nextDebtChange(
  rows: readonly { effectiveMonth: string | null }[],
  month: string,
): string | null {
  return (
    rows.find((row) => row.effectiveMonth !== null && row.effectiveMonth > month)?.effectiveMonth ??
    null
  );
}
