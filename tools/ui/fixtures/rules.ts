/**
 * Rules (#97) and "Looks like a bill" (#98), on the frozen demo day, 20 August 2026, in the
 * server's shape (docs/features/transaction-rules.md and bills-and-income.md, API). The mock moves
 * them on a write as the server does, so a capture after a write shows what the write did.
 */

const rule = (
  id: string,
  position: number,
  matchKind: 'CONTAINS' | 'STARTS_WITH' | 'EXACT',
  matchText: string,
  extra: Record<string, unknown> = {},
) => ({
  id,
  position,
  matchKind,
  matchText,
  payeeId: null,
  accountId: null,
  accountName: null,
  amountMin: null,
  amountMax: null,
  categoryId: null,
  categoryName: null,
  categoryArchived: false,
  renameTo: null,
  lastRun: null,
  version: 0,
  ...extra,
});

export const DEMO_RULES = [
  rule('rule-0001', 0, 'CONTAINS', 'GREENFIELD', {
    categoryId: 'cat-0006',
    categoryName: 'Groceries',
    renameTo: 'Greenfield Market',
  }),
  rule('rule-0002', 1, 'STARTS_WITH', 'METRO POWER', {
    categoryId: 'cat-0005',
    categoryName: 'Utilities',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
  }),
  rule('rule-0003', 2, 'EXACT', 'SQ *BLUE BOTTLE', {
    payeeId: 'payee-blue-bottle',
    categoryId: 'cat-0008',
    categoryName: 'Eating Out',
    amountMax: '20.0000',
  }),
];

/** What Apply to past rows would file for the first rule. */
export const DEMO_RULE_APPLY_PREVIEW = {
  count: 3,
  more: false,
  limit: 2000,
  rows: [
    {
      id: 'txn-r1',
      accountId: 'acc-0001',
      date: '2026-08-14',
      amount: '-61.2000',
      payeeName: 'GREENFIELD MKT 0412',
    },
    {
      id: 'txn-r2',
      accountId: 'acc-0001',
      date: '2026-08-07',
      amount: '-48.9000',
      payeeName: 'GREENFIELD MKT 0412',
    },
    {
      id: 'txn-r3',
      accountId: 'acc-0001',
      date: '2026-07-31',
      amount: '-55.1000',
      payeeName: 'GREENFIELD #22',
    },
  ],
};

/** The import preview's rows a rule will file (the demo statement's sample rows 4 and 7). */
export const DEMO_IMPORT_RULED = [
  {
    row: 4,
    date: '2026-08-21',
    amount: '-54.3000',
    payeeName: 'Greenfield Market',
    ruleId: 'rule-0001',
    matchText: 'GREENFIELD',
    categoryId: 'cat-0006',
    categoryName: 'Groceries',
    renameTo: 'Greenfield Market',
  },
  {
    row: 7,
    date: '2026-08-27',
    amount: '-88.4000',
    payeeName: 'Metro Power',
    ruleId: 'rule-0002',
    matchText: 'METRO POWER',
    categoryId: 'cat-0005',
    categoryName: 'Utilities',
    renameTo: null,
  },
];

export const DEMO_BILL_SUGGESTIONS = [
  {
    payeeId: 'payee-streamflix',
    payeeName: 'STREAMFLIX.COM',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
    amount: '15.4900',
    amountVaries: false,
    tolerance: null,
    cadence: 'MONTHLY',
    occurrences: 4,
    lastDate: '2026-08-03',
    nextDate: '2026-09-03',
    categoryId: null,
    schedule: { kind: 'MONTHLY', dayOfMonth: 3, month: null, dayOfWeek: null, anchorDate: null },
  },
  {
    payeeId: 'payee-peak-fitness',
    payeeName: 'PEAK FITNESS',
    accountId: 'acc-0001',
    accountName: 'Everyday Checking',
    amount: '9.5000',
    amountVaries: true,
    tolerance: '0.50',
    cadence: 'FORTNIGHTLY',
    occurrences: 5,
    lastDate: '2026-08-14',
    nextDate: '2026-08-28',
    categoryId: null,
    schedule: {
      kind: 'FORTNIGHTLY',
      dayOfMonth: null,
      month: null,
      dayOfWeek: 'FRIDAY',
      anchorDate: '2026-08-14',
    },
  },
];
