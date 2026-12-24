/**
 * Cash back on the Travel Card (#148, docs/features/money-flow.md "Cash back"), on the frozen demo
 * day, 20 August 2026. The figures are the server's shape: a summary per card and a report over
 * every card. The mock moves them on a record, an undo and a rate, as the server does, so a
 * capture after a write shows what the write did.
 */

export const DEMO_CASH_BACK_RECENT = [
  {
    id: 'cb-0001',
    cardAccountId: 'acc-0003',
    transactionId: 'txn-cb-0001',
    date: '2026-08-03',
    amount: '24.6800',
    currency: 'USD',
    accountId: 'acc-0003',
    accountName: 'Travel Card',
    statementCredit: true,
    recordedTransaction: true,
    fromBank: false,
  },
  {
    id: 'cb-0002',
    cardAccountId: 'acc-0003',
    transactionId: 'txn-cb-0002',
    date: '2026-05-04',
    amount: '50.0000',
    currency: 'USD',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
    statementCredit: false,
    recordedTransaction: true,
    fromBank: false,
  },
];

export const DEMO_CASH_BACK = {
  cardAccountId: 'acc-0003',
  currency: 'USD',
  year: 2026,
  thisYear: '74.6800',
  lastYear: '131.2000',
  rate: '1.500',
  month: '2026-08',
  purchasesThisMonth: '103.2000',
  estimateThisMonth: '1.5500',
  recent: DEMO_CASH_BACK_RECENT,
};

/** The report Insights reads, over every card. */
export const DEMO_CASH_BACK_REPORT = {
  year: 2026,
  cards: [
    {
      accountId: 'acc-0003',
      name: 'Travel Card',
      lastFour: '8820',
      archived: false,
      currency: 'USD',
      thisYear: '74.6800',
      lastYear: '131.2000',
    },
  ],
  totals: [{ currency: 'USD', thisYear: '74.6800', lastYear: '131.2000' }],
};
