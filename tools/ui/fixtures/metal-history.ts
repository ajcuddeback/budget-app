/**
 * `GET /api/assets/metals/history` and a metal holding's Bought and Sold entries, for the UI
 * harness, written by hand (#80).
 *
 * Like `net-worth-history.ts` this is a *shape* fixture: it is not read back from the backend, so
 * nothing here is a claim about the application's arithmetic. The history ends on the demo's own
 * figures today (gold sovereigns `$5,511.58`, silver bars `$571.83`) and climbs unevenly towards
 * them. The entries store is the one place the harness does sums: it holds a quantity in millionths
 * so it can say, as the server does, which date an entry would take a holding below zero.
 */

export type MetalHistoryMode = 'demo' | 'live-off' | 'empty' | 'unpriced' | 'error' | 'unsupported';

const GOLD_CENTS_TODAY = 551158;
const SILVER_CENTS_TODAY = 57183;

const cents = (value: number): string => {
  const whole = Math.trunc(value / 100);
  return `${whole}.${String(Math.abs(value % 100)).padStart(2, '0')}`;
};

/** Cents `days` ago: a slow climb with a wobble, ending exactly on today's figure. */
const wobble = (today: number, days: number, phase: number): number =>
  Math.round(today * (1 - 0.0006 * days + 0.012 * Math.sin(days / 2.5 + phase)));

const RANGES: Record<string, { resolution: string; stepHours: number; spanDays: number }> = {
  '1w': { resolution: 'readings', stepHours: 6, spanDays: 7 },
  '1m': { resolution: 'readings', stepHours: 12, spanDays: 30 },
  '3m': { resolution: 'daily', stepHours: 24, spanDays: 92 },
  '1y': { resolution: 'daily', stepHours: 24, spanDays: 365 },
  all: { resolution: 'weekly', stepHours: 168, spanDays: 560 },
};

export function demoMetalHistory(range: string | null, now: Date, mode: MetalHistoryMode) {
  const wanted = RANGES[range ?? '1m'] ?? RANGES['1m'];
  const liveOff = mode === 'live-off';
  // With live prices off only the stored daily prices are used.
  const resolution =
    liveOff && (wanted.resolution === 'readings') ? 'daily' : wanted.resolution;
  const stepHours = liveOff && wanted.resolution === 'readings' ? 24 : wanted.stepHours;
  const base = { resolution, livePrices: !liveOff, currency: 'USD' };
  if (mode === 'empty') {
    return { ...base, series: [] };
  }
  const steps = Math.floor((wanted.spanDays * 24) / stepHours);
  const line = (today: number, phase: number) => {
    const points = [];
    for (let step = steps; step >= 0; step -= 1) {
      const at = new Date(now.getTime() - step * stepHours * 3_600_000);
      const days = (step * stepHours) / 24;
      points.push({ at: at.toISOString(), value: cents(wobble(today, days, phase)) });
    }
    // The last point is today's figure exactly.
    points[points.length - 1].value = cents(today);
    return points;
  };
  const series = [
    { metal: 'GOLD', points: line(GOLD_CENTS_TODAY, 0) },
    { metal: 'SILVER', points: line(SILVER_CENTS_TODAY, 2) },
  ];
  if (mode === 'unpriced') {
    series.push({ metal: 'PLATINUM', points: [] });
  }
  return { ...base, series };
}

/** One entry as the server returns it. */
export interface MockMetalEntry {
  id: string;
  kind: 'BOUGHT' | 'SOLD';
  date: string;
  quantity: string;
  createdAt: string;
}

const MICRO = 1_000_000n;

const toMicro = (quantity: string): bigint => {
  const [whole, fraction = ''] = quantity.split('.');
  return BigInt(whole) * MICRO + BigInt(fraction.padEnd(6, '0').slice(0, 6));
};

const fromMicro = (micro: bigint): string =>
  `${micro / MICRO}.${String(micro % MICRO).padStart(6, '0')}`;

/** The first date the holding would hold less than nothing on, or null. */
function firstNegativeDate(entries: readonly MockMetalEntry[]): string | null {
  const byDate = new Map<string, bigint>();
  for (const entry of entries) {
    const signed = entry.kind === 'BOUGHT' ? toMicro(entry.quantity) : -toMicro(entry.quantity);
    byDate.set(entry.date, (byDate.get(entry.date) ?? 0n) + signed);
  }
  let running = 0n;
  for (const date of [...byDate.keys()].sort()) {
    running += byDate.get(date) ?? 0n;
    if (running < 0n) {
      return date;
    }
  }
  return null;
}

const iso = (date: Date): string =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;

/** The demo's two metal holdings, each with the entries that make its quantity. */
export function demoMetalEntries(now: Date = new Date()) {
  const daysAgo = (days: number): string =>
    iso(new Date(now.getFullYear(), now.getMonth(), now.getDate() - days));
  const stamp = (days: number): string => `${daysAgo(days)}T09:00:00Z`;
  const store = new Map<string, MockMetalEntry[]>([
    [
      'ast-0002',
      [
        { id: 'ent-0001', kind: 'BOUGHT', date: daysAgo(150), quantity: '82.880000', createdAt: stamp(150) },
        { id: 'ent-0002', kind: 'SOLD', date: daysAgo(40), quantity: '3.000000', createdAt: stamp(40) },
      ],
    ],
    [
      'ast-0003',
      [{ id: 'ent-0003', kind: 'BOUGHT', date: daysAgo(150), quantity: '20.000000', createdAt: stamp(150) }],
    ],
  ]);
  let next = 100;

  const quantityOf = (id: string): string =>
    fromMicro(
      (store.get(id) ?? []).reduce(
        (sum, entry) =>
          sum + (entry.kind === 'BOUGHT' ? toMicro(entry.quantity) : -toMicro(entry.quantity)),
        0n,
      ),
    );

  return {
    has: (id: string): boolean => store.has(id),
    quantityOf,
    /** Newest first, as the server lists them. */
    list: (id: string): MockMetalEntry[] =>
      [...(store.get(id) ?? [])].sort(
        (a, b) => b.date.localeCompare(a.date) || b.createdAt.localeCompare(a.createdAt),
      ),
    /** Records an entry, or says which date it would take the holding below zero on. */
    add: (
      id: string,
      body: { kind: 'BOUGHT' | 'SOLD'; date: string; quantity: string },
    ): { entry: MockMetalEntry; holdingQuantity: string } | { negativeOn: string } => {
      const entry: MockMetalEntry = {
        id: `ent-${String((next += 1)).padStart(4, '0')}`,
        kind: body.kind,
        date: body.date,
        quantity: fromMicro(toMicro(body.quantity)),
        createdAt: new Date().toISOString(),
      };
      const after = [...(store.get(id) ?? []), entry];
      const negativeOn = firstNegativeDate(after);
      if (negativeOn !== null) {
        return { negativeOn };
      }
      store.set(id, after);
      return { entry, holdingQuantity: quantityOf(id) };
    },
    remove: (id: string, entryId: string): { negativeOn: string } | null => {
      const after = (store.get(id) ?? []).filter((entry) => entry.id !== entryId);
      const negativeOn = firstNegativeDate(after);
      if (negativeOn !== null) {
        return { negativeOn };
      }
      store.set(id, after);
      return null;
    },
  };
}
