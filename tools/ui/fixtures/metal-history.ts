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

/**
 * One entry as the server returns it (#103 adds the price, the account and the gain).
 *
 * The harness keeps no account balances: what a sale or purchase *does to an account* is asserted
 * by the backend's own ITs, and here only that the screen says so.
 */
export interface MockMetalEntry {
  id: string;
  kind: "BOUGHT" | "SOLD";
  date: string;
  quantity: string;
  createdAt: string;
  amount: string | null;
  transactionId: string | null;
  accountId: string | null;
  opening: boolean;
  costBasis: string | null;
  gain: string | null;
}

const MICRO = 1_000_000n;
const FOUR = 10_000n;

const toMicro = (quantity: string): bigint => {
  const [whole, fraction = ""] = quantity.split(".");
  return BigInt(whole) * MICRO + BigInt(fraction.padEnd(6, "0").slice(0, 6));
};

const fromMicro = (micro: bigint): string =>
  `${micro / MICRO}.${String(micro % MICRO).padStart(6, "0")}`;

const toFour = (amount: string): bigint => {
  const [whole, fraction = ""] = amount.split(".");
  const sign = whole.startsWith("-") ? -1n : 1n;
  return (
    sign *
    (BigInt(whole.replace("-", "")) * FOUR +
      BigInt(fraction.padEnd(4, "0").slice(0, 4)))
  );
};

const fromFour = (value: bigint): string => {
  const negative = value < 0n;
  const abs = negative ? -value : value;
  return `${negative ? "-" : ""}${abs / FOUR}.${String(abs % FOUR).padStart(4, "0")}`;
};

/** The first date the holding would hold less than nothing on, or null. */
/** The first day the holding ends below zero, and by how much, as the server's `firstShortfall`. */
function firstShortfall(
  entries: readonly MockMetalEntry[],
): { negativeOn: string; short: string } | null {
  const byDate = new Map<string, bigint>();
  for (const entry of entries) {
    const signed =
      entry.kind === "BOUGHT"
        ? toMicro(entry.quantity)
        : -toMicro(entry.quantity);
    byDate.set(entry.date, (byDate.get(entry.date) ?? 0n) + signed);
  }
  let running = 0n;
  for (const date of [...byDate.keys()].sort()) {
    running += byDate.get(date) ?? 0n;
    if (running < 0n) {
      return { negativeOn: date, short: fromMicro(-running).replace(/\.?0+$/, "") };
    }
  }
  return null;
}

/**
 * The average cost of `quantity` sold, or null when any purchase has no price: "known or nothing",
 * as the server's `MetalCostBasis`. Every purchase in the demo that has a price has it whole, so
 * this does the one division the shape needs and no rounding.
 */
function costOf(
  entries: readonly MockMetalEntry[],
  quantity: string,
): string | null {
  let cost = 0n;
  let units = 0n;
  for (const entry of entries) {
    if (entry.kind !== "BOUGHT") {
      continue;
    }
    if (entry.amount === null) {
      return null;
    }
    cost += toFour(entry.amount);
    units += toMicro(entry.quantity);
  }
  return units === 0n ? null : fromFour((cost * toMicro(quantity)) / units);
}

const iso = (date: Date): string =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;

export interface SaleBody {
  date: string;
  amount: string;
  quantity?: string;
  intoAccountId?: string;
}

