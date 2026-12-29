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
  return (
    offered &&
    (loggedThisMonth === null || loggedThisMonth === undefined || mayBeOnTheLoan(loggedThisMonth))
  );
}

/**
 * Whether the payment beside the box only *may* be this one (`mayBe`, 0.8.3): the server holds the
 * loan's payment back and asks in Needs you, so the box starts as it would with nothing logged and
 * the screen says "This may already be on the loan" rather than unticking it as a fact.
 */
export function mayBeOnTheLoan(logged: unknown): boolean {
  return (
    typeof logged === 'object' && logged !== null && (logged as { mayBe?: unknown }).mayBe === true
  );
}

/**
 * The payment known to be on the loan beside the box, or `null`: the one a tick past "already
 * logged" is a second payment against (`secondDebtPayment`). One that only may be is never that.
 */
export function knownOnTheLoan<T>(logged: T | null | undefined): T | null {
  return logged === null || logged === undefined || mayBeOnTheLoan(logged) ? null : logged;
}

/**
 * The debt "Also record it against {debt}" names, when the box applies to this bill: the server's
 * `debtPrompt` (#176, L6), which is false for a debt held at a card (Pay a card pays it) and for
 * one paid off, archived or in another currency. A server a release behind leaves it out; the bill
 * naming a debt is all it says then.
 */
export function debtBoxDebt(bill: {
  debtName?: string | null;
  debtPrompt?: boolean | null;
}): string | null {
  const name = bill.debtName ?? null;
  return (bill.debtPrompt ?? name !== null) ? name : null;
}

/** The card a bill is paid through, for *Pay a card*. */
export interface PaysCard {
  id: string;
  name: string;
}

/**
 * The card a bill's debt is paid through, or `null`: a debt held at a card (`Debt.accountId` names
 * a `CREDIT_CARD` account), or a card the plan reads from its account (`balanceFromAccount`). The
 * server refuses to record such a bill's payment from an account (`pay-the-card`, #176 G3): *Pay a
 * card* pays the card and marks the bill. Read from what the page already has (the bill's
 * `debtId`, the debts list, the accounts list); a debt or card the page cannot see is `null`, and
 * the sheet then offers *Paid from* as before.
 */
export function debtPaysCard(
  bill: { debtId?: string | null },
  debts: readonly { id: string; accountId: string | null; balanceFromAccount?: boolean }[],
  accounts: readonly { id: string; name: string; type: string }[],
): PaysCard | null {
  const debt = bill.debtId ? debts.find((one) => one.id === bill.debtId) : undefined;
  const held = debt?.accountId ? accounts.find((one) => one.id === debt.accountId) : undefined;
  if (!held || (held.type !== 'CREDIT_CARD' && !debt?.balanceFromAccount)) {
    return null;
  }
  return { id: held.id, name: held.name };
}
