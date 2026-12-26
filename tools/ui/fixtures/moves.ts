/**
 * Money moved to and from the Retirement brokerage (#161, docs/features/assets.md "Money in and
 * out of an investment"), on the frozen demo day, 20 August 2026. The server's shape; the growth is
 * the server's own sum (value at the end − value at the start − money moved), written out here.
 * The mock adds a move on Add money and takes one away on Undo, as the server does.
 */

export const DEMO_MOVE_ADDED = {
  id: 'mov-0001',
  assetId: 'ast-0010',
  transactionId: 'txn-mov-0001',
  kind: 'CONTRIBUTION',
  date: '2026-08-01',
  amount: '500.0000',
  currency: 'USD',
  accountId: 'acc-0001',
  accountName: 'Everyday Checking',
  recordedTransaction: true,
  filedBy: 'PERSON',
  fromBank: false,
  valueRule: 'CASH_LINE',
  valueChanged: true,
};

export const DEMO_MOVES = {
  assetId: 'ast-0010',
  currency: 'USD',
  range: '1m',
  from: '2026-07-20',
  to: '2026-08-20',
  putIn: '500.0000',
  takenOut: '100.0000',
  valueAtStart: '18968.3500',
  valueAtEnd: '19680.3600',
  growth: '312.0100',
  valueRule: 'CASH_LINE',
  moves: [
    {
      ...DEMO_MOVE_ADDED,
      id: 'mov-0002',
      transactionId: 'txn-mov-0002',
      kind: 'WITHDRAWAL',
      date: '2026-08-12',
      amount: '100.0000',
    },
    DEMO_MOVE_ADDED,
  ],
  count: 2,
};
