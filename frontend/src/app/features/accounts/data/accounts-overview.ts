import { compareAmounts } from '../../../core/money';
import type { IconName } from '../../../shared/components/icons.generated';
import type { BankConnection } from '../../bank/data/bank.models';
import type { Debt, DebtType } from '../../debt/data/debt.models';
import { orderedByName } from './account-grouping';
import { Account, AccountType } from './account.models';

/** The `app-icon` an account type is drawn with (`design/icons/`, accounts.md *Redesign (A)*). */
export const ACCOUNT_ICON: Readonly<Record<AccountType, IconName>> = {
  CHECKING: 'bank',
  SAVINGS: 'piggy',
  CREDIT_CARD: 'card',
  CASH: 'wallet',
  INVESTMENT: 'chart',
};

const DEBT_ICON: Readonly<Record<DebtType, IconName>> = {
  CREDIT_CARD: 'card',
  LINE_OF_CREDIT: 'card',
  CAR_LOAN: 'car',
  STUDENT_LOAN: 'bulb',
  MORTGAGE: 'house',
  PERSONAL_LOAN: 'coins',
  MEDICAL: 'heart',
  OTHER: 'receipt',
};

/** An unknown type (a newer server's) is drawn as a wallet. */
export function accountIcon(type: string): IconName {
  return ACCOUNT_ICON[type as AccountType] ?? 'wallet';
}

/** An unknown type (a newer server's) is drawn as a receipt. */
export function debtIcon(type: string): IconName {
  return DEBT_ICON[type as DebtType] ?? 'receipt';
}

/** Which small actions a kept-by-hand row offers (accounts.md, *Redesign (A)*). */
export interface HandActions {
  pay: boolean;
  importStatement: boolean;
  updateBalance: boolean;
}

export function handActions(type: string): HandActions {
  return {
    pay: type === 'CREDIT_CARD',
    importStatement: type === 'CHECKING' || type === 'CREDIT_CARD',
    updateBalance: type === 'SAVINGS' || type === 'CASH',
  };
}

/** One row of *What you owe*: the debt and where its balance comes from. */
export interface OwedRow {
  debt: Debt;
  fromBank: boolean;
  estimate: boolean;
}

export interface AccountGroups {
  linked: readonly Account[];
  byHand: readonly Account[];
  owed: readonly OwedRow[];
}

/**
 * The three groups of the Accounts tab. Every open account lands in exactly one of *Linked* or
 * *Kept by hand*. A debt is listed under *What you owe* unless its balance is an open account's
 * ledger (a card added to the plan from its page): that card is already a row above, so it is not
 * shown twice.
 */
export function groupAccounts(
  accounts: readonly Account[],
  debts: readonly Debt[],
  connections: readonly BankConnection[],
): AccountGroups {
  const open = accounts.filter((account) => !account.archived);
  const openIds = new Set(open.map((account) => account.id));
  const bankDebtIds = new Set(
    connections.flatMap((connection) => (connection.loans ?? []).map((loan) => loan.debtId)),
  );
  const owed = debts
    .filter((debt) => !debt.archived)
    .filter((debt) => !(debt.balanceFromAccount && debt.accountId && openIds.has(debt.accountId)))
    .filter((debt) => (compareAmounts(debt.balance, '0') ?? 1) > 0)
    .map((debt) => ({
      debt,
      fromBank: bankDebtIds.has(debt.id),
      estimate: debt.balanceSource === 'ESTIMATED',
    }));
  return {
    linked: open.filter((account) => !!account.bank),
    byHand: open.filter((account) => !account.bank),
    owed,
  };
}

/** The `bankName` of the link that feeds an account, from `GET /api/bank-connections`. */
export function bankNameOf(
  accountId: string,
  connections: readonly BankConnection[],
): string | null {
  for (const connection of connections) {
    const link = connection.links.find((one) => one.accountId === accountId);
    if (link) {
      return link.bankName;
    }
  }
  return null;
}

/** The newest `bank.lastSyncedAt` of the linked accounts, or `null` before any check. */
export function newestSync(linked: readonly Account[]): string | null {
  let newest: string | null = null;
  for (const account of linked) {
    const at = account.bank?.lastSyncedAt;
    if (at && (newest === null || at > newest)) {
      newest = at;
    }
  }
  return newest;
}

