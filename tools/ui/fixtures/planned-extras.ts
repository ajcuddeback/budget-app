/**
 * Planned extra payments for the UI harness (#68, ADR-0057), written by hand.
 *
 * Like `terms-history.ts`, a *shape* fixture and not read back from the backend: `DemoFixtureIT`
 * has not been taught the `/api/debt-plan/planned-extras` routes, and nothing here is a claim about
 * the application's arithmetic. It exists so the harness can render the screens and so the checks
 * can hold the rules in place. Its screenshots are never committed (the user guide's captures keep
 * the default, `unsupported`, and so never see a planned extra).
 *
 * The frozen demo day is 2026-08-20, so "this month" is August 2026:
 *
 * - `pe-0001`  Visa, August 2026, $500.00, $200.00 paid (the payment `gen-0002` counts toward it).
 * - `pe-0002`  Visa, December 2026, $2,000.00: the household's third paycheck.
 * - `pe-0003`  Visa, June 2026, $150.00, all paid (`gen-0004`): a month that has passed.
 * - `pe-0004`  *Let the plan decide*, November 2026, $300.00, going to the Visa now.
 */

/** The demo's frozen today. */
export const PLANNED_EXTRAS_TODAY = '2026-08-20';

/** The month "now" is in, for the plan's own `counted`. */
const THIS_MONTH = PLANNED_EXTRAS_TODAY.slice(0, 7);

/** The debt a *Let the plan decide* row goes to now: the top rung that takes roll-over. */
export const PLAN_TARGET = { debtId: 'deb-0001', name: 'Visa' } as const;

/**
 * Where a *Let the plan decide* row pays in a month (#134): the first rung that still owes at its
 * start. A shape, not the plan's arithmetic: the Visa until the end of 2026 and the Car loan from
 * January 2027, as if the plan cleared the Visa then, so a later month names the next rung.
 */
export function poolTargetIn(month: string): { debtId: string; name: string } {
  return month >= '2027-01' ? { debtId: 'deb-0002', name: 'Car loan' } : PLAN_TARGET;
}

interface LimitFigures {
  opening: string;
  interest: string;
  planPayment: string;
  otherExtras: string;
}

interface DebtLimit {
  debtId: string;
  maximum: string;
  figures?: LimitFigures;
}

const limit = (
  debtId: string,
  maximum: string,
  opening: string,
  interest: string,
  planPayment: string,
  otherExtras = '0.0000',
): DebtLimit => ({
  debtId,
  maximum,
  figures: { opening, interest, planPayment, otherExtras },
});

/** The Visa by month: August carries what is left of its planned extra, unless that row is edited. */
function visaLimit(month: string, excludeId: string | null): DebtLimit {
  if (month >= '2027-01') {
    return { debtId: 'deb-0001', maximum: '0.0000' };
  }
  if (month > '2026-08') {
    return limit('deb-0001', '5058.0500', '5400.0000', '103.0500', '445.0000');
  }
  return excludeId === 'pe-0001'
    ? limit('deb-0001', '5852.9400', '6180.0000', '117.9400', '445.0000')
    : limit('deb-0001', '5552.9400', '6180.0000', '117.9400', '445.0000', '300.0000');
}

/**
 * What a month can take without overpaying (#128), the plan-decides entry first. It is capped at
 * what the rung it pays that month owes, and every `maximum` is its own figures added up
 * (opening + interest - plan payment - other extras). Balances start from the demo debts; like
 * {@link poolTargetIn} the Visa is cleared from January 2027, so it takes nothing then.
 */
export function extraLimitsFor(month: string, excludeId: string | null = null) {
  const later = month >= '2027-01';
  const debts: DebtLimit[] = [
    visaLimit(month, excludeId),
    later
      ? limit('deb-0002', '7959.4000', '8700.0000', '46.4000', '787.0000')
      : limit('deb-0002', '10364.8000', '10650.0000', '56.8000', '342.0000'),
    later
      ? limit('deb-0003', '9216.8800', '9300.0000', '34.8800', '118.0000')
      : limit('deb-0003', '9568.1900', '9650.0000', '36.1900', '118.0000'),
  ];
  const target = poolTargetIn(month);
  const rung = debts.find((one) => one.debtId === target.debtId);
  return [
    {
      debtId: null,
      maximum: rung?.maximum ?? '0.0000',
      targetDebtId: target.debtId,
      targetName: target.name,
      ...(rung?.figures ? { figures: rung.figures } : {}),
    },
    ...debts,
  ];
}

export interface PlannedExtraRow {
  id: string;
  debtId: string | null;
  debtName: string | null;
  month: string;
  currency: string;
  amount: string;
  note: string | null;
  /** The parts of linked payments. Held as the server sends it. */
  paid: string;
  version: number;
}

