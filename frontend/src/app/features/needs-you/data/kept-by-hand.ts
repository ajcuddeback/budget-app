import { PaysCard, debtBoxDebt, debtPaysCard } from '../../../core/debt-box';
import { currentDate, shiftDate } from '../../../core/period';
import { Account } from '../../accounts/data/account.models';
import { Bill, BillOccurrence } from '../../bills/data/bills.models';

/** How far ahead a bill kept by hand is asked about. */
export const KEPT_DAYS_AHEAD = 7;

/**
 * A bill occurrence the bank will never settle (`bank-connections.md`, *Redesign (A)*, kind 5): due,
 * not paid, paid from an account with no bank link, or from none.
 */
export interface KeptByHand {
  bill: Bill;
  occurrence: BillOccurrence;
  /** The open account in the bill's currency "Mark paid" records from; null asks for one. */
  account: Account | null;
  /** A debt paid through a card: the sheet offers *Pay a card* in place of *Paid from*. */
  paysCard: PaysCard | null;
}

export function keptKey(item: { bill: Bill; occurrence: BillOccurrence }): string {
  return `${item.bill.id}:${item.occurrence.dueDate}`;
}

/**
 * The bills kept by hand that are due: overdue, or due within {@link KEPT_DAYS_AHEAD} days of
 * `today`, oldest first. A bill naming a linked account is the statement matcher's to settle, so it
 * is not here. A paid-from account that is not open (archived, or not in this read) counts as none.
 */
export function keptByHand(
  bills: readonly Bill[],
  accounts: readonly Account[],
  today: string,
  debts: Parameters<typeof debtPaysCard>[1] = [],
): KeptByHand[] {
  const last = shiftDate(today, KEPT_DAYS_AHEAD);
  const items: KeptByHand[] = [];
  for (const bill of bills) {
    if (!bill.active || bill.ended) {
      continue;
    }
    const named = accounts.find((one) => one.id === bill.paidFromAccountId && !one.archived);
    if (named?.bank) {
      continue;
    }
    for (const occurrence of bill.occurrences) {
      const due =
        occurrence.status === 'DUE' &&
        !occurrence.beforeStart &&
        !occurrence.afterEnd &&
        (occurrence.overdue || (occurrence.dueDate >= today && occurrence.dueDate <= last));
      if (due) {
        items.push({
          bill,
          occurrence,
          account: named && named.currency === bill.currency ? named : null,
          paysCard: debtBoxDebt(bill) === null ? debtPaysCard(bill, debts, accounts) : null,
        });
      }
    }
  }
  const seen = new Set<string>();
  return items
    .filter((item) => !seen.has(keptKey(item)) && seen.add(keptKey(item)))
    .sort(
      (a, b) =>
        a.occurrence.dueDate.localeCompare(b.occurrence.dueDate) ||
        a.bill.name.localeCompare(b.bill.name),
    );
}

/** Where *Not yet* is remembered on this device: `{billId}:{dueDate}` → the day it was said. */
export const NOT_YET_KEY = 'budgetowl.needsYou.notYet';

/** What *Not yet* hid today, on this device. Unreadable storage hides nothing. */
export function readNotYet(): Record<string, string> {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(NOT_YET_KEY) ?? '{}');
    return stored && typeof stored === 'object' ? pruned(stored as Record<string, string>) : {};
  } catch {
    return {};
  }
}

/** Only today's answers are kept: tomorrow each is asked again. */
export function pruned(said: Readonly<Record<string, unknown>>): Record<string, string> {
  const today = currentDate();
  return Object.fromEntries(Object.entries(said).filter(([, day]) => day === today)) as Record<
    string,
    string
  >;
}
