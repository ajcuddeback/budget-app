/**
 * Sold assets, and the whole sale of a non-metal asset (#103), for the UI harness, written by hand.
 *
 * A *shape* fixture, like `metal-history.ts`: not read back from the backend, so nothing here is a
 * claim about the application's arithmetic. The harness keeps no account balances: what a sale does
 * to an account is asserted by the backend's ITs, and here only that the screen says so.
 */

const iso = (date: Date): string =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;

/** The two sold assets the harness adds on request (`withSold`): a flat, and sold-out platinum. */
export function demoSoldAssets(now: Date = new Date()) {
  const daysAgo = (days: number): string =>
    iso(new Date(now.getFullYear(), now.getMonth(), now.getDate() - days));
  const common = {
    currency: 'USD',
    price: null,
    debtId: null,
    debtName: null,
    debtBalance: null,
    debtCurrency: null,
    equity: null,
    equityReason: 'no-debt',
    note: null,
    createdAt: '2026-08-20T12:00:00Z',
    updatedAt: '2026-08-20T12:00:00Z',
    version: 2,
    value: '0.0000',
    sold: true,
  };
  return [
    {
      ...common,
      id: 'ast-0007',
      name: 'Elm Street flat',
      kind: 'PROPERTY',
      valuation: 'MANUAL',
      valueAsOf: daysAgo(30),
      metal: null,
      quantity: null,
      unit: null,
      purity: null,
      soldOn: daysAgo(30),
      soldAmount: '265000.0000',
      soldTransactionId: 'txn-9004',
      soldAccountId: 'acc-0002',
    },
    {
      ...common,
      id: 'ast-0006',
      name: 'Platinum coins',
      kind: 'PRECIOUS_METAL',
      valuation: 'LIVE_PRICE',
      valueAsOf: null,
      metal: 'PLATINUM',
      quantity: '0.000000',
      unit: 'TROY_OUNCE',
      purity: '0.9995',
      soldOn: daysAgo(12),
      soldAmount: null,
      soldTransactionId: null,
      soldAccountId: null,
    },
  ];
}

export interface MockSale {
  soldOn: string;
  soldAmount: string;
  transactionId: string | null;
  accountId: string | null;
}

const fourDecimals = (amount: string): string => {
  const [whole, fraction = ''] = amount.split('.');
  return `${whole}.${fraction.padEnd(4, '0').slice(0, 4)}`;
};

/** The whole sales of non-metal assets made on this page; the seeded sold flat is one already. */
export function demoAssetSales(seed: boolean, now: Date = new Date()) {
  const sold = new Map<string, MockSale>();
  if (seed) {
    const flat = demoSoldAssets(now)[0];
    sold.set(flat.id, {
      soldOn: flat.soldOn ?? '',
      soldAmount: flat.soldAmount ?? '0.0000',
      transactionId: flat.soldTransactionId,
      accountId: flat.soldAccountId,
    });
  }
  let next = 0;
  return {
    get: (id: string): MockSale | undefined => sold.get(id),
    sell: (id: string, body: { date: string; amount: string; intoAccountId?: string }): MockSale => {
      next += 1;
      const sale: MockSale = {
        soldOn: body.date,
        soldAmount: fourDecimals(body.amount),
        transactionId: body.intoAccountId ? `txn-${9200 + next}` : null,
        accountId: body.intoAccountId ?? null,
      };
      sold.set(id, sale);
      return sale;
    },
    undo: (id: string): void => {
      sold.delete(id);
    },
  };
}
