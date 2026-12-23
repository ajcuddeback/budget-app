/**
 * How much of a credit limit is used (docs/features/money-flow.md, "Credit limits and usage";
 * #64, #31). One shape wherever usage appears: a card's page, the accounts list, a debt's page and
 * the household's total. Every figure is worked out by the server; the client only words it.
 */

/** A level the server knows; anything else is treated as `NONE`. */
export type UsageLevel = 'NONE' | 'NOTE' | 'WARNING' | 'HIGH';

export interface CreditUsage {
  currency: string;
  /** What is owed, positive while it owes, negative in credit. */
  owed: string;
  creditLimit: string;
  /** The limit less what is owed: negative when over the limit. */
  available: string;
  /** Owed ÷ limit to four places (`"0.3450"`), above 1 when over the limit. */
  utilization: string;
  level: UsageLevel | string;
  /** The threshold `level` is above, a whole percentage, or `null` for `NONE`. */
  levelPercent: number | null;
}

/** When the household's notes appear: whole percentages of a limit, each above the last. */
export interface UsageThresholds {
  warningsOn: boolean;
  notePercent: number;
  warningPercent: number;
  highPercent: number;
}

/** `GET /api/card-usage`. */
export interface HouseholdCardUsage {
  thresholds: UsageThresholds;
  /** Every card with a limit, archived ones marked. */
  cards: { accountId: string; archived: boolean; usage: CreditUsage }[];
  /** One per currency, open cards only, the household's base currency first. Never summed. */
  totals: { usage: CreditUsage; cardCount: number }[];
}

export const DEFAULT_THRESHOLDS: UsageThresholds = {
  warningsOn: true,
  notePercent: 30,
  warningPercent: 50,
  highPercent: 90,
};

/** The level, read defensively: a value this client does not know is no note at all. */
export function usageLevel(usage: CreditUsage): UsageLevel {
  return usage.level === 'NOTE' || usage.level === 'WARNING' || usage.level === 'HIGH'
    ? usage.level
    : 'NONE';
}

/** True when what is owed is more than the limit. */
export function overLimit(usage: CreditUsage): boolean {
  return usage.available.trim().startsWith('-');
}

/** A whole percentage as the ratio `formatPercent` takes: `30` → `"0.3"`. Geometry, never money. */
export function percentRatio(percent: number): string {
  return `${percent / 100}`;
}