/** The soonest scheduled check across connections, or `null` when none will run. */
export function soonestCheck(connections: readonly BankConnection[]): string | null {
  let soonest: string | null = null;
  for (const connection of connections) {
    const at = connection.nextCheckAt;
    if (at && (soonest === null || at < soonest)) {
      soonest = at;
    }
  }
  return soonest;
}

/** The connections *Check now* asks: those with a linked account. */
export function connectionsToCheck(
  connections: readonly BankConnection[],
): readonly BankConnection[] {
  return connections.filter((connection) => connection.links.length > 0);
}

/** What the currency card says beside the server's figure. Nothing here is a sum. */
export interface CurrencyCard {
  /** Open accounts in the base currency. */
  count: number;
  /** Open accounts in any other currency, by name, in list order. */
  apart: readonly string[];
}

export function currencyCard(accounts: readonly Account[], base: string): CurrencyCard {
  const open = accounts.filter((account) => !account.archived);
  return {
    count: open.filter((account) => account.currency === base).length,
    apart: open.filter((account) => account.currency !== base).map((account) => account.name),
  };
}

/** The part of I18nService {@link shortDay} needs. */
interface DayFormatter {
  formatMonthDay(month: number, day: number): string;
  formatDate(day: string): string;
}

/**
 * "Aug 9" this year; with the year when it is older, so an old date never reads as new. The *By
 * hand* chips of an account and of a debt.
 */
export function shortDay(day: string, i18n: DayFormatter, now: Date = new Date()): string {
  const [year, month, date] = day.split('-').map(Number);
  return year === now.getFullYear() ? i18n.formatMonthDay(month, date) : i18n.formatDate(day);
}

/**
 * The Accounts list's tabs (0.9.1, owner request 2), in this order. Every account type and every
 * debt type lands in exactly one (accounts.md, *Tabs by type*):
 *
 * - `cash`: `CHECKING`, `SAVINGS`, `CASH`, and any type this client does not know yet.
 * - `cards`: `CREDIT_CARD` accounts, and a revolving debt (`CREDIT_CARD`, `LINE_OF_CREDIT`) with no
 *   open card account standing for it.
 * - `loans`: every installment debt (`CAR_LOAN`, `STUDENT_LOAN`, `MORTGAGE`, `PERSONAL_LOAN`,
 *   `MEDICAL`, `OTHER`).
 * - `investments`: `INVESTMENT` accounts.
 */
export type AccountTab = 'cash' | 'cards' | 'loans' | 'investments';

export const ACCOUNT_TABS: readonly AccountTab[] = ['cash', 'cards', 'loans', 'investments'];

export function tabOfAccountType(type: string): AccountTab {
  switch (type) {
    case 'CREDIT_CARD':
      return 'cards';
    case 'INVESTMENT':
      return 'investments';
    default:
      return 'cash';
  }
}

export function tabOfDebtType(type: string): AccountTab {
  return type === 'CREDIT_CARD' || type === 'LINE_OF_CREDIT' ? 'cards' : 'loans';
}

/** One tab: its open accounts (name order) and the debts listed in it. */
export interface AccountTabView {
  id: AccountTab;
  accounts: readonly Account[];
  owed: readonly OwedRow[];
}

/**
 * The tabs that hold something, in {@link ACCOUNT_TABS} order. *Loans* is kept while the debts
 * could not be read, so the failure is said where the loans would be.
 */
export function tabsOf(groups: AccountGroups, debtsFailed = false): readonly AccountTabView[] {
  const open = [...groups.linked, ...groups.byHand];
  return ACCOUNT_TABS.map((id) => ({
    id,
    accounts: orderedByName(open.filter((account) => tabOfAccountType(account.type) === id)),
    owed: groups.owed.filter((row) => tabOfDebtType(row.debt.type) === id),
  })).filter(
    (tab) => tab.accounts.length > 0 || tab.owed.length > 0 || (tab.id === 'loans' && debtsFailed),
  );
}

/** The tab to show: the remembered one while it still holds something, else the first. */
export function chosenTab(
  tabs: readonly AccountTabView[],
  remembered: string | null,
): AccountTab | null {
  const kept = tabs.find((tab) => tab.id === remembered);
  return kept?.id ?? tabs[0]?.id ?? null;
}
