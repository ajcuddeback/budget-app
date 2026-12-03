/**
 * Pay a card for the UI harness (#66, ADR-0058), written by hand.
 *
 * Like `planned-extras.ts`, a *shape* fixture and not read back from the backend: `DemoFixtureIT`
 * has not been taught `POST /api/card-payments`, and nothing here is a claim about the
 * application's arithmetic. It exists so the harness can render the screens and so the checks can
 * hold the rules in place. The mock's `payACard` option is `unsupported` by default, so the user
 * guide's captures never see any of it.
 *
 * The frozen demo day is 2026-08-20. In `demo` mode:
 *
 * - a second card, `acc-0006` Amex Gold, owes $250.00 and reports no minimum;
 * - the Travel Card (`acc-0003`) reports a minimum, a next due date and what was paid, and its
 *   payments list holds one that was part of a lump sum;
 * - the Visa (`deb-0001`) is held at the Travel Card, and one of its payments came from a card
 *   payment;
 * - a bill, *Travel Card payment*, was marked paid by a card payment on 18 August;
 * - the check-in asks about both cards.
 */

export const PAY_A_CARD_TODAY = '2026-08-20';

/** A second card, so a lump sum has something to add. */
export const AMEX_ACCOUNT = {
  id: 'acc-0006',
  name: 'Amex Gold',
  lastFour: '1005',
  type: 'CREDIT_CARD',
  currency: 'USD',
  openingBalance: '-250.00',
  balance: '-250.00',
  empty: false,
  archived: false,
  creditLimit: '8000.00',
  statementDay: 5,
  dueDay: 24,
  apr: '19.900',
  createdAt: '2026-06-10T09:00:00Z',
  updatedAt: '2026-08-12T09:00:00Z',
  version: 0,
} as const;

/** The Amex's page: it reports no minimum, which is how a card that is not in the plan reads. */
export const AMEX_CARD = {
  accountId: AMEX_ACCOUNT.id,
  name: AMEX_ACCOUNT.name,
  lastFour: AMEX_ACCOUNT.lastFour,
  archived: false,
  currency: 'USD',
  owed: '250.00',
  creditLimit: AMEX_ACCOUNT.creditLimit,
  utilization: '0.0313',
  statementDay: AMEX_ACCOUNT.statementDay,
  dueDay: AMEX_ACCOUNT.dueDay,
  apr: AMEX_ACCOUNT.apr,
  unpaidTotal: '250.00',
  unpaidCount: 1,
  items: [
    {
      transactionId: 'txn-amex-0001',
      date: '2026-08-12',
      payeeName: 'Hardware Store',
      note: null,
      charge: null,
      amount: '-250.00',
      owed: '250.00',
    },
  ],
  itemsTruncated: false,
  payments: [] as unknown[],
  debtId: null,
  paidThisMonth: '0.00',
  paidLastMonth: '0.00',
  minimumPayment: null,
  nextDueDate: '2026-08-24',
};

/** What the Travel Card's page adds in `demo` mode. */
export const TRAVEL_CARD_FIGURES = {
  paidThisMonth: '200.00',
  paidLastMonth: '350.50',
  minimumPayment: '35.00',
  nextDueDate: '2026-08-28',
} as const;

/** A payment into the Travel Card that was one of a lump sum. */
export const LUMP_SUM_PAYMENT = {
  transferGroupId: 'tg-card-0002',
  transactionId: 'txn-card-0002',
  date: '2026-08-18',
  amount: '200.00',
  currency: 'USD',
  fromAccountId: 'acc-0001',
  fromAccountName: 'Everyday Checking',
  itemsPaid: 1,
  groupId: 'grp-0001',
} as const;

/** What a card payment did for the Travel Card, which is held by the Visa and pays a bill. */
export const TRAVEL_CARD_EFFECTS = {
  debtPaymentId: 'dp-demo-0001',
  debtNotUpdated: null,
  billPaid: { billId: 'bil-9101', name: 'Travel Card payment' },
} as const;

/** What it did for the Amex, whose debt refused it: the payment stands, and the reason is said. */
export const AMEX_EFFECTS = {
  debtPaymentId: null,
  debtNotUpdated: 'invalid-date',
  billPaid: null,
} as const;

/** The debt payment a card payment logged, as the Visa's list reads it. */
export const FROM_CARD_PAYMENT = {
  transferGroupId: 'tg-card-0002',
  fromAccountName: 'Everyday Checking',
} as const;

/** A bill the Travel Card's payment marked paid: a copy of the Phone's, which is paid from it. */
export function travelCardBill<
  T extends { id: string; name: string; schedule: object; occurrences: readonly object[] },
>(phone: T) {
  return {
    ...phone,
    id: 'bil-9101',
    name: 'Travel Card payment',
    expectedAmount: '200.0000',
    schedule: { kind: 'MONTHLY', dayOfMonth: 18, month: null, dayOfWeek: null, anchorDate: null },
    amountVaries: false,
    tolerance: null,
    paidFromAccountId: null,
    paidFromAccountName: null,
    paidFromCard: false,
    debtId: 'deb-0001',
    debtName: 'Visa',
    occurrences: [
      {
        billId: 'bil-9101',
        dueDate: '2026-08-18',
        expectedAmount: '200.0000',
        status: 'PAID',
        actualAmount: '200.0000',
        paidDate: '2026-08-18',
        transactionId: null,
        statusSource: 'AUTO_MATCHED',
        recorded: true,
        overdue: false,
        surprising: false,
        version: 1,
        paidByCardPayment: { transferGroupId: 'tg-card-0002', date: '2026-08-18' },
      },
    ],
  };
}

/** The check-in's *Did you pay …?* rows. */
export const CARDS_DUE = [
  {
    accountId: 'acc-0003',
    name: 'Travel Card',
    dueDate: '2026-08-28',
    owed: { amount: '318.4400', currency: 'USD' },
    minimumPayment: { amount: '35.0000', currency: 'USD' },
    currency: 'USD',
  },
  {
    accountId: AMEX_ACCOUNT.id,
    name: AMEX_ACCOUNT.name,
    dueDate: '2026-08-24',
    owed: { amount: '250.0000', currency: 'USD' },
    minimumPayment: null,
    currency: 'USD',
  },
] as const;

/** `POST /api/card-payments`: one entry for each card asked, with what it did besides. */
export function lumpSumResponse(
  cards: readonly { accountId: string; amount: string }[],
  total: string,
) {
  return {
    groupId: cards.length > 1 ? 'grp-new-0001' : null,
    total,
    currency: 'USD',
    payments: cards.map((one, index) => ({
      accountId: one.accountId,
      transferGroupId: `tg-card-new-${index + 1}`,
      amount: one.amount,
      ...(one.accountId === AMEX_ACCOUNT.id ? AMEX_EFFECTS : TRAVEL_CARD_EFFECTS),
    })),
  };
}
