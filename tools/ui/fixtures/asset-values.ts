/**
 * A non-metal asset's dated values, and the value-history routes drawn from them (#102), for the
 * UI harness, written by hand.
 *
 * Like `metal-history.ts` this is a *shape* fixture: it is not read back from the backend, so
 * nothing here is a claim about the application's arithmetic. It does the sums the server does
 * (a value holds until the next entry, the total adds the lines) in whole cents, so an add or a
 * delete shows when the screen reads it back. The latest entry of each asset is the figure the
 * generated assets list already carries (`asset-api.generated.ts`).
 */

export interface MockValueEntry {
  id: string;
  value: string;
  currency: string;
  date: string;
  source: string;
  createdAt: string;
}

export interface MockAssetRef {
  id: string;
  name: string;
  kind: string;
  currency: string;
}

/** The home the harness adds on request (`withHome`); the generated list has none. */
export const DEMO_HOME = {
  id: 'ast-0005',
  name: 'Maple Street house',
  kind: 'PROPERTY',
  currency: 'USD',
  valuation: 'MANUAL',
  value: '412000.0000',
  valueAsOf: '2026-09-20',
  metal: null,
  quantity: null,
  unit: null,
  purity: null,
  price: null,
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
  note: null,
  createdAt: '2026-08-20T12:00:00Z',
  updatedAt: '2026-09-20T12:00:00Z',
  version: 0,
};

const SPAN_DAYS: Record<string, number | null> = {
  '1w': 7,
  '1m': 30,
  '3m': 92,
  '1y': 365,
  all: null,
};

const iso = (date: Date): string =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;

const toCents = (amount: string): number => Math.round(Number(amount) * 100);
const fromCents = (cents: number): string =>
  `${Math.trunc(cents / 100)}.${String(Math.abs(cents % 100)).padStart(2, '0')}00`;

interface Point {
  day: string;
  value: string;
}

/**
 * `soldOn` says the day an asset was sold, or null. The real server (`AssetValueHistoryCalculator
 * .closedOn`, checked over HTTP by `AssetSaleValueHistoryIT`, #105) keeps a sold asset's values up
 * to the day before and counts it for nothing from the day it was sold, today included; this
 * mock does the same, so a chart read after a sale drops to zero.
 */
export function demoAssetValues(
  now: Date = new Date(),
  soldOn: (id: string) => string | null = () => null,
) {
  const today = iso(now);
  const entry = (id: string, date: string, value: string): MockValueEntry => ({
    id,
    value,
    currency: 'USD',
    date,
    source: 'MANUAL',
    createdAt: `${date}T09:00:00Z`,
  });
  const store = new Map<string, MockValueEntry[]>([
    [
      'ast-0001',
      [
        entry('val-0101', '2025-09-01', '18900.0000'),
        entry('val-0102', '2026-02-10', '17900.0000'),
        entry('val-0103', '2026-05-01', '17400.0000'),
        entry('val-0104', '2026-08-15', '16500.0000'),
      ],
    ],
    [
      'ast-0004',
      [
        entry('val-0401', '2026-01-15', '3600.0000'),
        entry('val-0402', '2026-03-20', '3900.0000'),
        entry('val-0403', '2026-05-30', '4000.0000'),
        entry('val-0404', '2026-07-12', '4200.0000'),
      ],
    ],
    [
      'ast-0005',
      [
        entry('val-0501', '2025-06-01', '372000.0000'),
        entry('val-0502', '2025-12-01', '385000.0000'),
        entry('val-0503', '2026-03-01', '395000.0000'),
        entry('val-0504', '2026-09-20', '412000.0000'),
      ],
    ],
  ]);
  let next = 900;

  const sorted = (id: string): MockValueEntry[] =>
    [...(store.get(id) ?? [])].sort(
      (a, b) => a.date.localeCompare(b.date) || a.createdAt.localeCompare(b.createdAt),
    );

  const startOf = (range: string | null): string | null => {
    const span = SPAN_DAYS[range ?? '1m'] ?? null;
    return span === null
      ? null
      : iso(new Date(now.getFullYear(), now.getMonth(), now.getDate() - span));
  };

  /** What the server sends: a point where the value changes, the range's start and today. */
  const line = (id: string, range: string | null): Point[] => {
    const closedOn = soldOn(id);
    const entries =
      closedOn === null
        ? sorted(id)
        : [
            ...sorted(id).filter((e) => e.date < closedOn),
            { ...entry('sold', closedOn, '0.0000'), id: 'sold' },
          ];
    const start = startOf(range);
    const points: Point[] = [];
    if (start !== null) {
      const inEffect = [...entries].reverse().find((e) => e.date <= start);
      if (inEffect) {
        points.push({ day: start, value: inEffect.value });
      }
    }
    for (const e of entries) {
      if (start === null || e.date > start) {
        points.push({ day: e.date, value: e.value });
      }
    }
    const last = entries[entries.length - 1];
    if (last && points[points.length - 1]?.day !== today) {
      points.push({ day: today, value: last.value });
    }
    return points;
  };

  const valueOn = (points: Point[], day: string): number => {
    const found = [...points].reverse().find((p) => p.day <= day);
    return found ? toCents(found.value) : 0;
  };

  return {
    has: (id: string): boolean => store.has(id),
    /** Replaces an asset's entries outright: a scenario with a history of its own (#150). */
    replace: (id: string, entries: MockValueEntry[]): void => {
      store.set(id, [...entries]);
    },
    /** Newest first, as the server lists them. */
    list: (id: string): MockValueEntry[] => sorted(id).reverse(),
    latest: (id: string): MockValueEntry | undefined => sorted(id).pop(),
    /** Adds an entry, or replaces the same day's manual one. */
    add: (id: string, body: { date: string; value: string }): MockValueEntry => {
      const created: MockValueEntry = {
        id: `val-${String((next += 1)).padStart(4, '0')}`,
        value: fromCents(toCents(body.value)),
        currency: 'USD',
        date: body.date,
        source: 'MANUAL',
        createdAt: new Date().toISOString(),
      };
      store.set(id, [...(store.get(id) ?? []).filter((e) => e.date !== body.date), created]);
      return created;
    },
    /** `last` when it is the only entry: an asset always keeps one. */
    remove: (id: string, entryId: string): 'last' | 'ok' | 'missing' => {
      const entries = store.get(id) ?? [];
      if (!entries.some((e) => e.id === entryId)) {
        return 'missing';
      }
      if (entries.length === 1) {
        return 'last';
      }
      store.set(
        id,
        entries.filter((e) => e.id !== entryId),
      );
      return 'ok';
    },
    assetHistory: (asset: MockAssetRef, range: string | null) => ({
      assetId: asset.id,
      name: asset.name,
      kind: asset.kind,
      currency: asset.currency,
      points: line(asset.id, range),
    }),
    kindHistory: (kind: string, assets: readonly MockAssetRef[], range: string | null) => {
      const of = assets.filter((asset) => asset.kind === kind && store.has(asset.id));
      const series = of.map((asset) => ({
        assetId: asset.id,
        name: asset.name,
        kind: asset.kind,
        currency: asset.currency,
        points: line(asset.id, range),
      }));
      const inBase = series.filter((s) => s.currency === 'USD');
      const days = [...new Set(inBase.flatMap((s) => s.points.map((p) => p.day)))].sort();
      const total = days.map((day) => ({
        day,
        value: fromCents(inBase.reduce((sum, s) => sum + valueOn(s.points, day), 0)),
      }));
      return { kind, currency: 'USD', total, series };
    },
  };
}
