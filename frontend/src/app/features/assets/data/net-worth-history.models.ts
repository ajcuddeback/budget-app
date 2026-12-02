/** `GET /api/net-worth/history` (docs/features/net-worth-history.md). Amounts are decimal strings. */

export const HISTORY_RANGES = ['3m', '1y', 'all'] as const;
export type HistoryRange = (typeof HISTORY_RANGES)[number];

export interface NetWorthHistoryPoint {
  /** `YYYY-MM-DD`, in the instance time zone. */
  day: string;
  netWorth: string;
  assets: string;
  accounts: string;
  debts: string;
}

export interface NetWorthHistory {
  currency: string;
  /** The first day every part could be rebuilt, or null. */
  startsOn: string | null;
  /** The item whose first record sets it, or null. */
  startsWith: { part: 'ASSET' | 'ACCOUNT' | 'DEBT'; name: string } | null;
  /** Oldest first. A day before the start is absent, not zero. */
  points: NetWorthHistoryPoint[];
  /** The breakdown by type, of the last point only. */
  parts: { part: 'ASSET' | 'ACCOUNT' | 'DEBT'; type: string; amount: string }[];
}

/** One month's last point: what the chart plots and the table lists. */
export interface MonthEnd {
  /** `YYYY-MM`. */
  month: string;
  netWorth: string;
}

/**
 * Each month's last point, oldest first. The line chart places points on a month axis, and the
 * server's daily points (`3m`, `1y`) would otherwise stack up in one month. Picks; never computes.
 */
export function monthEnds(points: readonly NetWorthHistoryPoint[]): MonthEnd[] {
  const ends: MonthEnd[] = [];
  for (const point of points) {
    const month = point.day.slice(0, 7);
    const entry = { month, netWorth: point.netWorth };
    if (ends.length > 0 && ends[ends.length - 1].month === month) {
      ends[ends.length - 1] = entry;
    } else {
      ends.push(entry);
    }
  }
  return ends;
}

/**
 * The points as the chart takes them: each placed by its own day, exactly as the server returned
 * it (every day for `3m` and `1y`, month ends and today for `all`). `label` writes the day for an
 * axis end, already in the viewer's locale.
 */
export function chartPoints(
  points: readonly NetWorthHistoryPoint[],
  label: (day: string) => string,
): { month: string; day: string; label: string; amount: string }[] {
  return points.map((point) => ({
    month: point.day.slice(0, 7),
    day: point.day,
    label: label(point.day),
    amount: point.netWorth,
  }));
}
