/**
 * Whether "Also record it against {debt}" starts ticked: the one rule every place a bill can be
 * marked paid uses (Bills, a bill's Use a transaction, the weekly check-in), so the same bill is
 * never paid down from one screen and not from another (#176).
 *
 * Ticked whenever the bill pays a debt, unless a payment was already logged on that debt in the
 * bill's month: that one may be this very payment, so the person decides.
 *
 * @param offered whether the bill pays a debt the box can record against
 * @param loggedThisMonth the payment the server says is already logged that month, if any
 */
export function debtBoxTicked(offered: boolean, loggedThisMonth: unknown): boolean {
  return offered && (loggedThisMonth === null || loggedThisMonth === undefined);
}
