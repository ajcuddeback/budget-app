/**
 * A bill's statement names (#163, ADR-0083), on the frozen demo day, 20 August 2026, in the
 * server's shape (docs/features/bills-and-income.md, "How it shows on your statement"). The mock
 * moves them on a write as the server does, so a capture after a write shows what the write did.
 */

export const DEMO_BILL_MATCHES = {
  marked: [
    {
      id: 'mark-0001',
      transactionId: 'txn-9101',
      billId: 'bil-0001',
      billName: 'Rent',
      dueDate: '2026-08-01',
      date: '2026-08-03',
      amount: '1450.0000',
      accountName: 'Everyday Checking',
    },
    {
      id: 'mark-0002',
      transactionId: 'txn-9102',
      billId: 'bil-0002',
      billName: 'Cleaner',
      dueDate: '2026-08-17',
      date: '2026-08-18',
      amount: '40.0000',
      accountName: 'Everyday Checking',
    },
  ],
  asks: [
    {
      id: 'ask-0001',
      reason: 'OUT_OF_RANGE',
      transactionId: 'txn-9103',
      date: '2026-08-19',
      amount: '184.6000',
      payeeName: 'METRO MOBILE 0819',
      accountName: 'Everyday Checking',
      choices: [
        {
          billId: 'bil-0003',
          billName: 'Phone',
          dueDate: '2026-08-14',
          low: '98.0000',
          high: '142.0000',
          amountVaries: true,
        },
      ],
    },
  ],
  asksTotal: 1,
  currency: 'USD',
};

/** Each bill's names; a bill not listed has none. */
export const DEMO_STATEMENT_NAMES: Record<string, Record<string, unknown>[]> = {
  'bil-0003': [
    {
      id: 'name-0001',
      matchKind: 'CONTAINS',
      matchText: 'METRO MOBILE',
      accountId: null,
      accountName: null,
    },
  ],
};

export const DEMO_STATEMENT_PREVIEW = {
  rows: [
    {
      transactionId: 'txn-9104',
      date: '2026-07-15',
      amount: '121.3000',
      payeeName: 'METRO MOBILE 0715',
      accountName: 'Everyday Checking',
    },
  ],
  matched: 3,
};
