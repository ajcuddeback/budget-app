import { compareAmounts, magnitude, sameAmount, subtractAmounts } from '../../../core/money';
import { currentPeriod, shiftPeriod } from '../../../core/period';
import {
  CurrencySpending,
  MonthFigures,
  RangeMonths,
  ReportName,
  SpendingByCategory,
} from './reports.models';

/**
 * The small decisions the Insights page makes from the server's figures. Ranges are month labels;
 * the one figure the page derives is a category's difference from the month before, exact, from
 * two figures the server computed (ADR-0022, as `subtractAmounts` says).
 */

/**
 * The last `months` months, ending with the current one, **by the device's own date**.
 *
 * The device is the only party that knows the member's local "today", which is why the server
 * supplies no default (decision 10).
 */
export function lastMonths(
  months: RangeMonths,
  today: Date = new Date(),
): {
  from: string;
  to: string;
} {
  const to = currentPeriod(today);
  return { from: shiftPeriod(to, -(months - 1)), to };
}

/**
 * The month "Compared with the month before" is about: the last complete one. A month in progress
 * set against a whole one says nothing, so the current month is never compared.
 */
export function lastCompleteMonth(today: Date = new Date()): string {
  return shiftPeriod(currentPeriod(today), -1);
}

/** The month in the range the server says is not finished, or `null` when every one is. */
export function unfinishedMonth(months: readonly MonthFigures[]): string | null {
  return months.find((month) => !month.complete)?.period ?? null;
}

/** The figure the tallest bar stands for: the largest income or spending in the range. */
export function largestFigure(months: readonly MonthFigures[]): string {
  let largest = '0';
  for (const month of months) {
    for (const figure of [month.income, month.spending]) {
      if ((compareAmounts(figure, largest) ?? -1) > 0) {
        largest = figure;
      }
    }
  }
  return largest;
}

export type Movement = 'less' | 'more' | 'same';

/** One category against the month before: how much less or more, never a percentage. */
export interface ComparedRow {
  readonly id: string;
  readonly name: string;
  readonly spending: string;
  readonly movement: Movement;
  /** The size of the difference, unsigned; the movement says which way. */
  readonly difference: string;
}

/**
 * "Compared with the month before", or `null` when it must not be shown. Only a report of exactly
 * the last complete month, that the server also calls complete, is compared; anything else (the
 * current month, a month the server still counts as open) is refused here, not trusted.
 */
export function comparedRows(
  report: SpendingByCategory | null,
  currency: string,
  today: Date = new Date(),
): readonly ComparedRow[] | null {
  const month = lastCompleteMonth(today);
  if (!report?.complete || report.from !== month || report.to !== month) {
    return null;
  }
  const figures: CurrencySpending | undefined = report.currencies.find(
    (one) => one.currency === currency,
  );
  if (!figures || figures.categories.length === 0) {
    return null;
  }
  return figures.categories.flatMap((row) => {
    const difference = subtractAmounts(row.spending, row.comparedSpending);
    if (difference === null) {
      return [];
    }
    const order = compareAmounts(difference, '0') ?? 0;
    const movement: Movement = sameAmount(difference, '0') ? 'same' : order < 0 ? 'less' : 'more';
    return [
      {
        id: row.categoryId,
        name: row.name,
        spending: row.spending,
        movement,
        difference: magnitude(difference),
      },
    ];
  });
}

/** The file name the server would give, built from the report and the two periods only. */
export function csvFileName(report: ReportName, from: string, to: string): string {
  return `budget-owl-${report}-${from}-${to}.csv`;
}

/** How many category rows show before "Show all". Six fit a phone. */
export const VISIBLE_CATEGORIES = 6;
