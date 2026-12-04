import { sameAmount } from '../../../core/money';
import { TermsHistoryRow, TermsWords, arrow } from '../../../shared/terms-history';
import { BillTermsRow } from './bills.models';

/**
 * A bill's amount history as the dialog lists it: **newest first**, each row saying only what
 * changed against the row before it (ADR-0056).
 *
 * The server sends the rows oldest first, which is the order the comparison runs in; the list is
 * reversed at the end. The first row has no date and no row before it, so it says what the bill
 * started as. Nothing here adds or subtracts an amount — figures are shown as the server sent
 * them (ADR-0006).
 */
export function billTermsHistory(
  rows: readonly BillTermsRow[],
  words: TermsWords,
): TermsHistoryRow[] {
  return rows
    .map((row, index): TermsHistoryRow => {
      const before = index === 0 ? null : rows[index - 1];
      return {
        id: row.id,
        from:
          row.effectiveFrom === null
            ? words.t('terms.fromStart')
            : words.t('terms.fromDate', { date: words.formatDate(row.effectiveFrom) }),
        changes: before === null ? startingTerms(row, words) : billChanges(before, row, words),
        // The first row has always applied; the server refuses to remove it, so it has no button.
        removable: index > 0 && row.effectiveFrom !== null,
      };
    })
    .reverse();
}

function startingTerms(row: BillTermsRow, words: TermsWords): string[] {
  const items = [words.formatMoney(row.expectedAmount, row.currency)];
  if (row.amountVaries && row.tolerance !== null) {
    items.push(
      words.t('terms.bill.varies', { tolerance: words.formatMoney(row.tolerance, row.currency) }),
    );
  }
  return items;
}

/** The fields that differ between two rows, worded; empty when nothing a bill dates moved. */
export function billChanges(before: BillTermsRow, row: BillTermsRow, words: TermsWords): string[] {
  const money = (amount: string) => words.formatMoney(amount, row.currency);
  const items: string[] = [];
  if (!sameAmount(before.expectedAmount, row.expectedAmount)) {
    items.push(arrow(words, money(before.expectedAmount), money(row.expectedAmount)));
  }
  if (!before.amountVaries && row.amountVaries) {
    items.push(words.t('terms.bill.varies', { tolerance: money(row.tolerance ?? '') }));
  } else if (before.amountVaries && !row.amountVaries) {
    items.push(words.t('terms.bill.fixed'));
  } else if (
    before.amountVaries &&
    row.amountVaries &&
    !sameAmount(before.tolerance ?? '', row.tolerance ?? '')
  ) {
    items.push(
      words.t('terms.bill.toleranceChange', {
        from: money(before.tolerance ?? ''),
        to: money(row.tolerance ?? ''),
      }),
    );
  }
  return items;
}

/** Whether a patch carries a change to the fields a bill dates, so it needs "From when?". */
export function billPatchChangesAmount(patch: {
  expectedAmount?: string;
  amountVaries?: boolean;
  tolerance?: string;
}): boolean {
  return (
    patch.expectedAmount !== undefined ||
    patch.amountVaries !== undefined ||
    patch.tolerance !== undefined
  );
}
