import { subtractAmounts } from '../../../core/money';
import { AssetKind } from './asset.models';
import { METAL_RANGES, MetalRange } from './metal-history.models';

/**
 * A non-metal asset's dated values and the lines drawn from them (docs/features/assets.md,
 * *Value history (#102)*). Amounts are strings (ADR-0006), never parsed here.
 */

/** The same range switch as metals. */
export const VALUE_RANGES = METAL_RANGES;
export type ValueRange = MetalRange;

/** The kinds that keep dated values; metals keep Bought and Sold entries instead. */
export type ValueKind = Exclude<AssetKind, 'PRECIOUS_METAL'>;

export interface ValueEntry {
  id: string;
  value: string;
  currency: string;
  /** `YYYY-MM-DD`. */
  date: string;
  /** Where it came from: `MANUAL`, `BANK`, `INDEX` (a house price index estimate), or newer. */
  source: string;
  createdAt: string;
}

export interface CreateValueEntryRequest {
  date: string;
  value: string;
}

export interface ValuePoint {
  /** `YYYY-MM-DD`. */
  day: string;
  value: string;
}

/** One asset's line: a point only where the value changes, plus the range's start and today. */
export interface AssetValueSeries {
  assetId: string;
  name: string;
  kind: AssetKind;
  currency: string;
  points: ValuePoint[];
}

/** `GET /api/assets/{id}/value-history`. */
export type AssetValueHistory = AssetValueSeries;

/** `GET /api/assets/values/history?kind=`. */
export interface KindValueHistory {
  kind: AssetKind;
  /** The household's currency, which `total` is in. */
  currency: string;
  total: ValuePoint[];
  series: AssetValueSeries[];
}

/**
 * Turns the server's points into a **step line**: a value holds until the next point, so the line
 * goes along, then straight up or down on the day it changes. The server sends a point only where
 * the value changes; a slope between two of them would invent values nobody had.
 */
export function stepPoints(points: readonly ValuePoint[]): ValuePoint[] {
  const stepped: ValuePoint[] = [];
  for (const point of points) {
    const previous = stepped[stepped.length - 1];
    if (previous && previous.value !== point.value) {
      stepped.push({ day: point.day, value: previous.value });
    }
    stepped.push(point);
  }
  return stepped;
}

/** What a line is worth now, and how far it moved over the range; null when it has no points. */
export function lineChange(points: readonly ValuePoint[]): {
  now: string | null;
  change: string | null;
} {
  const first = points[0];
  const last = points[points.length - 1];
  return {
    now: last ? last.value : null,
    change: first && last && points.length > 1 ? subtractAmounts(last.value, first.value) : null,
  };
}
