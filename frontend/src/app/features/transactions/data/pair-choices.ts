import { Transaction } from './transaction.models';

/**
 * The hand pairing's list, "This is a transfer…" (file-import.md rule 12, as amended by ADR-0082
 * on 2026-12-30). Pure, so each rule is tested once; the phone's `pair_choices.dart` is the same.
 *
 * - **Only rows that could be the other half**: not this row, another account, not already a leg,
 *   not a balance correction, the other way round. Those are the pair's own rules, not a guess. A
 *   row in another currency stays listed: a transfer may cross currencies (ADR-0033).
 * - **A synced row lists its likely other half first**, tagged *Same amount*: equal and opposite
 *   in the same currency, synced too, nearest date first (so those within the matcher's five days
 *   lead, then the ones further out). Then everything else in ledger order.
 * - **A typed or imported row is never ranked**: nothing suggests a partner for it (rule 12).
 * - **Nothing is ever chosen** here. The person picks.
 */
export interface PairChoice {
  readonly row: Transaction;
  /** Equal and opposite, listed first. Never preselected. */
  readonly sameAmount: boolean;
}

function outgoing(transaction: Transaction): boolean {
  return transaction.amount.trimStart().startsWith('-');
}

/** The amount's size at scale 4, so `612.4` and `-612.4000` agree. Read as text, never a float. */
function size(amount: string): string {
  const unsigned = amount.trim().replace(/^[-+]/, '');
  const [whole, fraction = ''] = unsigned.split('.');
  return `${whole.replace(/^0+(?=\d)/, '')}.${fraction.padEnd(4, '0').slice(0, 4)}`;
}

function daysApart(one: string, other: string): number {
  return Math.abs(Date.parse(`${one}T00:00:00Z`) - Date.parse(`${other}T00:00:00Z`)) / 86_400_000;
}

/** Whether the pair would accept these two rows as a transfer's two legs. */
export function couldPair(row: Transaction, candidate: Transaction): boolean {
  return (
    candidate.id !== row.id &&
    candidate.accountId !== row.accountId &&
    !candidate.transfer &&
    candidate.balanceCorrection !== true &&
    outgoing(candidate) !== outgoing(row)
  );
}

/** Equal and opposite, in one currency: the other half's amount exactly. */
export function sameAmount(row: Transaction, candidate: Transaction): boolean {
  return candidate.currency === row.currency && size(candidate.amount) === size(row.amount);
}

/**
 * @param candidates the ledger page under the person's filter, as the server sent it
 * @param suggestions `GET /api/bank-pairs/rows/{id}/suggestions`, already narrowed to the filter;
 *     empty from a server a release behind, when the page's own rows are read the same way
 */
export function pairChoices(
  row: Transaction,
  candidates: readonly Transaction[],
  suggestions: readonly Transaction[] = [],
): readonly PairChoice[] {
  const listed = candidates.filter((candidate) => couldPair(row, candidate));
  if (row.synced !== true) {
    return listed.map((candidate) => ({ row: candidate, sameAmount: false }));
  }
  const first = new Map<string, Transaction>();
  for (const candidate of [...suggestions, ...listed]) {
    if (
      couldPair(row, candidate) &&
      candidate.synced === true &&
      sameAmount(row, candidate) &&
      !first.has(candidate.id)
    ) {
      first.set(candidate.id, candidate);
    }
  }
  const ranked = [...first.values()].sort(
    (one, other) =>
      daysApart(row.date, one.date) - daysApart(row.date, other.date) ||
      one.date.localeCompare(other.date) ||
      one.id.localeCompare(other.id),
  );
  return [
    ...ranked.map((candidate) => ({ row: candidate, sameAmount: true })),
    ...listed
      .filter((candidate) => !first.has(candidate.id))
      .map((candidate) => ({ row: candidate, sameAmount: false })),
  ];
}
