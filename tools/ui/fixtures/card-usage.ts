/**
 * Credit limits and usage for the UI harness (#64, #31 parts 1–2), written by hand.
 *
 * A *shape* fixture, as `pay-a-card.ts` is: `DemoFixtureIT` has not been taught `GET
 * /api/card-usage`, and the arithmetic below only mirrors the server's (`CreditUsage`,
 * `UsageThresholds`) closely enough for the screens to be drawn. The mock's `cardUsage` option is
 * `unsupported` by default, so every other capture is what it was.
 *
 * In `demo` mode the Travel Card's page carries its usage (318.44 of 5,000.00: 6%, no note) and
 * the household's thresholds start at 30, 50 and 90. `full` has the Travel Card owing 4,718.44 of
 * its 5,000.00 — past 90% — and a second card with a limit, so the accounts list shows the
 * household's figure.
 */

export type CardUsageMode = 'demo' | 'full' | 'unsupported';

export interface Thresholds {
  warningsOn: boolean;
  notePercent: number;
  warningPercent: number;
  highPercent: number;
}

export const DEFAULT_THRESHOLDS: Thresholds = {
  warningsOn: true,
  notePercent: 30,
  warningPercent: 50,
  highPercent: 90,
};

/** What the Travel Card owes in `full` mode: 4,400.00 more than the demo's 318.44. */
export const FULL_TRAVEL_OWED = '4718.44';

/**
 * A second card with a limit, in `full` mode: the Amex Gold that `payACard: 'demo'` lists, owing
 * its 250.00 of a 1,000.00 limit. Use the two modes together, or the list has no row for it.
 */
export const FULL_SECOND_CARD = {
  accountId: 'acc-0006',
  owed: '250.00',
  creditLimit: '1000.00',
};

function cents(amount: string): bigint {
  const negative = amount.startsWith('-');
  const [whole, fraction = ''] = amount.replace('-', '').split('.');
  const value = BigInt(whole || '0') * 100n + BigInt(`${fraction}00`.slice(0, 2));
  return negative ? -value : value;
}

function fromCents(value: bigint): string {
  const magnitude = value < 0n ? -value : value;
  const fraction = (magnitude % 100n).toString().padStart(2, '0');
  return `${value < 0n ? '-' : ''}${magnitude / 100n}.${fraction}`;
}

/** Owed ÷ limit as a four-place ratio string, worked in integers (half up is close enough here). */
function ratio(owed: bigint, limit: bigint): string {
  if (owed <= 0n) {
    return '0.0000';
  }
  const tenThousandths = (owed * 10000n * 2n + limit) / (limit * 2n);
  const whole = tenThousandths / 10000n;
  return `${whole}.${(tenThousandths % 10000n).toString().padStart(4, '0')}`;
}

/** `CreditUsage` as the server shapes it. */
export function usageOf(owed: string, creditLimit: string, thresholds: Thresholds) {
  const o = cents(owed);
  const l = cents(creditLimit);
  // Compare owed × 100 with limit × percent, exactly.
  const above = (percent: number) => o * 100n > l * BigInt(percent);
  const level = !thresholds.warningsOn
    ? 'NONE'
    : above(thresholds.highPercent)
      ? 'HIGH'
      : above(thresholds.warningPercent)
        ? 'WARNING'
        : above(thresholds.notePercent)
          ? 'NOTE'
          : 'NONE';
  return {
    currency: 'USD',
    owed,
    creditLimit,
    available: fromCents(l - o),
    utilization: ratio(o, l),
    level,
    levelPercent:
      level === 'HIGH'
        ? thresholds.highPercent
        : level === 'WARNING'
          ? thresholds.warningPercent
          : level === 'NOTE'
            ? thresholds.notePercent
            : null,
  };
}

/** The sum of two amounts, for the household's figure. */
export function plus(a: string, b: string): string {
  return fromCents(cents(a) + cents(b));
}
