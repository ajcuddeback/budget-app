import { Account } from '../../accounts/data/account.models';
import { Debt } from './debt.models';

/**
 * **Follow the linked card** (ADR-0092, docs/features/debt-plan.md): which card accounts a
 * hand-kept card debt may follow, and which one looks like the same card.
 *
 * The same rules as the phone's `domain/follow_card.dart`, case for case. The server decides; these
 * only decide what to offer, so a stale list is refused there (`409 card-in-debt-plan`,
 * `card-has-debt`) rather than counted twice.
 *
 * A look-alike is a **suggestion the person confirms**, never a link: nothing is linked by name
 * (debt-plan.md, *The minimum is counted once*).
 */

/** A credit-card debt kept by hand, in the plan and still owing: the only kind that may follow. */
export function canFollowACard(debt: Debt): boolean {
  return (
    debt.kind === 'CREDIT_CARD' &&
    debt.balanceFromAccount !== true &&
    !debt.archived &&
    !debt.paidOffAt
  );
}

/**
 * The card accounts `debt` may follow: the household's open cards in its currency that no
 * card-backed debt reads (archived or not, as the server's unique link is) and no other debt in the
 * plan is held at.
 *
 * @param debts every debt, the archived ones included
 */
export function followCandidates(
  debt: Debt,
  accounts: readonly Account[],
  debts: readonly Debt[],
): Account[] {
  if (!canFollowACard(debt)) {
    return [];
  }
  return accounts.filter(
    (account) =>
      account.type === 'CREDIT_CARD' &&
      !account.archived &&
      account.currency === debt.currency &&
      !debts.some(
        (other) =>
          other.accountId === account.id &&
          (other.balanceFromAccount === true || (other.id !== debt.id && !other.archived)),
      ),
  );
}

/**
 * The one candidate that looks like the same card: the card the debt is held at, else the only one
 * with the same name (ignoring case, punctuation and the words *credit* and *card*) or whose last
 * four digits are in the debt's name. `null` when none, or when more than one does.
 */
export function suggestedCard(debt: Debt, candidates: readonly Account[]): Account | null {
  const held = candidates.find((account) => account.id === debt.accountId);
  if (held) {
    return held;
  }
  const alike = candidates.filter((account) => looksLike(debt, account));
  return alike.length === 1 ? alike[0] : null;
}

/**
 * The hand-kept debt that looks like `card`, for the card's row on Accounts: one that may follow it
 * and is held at it or matches its name or last four. `null` when none, or more than one does.
 *
 * @param debts every debt, the archived ones included
 */
export function handKeptLike(
  card: Account,
  accounts: readonly Account[],
  debts: readonly Debt[],
): Debt | null {
  const alike = debts.filter(
    (debt) =>
      followCandidates(debt, accounts, debts).some((account) => account.id === card.id) &&
      suggestedCard(debt, followCandidates(debt, accounts, debts))?.id === card.id,
  );
  return alike.length === 1 ? alike[0] : null;
}

function looksLike(debt: Debt, account: Account): boolean {
  const name = words(debt.name);
  if (name !== '' && name === words(account.name)) {
    return true;
  }
  const four = account.lastFour;
  return four !== null && new RegExp(`(^|\\D)${four}(\\D|$)`).test(debt.name);
}

const LEFT_OUT = new Set(['credit', 'card']);

function words(name: string): string {
  return name
    .toLowerCase()
    .split(/[^\p{L}\p{N}]+/u)
    .filter((word) => word !== '' && !LEFT_OUT.has(word))
    .join(' ');
}
