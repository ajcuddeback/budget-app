import { compareAmounts, isAmount } from '../../../core/money';
import { BankLeg } from './bank.models';

const DATE = /^\d{4}-\d{2}-\d{2}$/;

/** `out` leaves the account, `in` arrives. `amount` is the unsigned figure typed in the form. */
export function leg(
  account: { id: string; name: string; bank?: unknown } | null | undefined,
  direction: 'in' | 'out',
  amount: string,
  date: string,
): BankLeg | null {
  const figure = amount.trim();
  if (!account || !isAmount(figure) || figure.startsWith('-') || !DATE.test(date)) {
    return null;
  }
  if (compareAmounts(figure, '0') === 0) {
    return null;
  }
  return {
    accountId: account.id,
    accountName: account.name,
    linked: account.bank !== undefined && account.bank !== null,
    amount: direction === 'out' ? `-${figure}` : figure,
    date,
  };
}

/**
 * The legs of one action, or none while any of them is not yet complete, or when no account in
 * them is linked: then the bank can have nothing to offer, nothing is asked and Save is not held.
 */
export function legsOf(...legs: readonly (BankLeg | null)[]): BankLeg[] {
  const complete = legs.every((one) => one !== null) ? (legs as BankLeg[]) : [];
  return complete.some((one) => one.linked) ? complete : [];
}
