import { addAmounts, subtractAmounts } from '../../../core/money';
import { Metal } from './asset.models';

/** `GET /api/assets/metals/history` (docs/features/assets.md, *Value history*). Amounts are strings. */

export const METAL_RANGES = ['1w', '1m', '3m', '1y', 'all'] as const;
export type MetalRange = (typeof METAL_RANGES)[number];

export type MetalResolution = 'readings' | 'four-hourly' | 'daily' | 'weekly' | 'monthly';

export interface MetalPoint {
  /** The reading's own instant (ISO 8601). */
  at: string;
  value: string;
}

export interface MetalSeries {
  metal: Metal;
  /** Oldest first. Empty for a metal held with no stored price. */
  points: MetalPoint[];
}

export interface MetalHistory {
  resolution: MetalResolution;
  /** False when the administrator has live prices off: only the stored daily prices are used. */
  livePrices: boolean;
  /** The spot price's currency (USD), not the household's. */
  currency: string;
  series: MetalSeries[];
}

/** One metal's row under the chart: what it is worth now and how far it moved over the range. */
export interface MetalChange {
  metal: Metal;
  /** The last point's value, or null with no price. */
  now: string | null;
  /** Last less first, or null when the line has fewer than two points. */
  change: string | null;
}

/**
 * Per-metal change over the range, and the total of the changes.
 *
 * Display arithmetic on figures the server computed (ADR-0022): a difference of two points, and a
 * sum of those differences. The total's `now` is the sum of every metal's last value.
 */
export function changes(series: readonly MetalSeries[]): {
  rows: MetalChange[];
  total: { now: string | null; change: string | null };
} {
  const rows = series.map((line): MetalChange => {
    const first = line.points[0];
    const last = line.points[line.points.length - 1];
    return {
      metal: line.metal,
      now: last ? last.value : null,
      change:
        first && last && line.points.length > 1 ? subtractAmounts(last.value, first.value) : null,
    };
  });
  const nows = rows.flatMap((row) => (row.now === null ? [] : [row.now]));
  const moves = rows.flatMap((row) => (row.change === null ? [] : [row.change]));
  return {
    rows,
    total: {
      now: nows.length === 0 ? null : addAmounts(nows),
      change: moves.length === 0 ? null : addAmounts(moves),
    },
  };
}

/** A figure with its sign said: a rise gets an explicit plus, so direction never rests on colour. */
export function signed(amount: string, formatted: string): string {
  return amount.startsWith('-') || /^0(\.0+)?$/.test(amount) ? formatted : `+${formatted}`;
}

/** Bought or sold. */
export type MetalEntryKind = 'BOUGHT' | 'SOLD';

export interface MetalEntry {
  id: string;
  kind: MetalEntryKind;
  /** `YYYY-MM-DD`. */
  date: string;
  quantity: string;
  createdAt: string;
  /** What was paid or received; `null` with no price (an old entry, or one left blank). */
  amount: string | null;
  /** The ledger transaction this entry recorded, and its account; both `null`: no money moved. */
  transactionId: string | null;
  accountId: string | null;
  /** The entry the holding was created with: shown as "Owned before", never as a purchase. */
  opening: boolean;
  /** On a sale: the average cost of what was sold and the gain, `null` unless the cost is known. */
  costBasis: string | null;
  gain: string | null;
}

/** The entry just recorded, with the holding's quantity after it. */
export interface RecordedMetalEntry extends MetalEntry {
  holdingQuantity: string;
}

export interface CreateMetalEntryRequest {
  kind: MetalEntryKind;
  date: string;
  quantity: string;
  /** Add more (BOUGHT only): what was paid, and the account the money left. */
  amount?: string;
  fromAccountId?: string;
}