/** A payment that counts toward a row, and how much of it does. */
export const PAYMENT_LINKS: Record<string, { plannedExtraId: string; plannedExtraPart: string }> = {
  'gen-0002': { plannedExtraId: 'pe-0001', plannedExtraPart: '200.0000' },
  'gen-0004': { plannedExtraId: 'pe-0003', plannedExtraPart: '150.0000' },
};

export function demoPlannedExtras(): PlannedExtraRow[] {
  const visa = { debtId: 'deb-0001', debtName: 'Visa', currency: 'USD', version: 0 };
  return [
    {
      ...visa,
      id: 'pe-0003',
      month: '2026-06',
      amount: '150.0000',
      note: 'Tax refund',
      paid: '150.0000',
    },
    { ...visa, id: 'pe-0001', month: '2026-08', amount: '500.0000', note: null, paid: '200.0000' },
    {
      id: 'pe-0004',
      debtId: null,
      debtName: null,
      month: '2026-11',
      currency: 'USD',
      amount: '300.0000',
      note: 'Bonus',
      paid: '0.0000',
      version: 0,
    },
    {
      ...visa,
      id: 'pe-0002',
      month: '2026-12',
      amount: '2000.0000',
      note: 'Third paycheck',
      paid: '0.0000',
    },
  ];
}

/** `'500.0000' - '200.0000'` at the server's scale, never below zero: bigint minor units. */
function minus(amount: string, paid: string): string {
  const minor = (value: string): bigint => {
    const [whole, fraction = ''] = value.split('.');
    return BigInt(whole + fraction.padEnd(4, '0').slice(0, 4));
  };
  const left = minor(amount) - minor(paid);
  const kept = left < 0n ? 0n : left;
  const digits = kept.toString().padStart(5, '0');
  return `${digits.slice(0, -4)}.${digits.slice(-4)}`;
}

/** One row as `GET /api/debt-plan/planned-extras` reads it. */
export function plannedExtraView(row: PlannedExtraRow) {
  const remaining = minus(row.amount, row.paid);
  const past = row.month < THIS_MONTH;
  return {
    ...row,
    remaining,
    // The plan's own reading: nothing for a past month, what is left this month, all of a later one.
    counted: past ? '0.0000' : row.month === THIS_MONTH ? remaining : row.amount,
    target:
      row.debtId === null
        ? {
            debtId: poolTargetIn(row.month).debtId,
            name: poolTargetIn(row.month).name,
            reason: null,
          }
        : { debtId: row.debtId, name: row.debtName, reason: null },
  };
}

/** The plan's *Upcoming planned extras*: this month and later. */
export function upcomingPlannedExtras(rows: readonly PlannedExtraRow[]) {
  return rows
    .filter((row) => row.month >= THIS_MONTH)
    .map((row) => ({ ...plannedExtraView(row), notNeeded: false }));
}

/** One month's rows as the Budget page's breakdown carries them: the whole amount, paid or not. */
export function breakdownPlannedExtras(rows: readonly PlannedExtraRow[], period: string) {
  if (period < THIS_MONTH) {
    return [];
  }
  return rows
    .filter((row) => row.month === period)
    .map((row) => {
      const view = plannedExtraView(row);
      return {
        id: row.id,
        debtId: row.debtId,
        debtName: row.debtName,
        target: view.target,
        amount: row.amount,
        counted: row.amount,
      };
    });
}

/** The Visa's schedule with December carrying the planned extra: its paid amount, a part of it. */
export function scheduleWithPlannedExtras<
  T extends { years: readonly { months: readonly { month: string; paid: string }[] }[] },
>(schedule: T) {
  return {
    ...schedule,
    years: schedule.years.map((year) => ({
      ...year,
      months: year.months.map((row) => ({
        ...row,
        plannedExtra: row.month === '2026-12' ? '200.0000' : null,
      })),
    })),
  };
}

/** The Visa's payments with the two that count toward a planned extra saying so. */
export function paymentsWithLinks<T extends { content: readonly { id: string }[] }>(page: T) {
  return {
    ...page,
    content: page.content.map((payment) => ({
      ...payment,
      ...(PAYMENT_LINKS[payment.id] ?? {}),
    })),
  };
}

/** The history's last month saying part of it went to a planned extra. */
export function historyWithPlannedExtras<T extends { paidByMonth: readonly { month: string }[] }>(
  history: T,
) {
  const last = history.paidByMonth.length - 1;
  return {
    ...history,
    paidByMonth: history.paidByMonth.map((row, index) => ({
      ...row,
      plannedExtra: index === last ? '200.0000' : null,
    })),
  };
}

/**
 * The "In your plan, with planned extras" line for the debt the extras go to: a shape fixture
 * derived from the pace line, so it sits below it and clears no later. Nothing pins the
 * application's arithmetic (the server computes the real series).
 */
export function inYourPlanFrom(
  pace: readonly { month: string; balance: string }[],
): { month: string; balance: string }[] {
  return pace.map((point) => ({
    month: point.month,
    balance: (Number(point.balance) * 0.8).toFixed(4),
  }));
}
