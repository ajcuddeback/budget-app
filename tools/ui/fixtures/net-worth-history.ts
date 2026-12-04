/**
 * `GET /api/net-worth/history` for the UI harness, written by hand.
 *
 * Unlike the generated fixtures beside it, this is not read back from the backend (DemoFixtureIT
 * has not been taught the endpoint yet), so it is a *shape* fixture: a steady climb that ends on
 * the demo's net worth today, `$8,585.12`, with history starting 210 days ago because the car
 * loan's balance was first recorded then. Amounts are integer cents formatted to the server's four
 * decimals; nothing here is a claim about the application's arithmetic.
 */

const TODAY_CENTS = 858512;
const PER_DAY_CENTS = 1050;
const STARTS_DAYS_AGO = 210;

const amount = (cents: number): string => {
  const sign = cents < 0 ? '-' : '';
  const abs = Math.abs(cents);
  return `${sign}${Math.trunc(abs / 100)}.${String(abs % 100).padStart(2, '0')}00`;
};

const iso = (date: Date): string =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;

const daysAgo = (now: Date, days: number): Date =>
  new Date(now.getFullYear(), now.getMonth(), now.getDate() - days);

const point = (now: Date, days: number, belowZero: boolean) => {
  // `belowZero`: a steeper climb from debt, crossing zero about 60 days ago.
  const netWorth = TODAY_CENTS - days * (belowZero ? 14309 : PER_DAY_CENTS);
  return {
    day: iso(daysAgo(now, days)),
    netWorth: amount(netWorth),
    assets: amount(Math.round(netWorth * 3.1)),
    accounts: amount(Math.round(netWorth * 0.9)),
    debts: amount(Math.round(netWorth * 3.0)),
  };
};

export function demoNetWorthHistory(
  range: string | null,
  now: Date = new Date(),
  belowZero = false,
) {
  const wanted = range === '3m' ? 92 : range === 'all' ? STARTS_DAYS_AGO : 366;
  const oldest = Math.min(wanted, STARTS_DAYS_AGO);
  const points = [];
  for (let days = oldest; days >= 0; days -= 1) {
    const day = daysAgo(now, days);
    // `all` is each month's last point, plus today.
    const lastOfMonth = daysAgo(now, days - 1).getMonth() !== day.getMonth();
    if (range !== 'all' || lastOfMonth || days === 0) {
      points.push(point(now, days, belowZero));
    }
  }
  return {
    currency: 'USD',
    startsOn: iso(daysAgo(now, STARTS_DAYS_AGO)),
    startsWith: { part: 'DEBT', name: 'Car loan' },
    points,
    parts: [],
  };
}
