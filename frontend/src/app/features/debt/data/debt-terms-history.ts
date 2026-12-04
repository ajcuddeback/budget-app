import { sameAmount } from '../../../core/money';
import { MessageKey } from '../../../core/i18n/messages';
import { TermsHistoryRow, TermsWords, arrow } from '../../../shared/terms-history';
import { DebtTermsRow } from './debt-history.models';
import { UpdateDebtRequest } from './debt.models';

/**
 * A debt's history of terms as the Terms tab lists it: **newest first**, each row saying only what
 * changed against the row before it (ADR-0056).
 *
 * The server sends the rows oldest first, which is the order the comparison runs in; the list is
 * reversed at the end. The first row has no month and no row before it, so it says what the debt
 * started with. Nothing here adds or subtracts an amount — figures are shown as the server sent
 * them (ADR-0006).
 */
export function debtTermsHistory(
  rows: readonly DebtTermsRow[],
  words: TermsWords,
): TermsHistoryRow[] {
  return rows
    .map((row, index): TermsHistoryRow => {
      const before = index === 0 ? null : rows[index - 1];
      return {
        id: row.id,
        from:
          row.effectiveMonth === null
            ? words.t('terms.fromStart')
            : words.t('terms.fromDate', { date: words.formatMonth(row.effectiveMonth) }),
        changes: debtChanges(before, row, words),
        // The first row has always applied; the server refuses to remove it, so it has no button.
        removable: index > 0 && row.effectiveMonth !== null,
      };
    })
    .reverse();
}

/** The four optional per-payment and monthly figures: an absent one and a zero are both "none". */
const OPTIONAL_AMOUNTS = [
  ['escrowPerPayment', 'terms.field.escrow'],
  ['insurancePerPayment', 'terms.field.insurance'],
  ['feesPerPayment', 'terms.field.fees'],
  ['extraPerMonth', 'terms.field.extra'],
] as const;

/**
 * The fields that differ between a row and the one before it, worded as *"escrow $600.00 →
 * $650.00"*. With no row before it (`before` is `null`) the row's own figures are listed instead,
 * leaving out the ones that are none.
 */
export function debtChanges(
  before: DebtTermsRow | null,
  row: DebtTermsRow,
  words: TermsWords,
): string[] {
  const money = (amount: string | null) => words.formatMoney(amount, row.currency);
  const none = words.t('terms.none');
  const optional = (amount: string | null): string =>
    amount === null || sameAmount(amount, '0') ? none : money(amount);
  const rate = (apr: string | null): string =>
    apr === null
      ? words.t('terms.solved')
      : words.t('terms.value.rate', { rate: words.formatRate(apr) });
  const count = (months: number | null): string => (months === null ? none : String(months));
  const term = (months: number | null): string =>
    months === null ? none : words.t('terms.value.months', { count: months });
  const month = (period: string | null): string =>
    period === null ? none : words.formatMonth(period);

  // [label, old, new] in the order a statement lists them. Compared as the strings that will be
  // shown, so "no change" means nothing a reader could see changed (`600` and `600.0000` agree).
  const fields: [MessageKey, string | null, string][] = [
    ['terms.field.apr', before === null ? null : rate(before.apr), rate(row.apr)],
    [
      'terms.field.minimum',
      before === null ? null : money(before.minimumPayment),
      money(row.minimumPayment),
    ],
    [
      'terms.field.payment',
      before === null ? null : optional(before.payment),
      optional(row.payment),
    ],
    [
      'terms.field.monthsLeft',
      before === null ? null : count(before.monthsLeft),
      count(row.monthsLeft),
    ],
    [
      'terms.field.payoffMonth',
      before === null ? null : month(before.payoffMonth),
      month(row.payoffMonth),
    ],
    [
      'terms.field.originalTerm',
      before === null ? null : term(before.originalTermMonths),
      term(row.originalTermMonths),
    ],
    ...OPTIONAL_AMOUNTS.map(([field, label]): [MessageKey, string | null, string] => [
      label,
      before === null ? null : optional(before[field]),
      optional(row[field]),
    ]),
  ];

  const items: string[] = [];
  for (const [label, old, now] of fields) {
    const name = words.t(label);
    if (old === null) {
      // Nothing before: list what the row has, and skip what it does not.
      if (now !== none) {
        items.push(`${name} ${now}`);
      }
    } else if (old !== now) {
      items.push(`${name} ${arrow(words, old, now)}`);
    }
  }
  return items;
}

/**
 * Whether a patch carries a change to a field a debt dates, so it needs "From which month?".
 *
 * Read from the patch the form built rather than from the form, so it can never disagree with
 * what is about to be sent: a field is dated exactly when the patch mentions it.
 */
export function debtPatchChangesTerms(patch: UpdateDebtRequest): boolean {
  return (
    'apr' in patch ||
    'minimumPayment' in patch ||
    'payment' in patch ||
    'monthsLeft' in patch ||
    'payoffMonth' in patch ||
    'originalTermMonths' in patch ||
    'escrowPerPayment' in patch ||
    'insurancePerPayment' in patch ||
    'feesPerPayment' in patch ||
    'extraPerMonth' in patch
  );
}
