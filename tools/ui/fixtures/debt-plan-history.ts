/**
 * `GET /api/debt-plan/history`, `GET /api/debts/{id}/balances` for the UI harness, written by hand.
 *
 * Like `net-worth-history.ts` beside it, this is a *shape* fixture and not read back from the
 * backend (DemoFixtureIT has not been taught the endpoints yet). The line ends on the demo plan's
 * total owed on the demo's frozen 2026-08-20 (the day the plan fixture's projections start from),
 * `$26,480.00`, and starts 201 days earlier, the day of the Visa's earliest old statement. It carries one plan change and one paid-off milestone so both marker kinds render.
 * Amounts are integer cents formatted to the server's four decimals; nothing here is a claim about
 * the application's arithmetic.
 */

const TODAY_CENTS = 2648000;
const PER_DAY_CENTS = 2330;
const STARTS_DAYS_AGO = 201;

/** The demo's frozen today: the generated plan fixture's projections start in this month. */
const DEMO_TODAY = new Date(2026, 7, 20);

const amount = (cents: number): string =>
  `${Math.trunc(cents / 100)}.${String(cents % 100).padStart(2, '0')}00`;

const iso = (date: Date): string =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;

const daysAgo = (now: Date, days: number): Date =>
  new Date(now.getFullYear(), now.getMonth(), now.getDate() - days);

/** What `PlanHistoryRange` offers; anything else is the server's `400`, not served here. */
export function demoPlanHistory(range: string | null, now: Date = DEMO_TODAY) {
  const wanted = range === '1y' ? 366 : STARTS_DAYS_AGO;
  const oldest = Math.min(wanted, STARTS_DAYS_AGO);
  const points = [];
  for (let days = oldest; days >= 0; days -= 1) {
    const day = daysAgo(now, days);
    // `all` is each month's last day, the start and today; `1y` is every day.
    const lastOfMonth = daysAgo(now, days - 1).getMonth() !== day.getMonth();
    if (range === '1y' || lastOfMonth || days === 0 || days === oldest) {
      points.push({ day: iso(day), balance: amount(TODAY_CENTS + days * PER_DAY_CENTS) });
    }
  }

  // Whole calendar months from the start's, the month in progress left out.
  const paidByMonth: { month: string; paid: string }[] = [];
  const first = daysAgo(now, oldest);
  for (
    let month = new Date(first.getFullYear(), first.getMonth(), 1);
    month < new Date(now.getFullYear(), now.getMonth(), 1);
    month = new Date(month.getFullYear(), month.getMonth() + 1, 1)
  ) {
    paidByMonth.push({
      month: iso(month).slice(0, 7),
      paid: amount(64500 + paidByMonth.length * 2500),
    });
  }

  return {
    currency: 'USD',
    startsOn: iso(daysAgo(now, oldest)),
    startsWith: { part: 'DEBT', name: 'Visa' },
    points,
    milestones: [
      {
        day: iso(daysAgo(now, 127)),
        kind: 'PLAN_CHANGED',
        debtName: null,
        strategy: 'SNOWBALL',
        monthlyAmount: '745.0000',
        previousStrategy: 'AVALANCHE',
        previousMonthlyAmount: '645.0000',
      },
      {
        day: iso(daysAgo(now, 61)),
        kind: 'PAID_OFF',
        debtName: 'Store card',
        strategy: null,
        monthlyAmount: null,
        previousStrategy: null,
        previousMonthlyAmount: null,
      },
    ],
    paidByMonth,
  };
}

/** A household with no plan history yet: no start, no points, nothing to draw. */
export function emptyPlanHistory() {
  return {
    currency: 'USD',
    startsOn: null,
    startsWith: null,
    points: [],
    milestones: [],
    paidByMonth: [],
  };
}

/** The Visa's kept balances, newest first: its current anchor and two old statements. */
export function demoKeptBalances() {
  return [
    {
      id: 'anc-0003',
      date: '2026-08-20',
      balance: '6180.0000',
      source: 'CONFIRMATION',
      removable: false,
    },
    {
      id: 'anc-0002',
      date: '2026-03-31',
      balance: '6410.0000',
      source: 'PAST_STATEMENT',
      removable: true,
    },
    {
      id: 'anc-0001',
      date: '2026-01-31',
      balance: '6720.5000',
      source: 'PAST_STATEMENT',
      removable: true,
    },
  ];
}
