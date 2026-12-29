import type { BankConnection } from '../../bank/data/bank.models';
import { ICONS } from '../../../shared/components/icons.generated';
import { DEBT_TYPES, type Debt } from '../../debt/data/debt.models';
import { ACCOUNT_TYPES, Account } from './account.models';
import {
  accountIcon,
  bankNameOf,
  connectionsToCheck,
  currencyCard,
  debtIcon,
  groupAccounts,
  handActions,
  newestSync,
  soonestCheck,
  chosenTab,
  tabOfAccountType,
  tabOfDebtType,
  tabsOf,
} from './accounts-overview';

const BASE: Account = {
  id: 'chk',
  name: 'Everyday Checking',
  lastFour: '4412',
  type: 'CHECKING',
  currency: 'USD',
  openingBalance: '0.0000',
  balance: '2480.1500',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-01T09:00:00Z',
  version: 0,
};

const LINKED: Account = {
  ...BASE,
  bank: { openQuestions: 0, lastSyncedAt: '2026-08-21T06:00:00Z', difference: '0.0000' },
};
const CARD: Account = {
  ...BASE,
  id: 'card',
  name: 'Rewards Card',
  type: 'CREDIT_CARD',
  balance: '-318.4400',
};
const EURO: Account = {
  ...BASE,
  id: 'eur',
  name: 'Berlin Savings',
  type: 'SAVINGS',
  currency: 'EUR',
};
const GONE: Account = { ...BASE, id: 'old', name: 'Old', archived: true };

function debt(overrides: Partial<Debt>): Debt {
  return {
    id: 'd1',
    name: 'Car loan',
    type: 'CAR_LOAN',
    balance: '8200.0000',
    balanceSource: 'CONFIRMED',
    accountId: null,
    archived: false,
    ...overrides,
  } as Debt;
}

function connection(overrides: Partial<BankConnection>): BankConnection {
  return {
    id: 'c1',
    status: 'OK',
    suspendReason: null,
    mine: true,
    lastSyncAt: null,
    lastSuccessAt: null,
    messages: [],
    openQuestions: 0,
    links: [],
    ...overrides,
  };
}

describe('groupAccounts', () => {
  it('puts each open account in Linked or Kept by hand, never both, and leaves archived out', () => {
    const groups = groupAccounts([LINKED, CARD, EURO, GONE], [], []);
    expect(groups.linked.map((a) => a.id)).toEqual(['chk']);
    expect(groups.byHand.map((a) => a.id)).toEqual(['card', 'eur']);
  });

  it('does not list a card debt that follows its account twice', () => {
    const follows = debt({
      id: 'd-card',
      type: 'CREDIT_CARD',
      accountId: 'card',
      balanceFromAccount: true,
    });
    const groups = groupAccounts([CARD], [follows, debt({})], []);
    expect(groups.byHand.map((a) => a.id)).toEqual(['card']);
    expect(groups.owed.map((row) => row.debt.id)).toEqual(['d1']);
  });

  it('keeps a debt whose account is archived, and leaves out archived and paid-off debts', () => {
    const follows = debt({ id: 'd-card', accountId: 'old', balanceFromAccount: true });
    const groups = groupAccounts(
      [GONE],
      [follows, debt({ id: 'gone', archived: true }), debt({ id: 'zero', balance: '0.0000' })],
      [],
    );
    expect(groups.owed.map((row) => row.debt.id)).toEqual(['d-card']);
  });

  it('marks a debt a bank loan link names as from the bank, else by hand', () => {
    const banked = connection({
      loans: [
        {
          id: 'l1',
          debtId: 'd1',
          debtName: 'Car loan',
          bankName: 'Ally',
          bankAccountName: 'Auto',
          createdDebt: false,
          flag: null,
          bankBalance: null,
          currency: 'USD',
          balanceAsOf: null,
        },
      ],
    });
    const groups = groupAccounts([], [debt({}), debt({ id: 'd2' })], [banked]);
    expect(groups.owed.map((row) => row.fromBank)).toEqual([true, false]);
  });

  it('keeps the Estimate flag on an estimated balance', () => {
    const groups = groupAccounts(
      [],
      [debt({ balanceSource: 'ESTIMATED' }), debt({ id: 'd2' })],
      [],
    );
    expect(groups.owed.map((row) => row.estimate)).toEqual([true, false]);
  });
});

describe('handActions', () => {
  it('offers Pay and Import on a card, Import on checking, Update the balance on savings and cash', () => {
    expect(handActions('CREDIT_CARD')).toEqual({
      pay: true,
      importStatement: true,
      updateBalance: false,
    });
    expect(handActions('CHECKING')).toEqual({
      pay: false,
      importStatement: true,
      updateBalance: false,
    });
    expect(handActions('SAVINGS')).toEqual({
      pay: false,
      importStatement: false,
      updateBalance: true,
    });
    expect(handActions('CASH')).toEqual({
      pay: false,
      importStatement: false,
      updateBalance: true,
    });
    expect(handActions('INVESTMENT')).toEqual({
      pay: false,
      importStatement: false,
      updateBalance: false,
    });
  });
});