/** The demo's metal holdings, each with the entries that make its quantity. */
export function demoMetalEntries(now: Date = new Date()) {
  const daysAgo = (days: number): string =>
    iso(new Date(now.getFullYear(), now.getMonth(), now.getDate() - days));
  const stamp = (days: number): string => `${daysAgo(days)}T09:00:00Z`;
  const base = {
    amount: null,
    transactionId: null,
    accountId: null,
    opening: false,
    costBasis: null,
    gain: null,
  } as const;
  const store = new Map<string, MockMetalEntry[]>([
    // Gold: owned before (no price yet: *Set what you paid*), and an older sale with no price.
    [
      "ast-0002",
      [
        {
          ...base,
          id: "ent-0001",
          kind: "BOUGHT",
          date: daysAgo(150),
          quantity: "82.880000",
          createdAt: stamp(150),
          opening: true,
        },
        {
          ...base,
          id: "ent-0002",
          kind: "SOLD",
          date: daysAgo(40),
          quantity: "3.000000",
          createdAt: stamp(40),
        },
      ],
    ],
    // Silver: bought with a price out of Everyday Checking, so a sale reads a gain or a loss.
    [
      "ast-0003",
      [
        {
          ...base,
          id: "ent-0003",
          kind: "BOUGHT",
          date: daysAgo(150),
          quantity: "20.000000",
          createdAt: stamp(150),
          amount: "500.0000",
          transactionId: "txn-9001",
          accountId: "acc-0001",
        },
      ],
    ],
    // Platinum, sold out into Emergency Fund: lives on the Sold list (`withSold`).
    [
      "ast-0006",
      [
        {
          ...base,
          id: "ent-0006",
          kind: "BOUGHT",
          date: daysAgo(200),
          quantity: "2.000000",
          createdAt: stamp(200),
          amount: "1800.0000",
          transactionId: "txn-9002",
          accountId: "acc-0001",
        },
        {
          ...base,
          id: "ent-0007",
          kind: "SOLD",
          date: daysAgo(12),
          quantity: "2.000000",
          createdAt: stamp(12),
          amount: "2100.0000",
          transactionId: "txn-9003",
          accountId: "acc-0002",
          costBasis: "1800.0000",
          gain: "300.0000",
        },
      ],
    ],
  ]);
  let next = 100;

  const quantityOf = (id: string): string =>
    fromMicro(
      (store.get(id) ?? []).reduce(
        (sum, entry) =>
          sum +
          (entry.kind === "BOUGHT"
            ? toMicro(entry.quantity)
            : -toMicro(entry.quantity)),
        0n,
      ),
    );

  const record = (
    id: string,
    body: {
      kind: "BOUGHT" | "SOLD";
      date: string;
      quantity: string;
      amount?: string;
      accountId?: string;
    },
  ):
    | { entry: MockMetalEntry; holdingQuantity: string }
    | { negativeOn: string; short: string } => {
    const existing = store.get(id) ?? [];
    const sale = body.kind === "SOLD";
    const cost = sale ? costOf(existing, body.quantity) : null;
    const amount =
      body.amount === undefined ? null : fromFour(toFour(body.amount));
    const number = (next += 1);
    const entry: MockMetalEntry = {
      id: `ent-${String(number).padStart(4, "0")}`,
      kind: body.kind,
      date: body.date,
      quantity: fromMicro(toMicro(body.quantity)),
      createdAt: new Date().toISOString(),
      amount,
      // A transaction only when an account was named: otherwise no money moved.
      transactionId: body.accountId ? `txn-${9100 + number}` : null,
      accountId: body.accountId ?? null,
      opening: false,
      costBasis: cost,
      gain:
        cost !== null && amount !== null
          ? fromFour(toFour(amount) - toFour(cost))
          : null,
    };
    const after = [...existing, entry];
    const shortfall = firstShortfall(after);
    if (shortfall !== null) {
      return shortfall;
    }
    store.set(id, after);
    return { entry, holdingQuantity: quantityOf(id) };
  };

  return {
    has: (id: string): boolean => store.has(id),
    quantityOf,
    /** Newest first, as the server lists them. */
    list: (id: string): MockMetalEntry[] =>
      [...(store.get(id) ?? [])].sort(
        (a, b) =>
          b.date.localeCompare(a.date) ||
          b.createdAt.localeCompare(a.createdAt),
      ),
    /** Records an entry, or says which date it would take the holding below zero on. */
    add: record,
    /** `POST /sale` on a metal: the quantity defaults to all that is held. */
    sell: (id: string, body: SaleBody) =>
      record(id, {
        kind: "SOLD",
        date: body.date,
        quantity: body.quantity ?? quantityOf(id),
        amount: body.amount,
        accountId: body.intoAccountId,
      }),
    /** `PATCH`: what was paid for the opening entry. Anything else is refused. */
    setOpeningPrice: (
      id: string,
      entryId: string,
      amount: string,
    ): MockMetalEntry | null => {
      const entry = (store.get(id) ?? []).find(
        (candidate) => candidate.id === entryId,
      );
      if (!entry || !entry.opening) {
        return null;
      }
      entry.amount = fromFour(toFour(amount));
      return entry;
    },
    remove: (
      id: string,
      entryId: string,
    ): { negativeOn: string; short: string } | null => {
      const after = (store.get(id) ?? []).filter(
        (entry) => entry.id !== entryId,
      );
      const shortfall = firstShortfall(after);
      if (shortfall !== null) {
        return shortfall;
      }
      store.set(id, after);
      return null;
    },
    /** The day a holding was last sold down to nothing, or null while it still holds something. */
    soldOutOn: (id: string): string | null => {
      const entries = store.get(id) ?? [];
      if (entries.length === 0 || toMicro(quantityOf(id)) !== 0n) {
        return null;
      }
      return (
        [...entries]
          .map((entry) => entry.date)
          .sort()
          .at(-1) ?? null
      );
    },
  };
}
