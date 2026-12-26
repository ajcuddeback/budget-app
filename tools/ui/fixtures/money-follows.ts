/**
 * "Money that moves, everything follows" (#176) for the UI harness, written by hand.
 *
 * A *shape* fixture, like `card-extras.ts`: nothing here is a claim about the application's
 * arithmetic. The mock's `moneyFollows` option is off by default, so every other capture is what
 * it was. With it at `demo` (and `billMatches` at `demo`) it tells one story on the frozen demo
 * day, 20 August 2026, about the **Car loan** (`deb-0002`), a loan the bank does not sync, paid by
 * the **Car payment** bill (`bil-0008`, due on the 5th) out of Everyday Checking, which it does:
 *
 * - the bank's row for 5 August marked the bill paid and paid the loan down, so a payment typed on
 *   the loan's page for a date near 5 August is told so (`paidByItsBill`), and one dated near no
 *   bill date is asked "Is this the Sep 5, 2026 payment?" (`possibleDueDate`). The split the
 *   preview shows is the generated one for that amount; the guide's captures crop to the question;
 * - a $342.00 payment typed by hand on 28 July may have been the 5 August one, so Needs you asks
 *   about it (`CLAIM_ASK`);
 * - a payment from Everyday Checking reads like a card payment, and the Travel Card is kept by
 *   hand, so Needs you asks "Was this a payment to Travel Card?" (`CARD_PAYMENT_ASK`).
 */

/** The loan the story is about, and its bill. */
export const CAR_LOAN = 'deb-0002';
export const CAR_PAYMENT_BILL = 'bil-0008';

/** What the bank's 5 August row recorded on the loan when it marked the bill paid. */
export const PAID_BY_ITS_BILL = {
  amount: '342.0000',
  paidDate: '2026-08-05',
  dueDate: '2026-08-05',
} as const;

/** The bill date a payment near none of them may be for: the next one. */
export const NEXT_DUE = '2026-09-05';

/** The days a payment claims 5 August: five before to ten after. */
export const AUGUST_WINDOW = { from: '2026-07-31', to: '2026-08-15' } as const;

/** "Was your $342.00 payment on Jul 28, 2026 the Aug 5, 2026 payment for Car loan?" */
export const CLAIM_ASK = {
  occurrenceId: 'occ-bil-0008-2026-08-05',
  billId: CAR_PAYMENT_BILL,
  billName: 'Car payment',
  dueDate: '2026-08-05',
  debtId: CAR_LOAN,
  debtName: 'Car loan',
  paymentId: 'pay-car-0728',
  paymentAmount: '342.0000',
  paymentDate: '2026-07-28',
  rowAmount: '342.0000',
  rowDate: '2026-08-05',
  currency: 'USD',
} as const;

/**
 * "Your bank paid Car payment $342.00 on Aug 5, 2026. Record it on Car loan?": the bank's row was
 * held back for a hand payment that no longer claims the date (the review of 993b8a2f).
 */
export const HELD_ASK = {
  occurrenceId: 'occ-bil-0008-2026-08-05',
  billId: CAR_PAYMENT_BILL,
  billName: 'Car payment',
  dueDate: '2026-08-05',
  debtId: CAR_LOAN,
  debtName: 'Car loan',
  rowAmount: '342.0000',
  rowDate: '2026-08-05',
  currency: 'USD',
} as const;

/** "Was this a payment to Travel Card?" about a row from Everyday Checking. */
export const CARD_PAYMENT_ASK = {
  transactionId: 'txn-9120',
  date: '2026-08-14',
  amount: '150.0000',
  currency: 'USD',
  payeeName: 'TRAVEL CARD ONLINE PMT',
  accountName: 'Everyday Checking',
  cards: [{ cardId: 'acc-0003', cardName: 'Travel Card' }],
} as const;
