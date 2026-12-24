import { BankConnection, BankLink, BankQuestion, ProviderList } from './data/bank.models';

export const LINK: BankLink = {
  id: 'l1',
  accountId: 'a1',
  accountName: 'Checking',
  bankName: 'Demo Bank',
  bankAccountName: 'Checking (1234)',
  syncFrom: '2026-08-01',
  createdAccount: false,
  flag: null,
  bankBalance: '100.0000',
  currency: 'USD',
  balanceAsOf: '2026-08-20T06:00:00Z',
  unreadableRows: 0,
  openQuestions: 0,
};

export const CONNECTION: BankConnection = {
  id: 'c1',
  status: 'OK',
  suspendReason: null,
  mine: true,
  lastSyncAt: '2026-08-20T06:00:00Z',
  lastSuccessAt: '2026-08-20T06:00:00Z',
  messages: [],
  openQuestions: 0,
  links: [LINK],
};

export const QUESTION: BankQuestion = {
  id: 'q1',
  connectionId: 'c1',
  linkId: 'l1',
  accountId: 'a1',
  accountName: 'Checking',
  date: '2026-08-18',
  amount: '-12.5000',
  currency: 'USD',
  payeeName: 'CORNER SHOP',
  note: null,
  match: {
    transactionId: 't1',
    date: '2026-08-17',
    amount: '-12.5000',
    payeeName: 'Corner Shop',
    adoptsDate: true,
    adoptsPayee: false,
    sameOffered: true,
  },
  matchToken: 'tok',
  createdAt: '2026-08-19T00:00:00Z',
};

const account = {
  bankName: 'Demo Bank',
  lastFour: null,
  currency: 'USD',
  balance: '250.5000',
  balanceAsOf: '2026-08-20T06:00:00Z',
  linkId: null,
  linkedAccountId: null,
  syncFrom: null,
  suggestedAccountId: null,
  syncedElsewhere: 0,
  createdAccount: false,
};

export const PROVIDER_LIST: ProviderList = {
  accounts: [
    { ...account, accountKey: 'k1', name: 'Checking', suggestedAccountId: 'a1' },
    { ...account, accountKey: 'k2', name: 'Savings' },
    { ...account, accountKey: 'k3', name: 'Points', currency: null, balance: null },
  ],
  linkableAccounts: [
    { accountId: 'a1', name: 'Checking', currency: 'USD', defaultSyncFrom: '2026-08-11' },
    { accountId: 'a2', name: 'Rainy day', currency: 'USD', defaultSyncFrom: '2026-08-20' },
    { accountId: 'a3', name: 'Euro', currency: 'EUR', defaultSyncFrom: '2026-08-20' },
  ],
  messages: [],
};

export function page<T>(content: readonly T[]) {
  return { content, page: 0, size: 100, totalElements: content.length, totalPages: 1 };
}