describe('the bank facts', () => {
  it('names the bank of the link that feeds an account', () => {
    const feeds = connection({
      links: [
        {
          id: 'k1',
          accountId: 'chk',
          accountName: 'Everyday Checking',
          bankName: 'SimpleFIN',
          bankAccountName: 'Checking',
          syncFrom: '2026-01-01',
          createdAccount: false,
          flag: null,
          bankBalance: null,
          currency: null,
          balanceAsOf: null,
          unreadableRows: 0,
          openQuestions: 0,
        },
      ],
    });
    expect(bankNameOf('chk', [feeds])).toBe('SimpleFIN');
    expect(bankNameOf('other', [feeds])).toBeNull();
    expect(connectionsToCheck([feeds, connection({ id: 'empty' })]).map((c) => c.id)).toEqual([
      'c1',
    ]);
  });

  it('takes the newest last check and the soonest next check', () => {
    const later = { ...LINKED, bank: { openQuestions: 0, lastSyncedAt: '2026-08-21T07:00:00Z' } };
    expect(newestSync([LINKED, later])).toBe('2026-08-21T07:00:00Z');
    expect(newestSync([])).toBeNull();
    expect(
      soonestCheck([
        connection({ nextCheckAt: '2026-08-21T12:00:00Z' }),
        connection({ nextCheckAt: '2026-08-21T11:00:00Z' }),
        connection({ nextCheckAt: null }),
      ]),
    ).toBe('2026-08-21T11:00:00Z');
    expect(soonestCheck([connection({})])).toBeNull();
  });
});

describe('currencyCard', () => {
  it('counts the open base-currency accounts and names the others, never summing them', () => {
    expect(currencyCard([LINKED, CARD, EURO, GONE], 'USD')).toEqual({
      count: 2,
      apart: ['Berlin Savings'],
    });
  });
});

describe('row icons', () => {
  it('draws each account type with the icon accounts.md names, from the shared set', () => {
    expect(ACCOUNT_TYPES.map(accountIcon)).toEqual(['bank', 'piggy', 'card', 'wallet', 'chart']);
    for (const type of ACCOUNT_TYPES) {
      expect(ICONS[accountIcon(type)]).toBeDefined();
    }
  });

  it('draws every debt type with a shared icon', () => {
    expect(debtIcon('CAR_LOAN')).toBe('car');
    expect(debtIcon('MORTGAGE')).toBe('house');
    for (const type of DEBT_TYPES) {
      expect(ICONS[debtIcon(type)]).toBeDefined();
    }
  });

  it("draws a newer server's unknown type rather than nothing", () => {
    expect(accountIcon('CRYPTO')).toBe('wallet');
    expect(debtIcon('PAYDAY')).toBe('receipt');
  });
});

describe('the type tabs (0.9.1)', () => {
  it('puts every account type and every debt type in exactly one tab', () => {
    expect(ACCOUNT_TYPES.map((type) => [type, tabOfAccountType(type)])).toEqual([
      ['CHECKING', 'cash'],
      ['SAVINGS', 'cash'],
      ['CREDIT_CARD', 'cards'],
      ['CASH', 'cash'],
      ['INVESTMENT', 'investments'],
    ]);
    expect(DEBT_TYPES.map((type) => [type, tabOfDebtType(type)])).toEqual([
      ['CREDIT_CARD', 'cards'],
      ['LINE_OF_CREDIT', 'cards'],
      ['CAR_LOAN', 'loans'],
      ['STUDENT_LOAN', 'loans'],
      ['MORTGAGE', 'loans'],
      ['PERSONAL_LOAN', 'loans'],
      ['MEDICAL', 'loans'],
      ['OTHER', 'loans'],
    ]);
    // A type from a newer server is still shown, with the everyday accounts.
    expect(tabOfAccountType('PENSION')).toBe('cash');
  });

  it('lists only the tabs that hold something, in order, linked and by hand together', () => {
    const groups = groupAccounts(
      [CARD, EURO, LINKED, GONE],
      [debt({}), debt({ id: 'd2', name: 'Store card', type: 'CREDIT_CARD' })],
      [],
    );
    const tabs = tabsOf(groups);
    expect(tabs.map((tab) => tab.id)).toEqual(['cash', 'cards', 'loans']);
    expect(tabs[0].accounts.map((one) => one.id)).toEqual(['eur', 'chk']);
    expect(tabs[1].accounts.map((one) => one.id)).toEqual(['card']);
    expect(tabs[1].owed.map((row) => row.debt.id)).toEqual(['d2']);
    expect(tabs[2].owed.map((row) => row.debt.id)).toEqual(['d1']);
  });

  it('keeps Loans while the debts could not be read, so the failure has a place', () => {
    const groups = groupAccounts([BASE], [], []);
    expect(tabsOf(groups).map((tab) => tab.id)).toEqual(['cash']);
    expect(tabsOf(groups, true).map((tab) => tab.id)).toEqual(['cash', 'loans']);
  });

  it('opens on the remembered tab while it holds something, else the first', () => {
    const tabs = tabsOf(groupAccounts([CARD, BASE], [], []));
    expect(chosenTab(tabs, 'cards')).toBe('cards');
    expect(chosenTab(tabs, 'loans')).toBe('cash');
    expect(chosenTab(tabs, null)).toBe('cash');
    expect(chosenTab([], null)).toBeNull();
  });
});
