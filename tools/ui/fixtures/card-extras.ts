/**
 * A card payment toward a planned extra (#172) for the UI harness, written by hand.
 *
 * A *shape* fixture, like `pay-a-card.ts` and `planned-extras.ts`: nothing here is a claim about
 * the application's arithmetic. The mock's `cardExtras` option is off by default, so every other
 * capture is what it was. With `payACard`, `plannedExtras` and `billMatches` all `demo` it tells
 * one story on the frozen demo day, 20 August 2026:
 *
 * - the Travel Card's page says a payment into it pays down the Visa (`deb-0001`), which has
 *   August's planned extra `pe-0001` ($500.00, $300.00 still to pay);
 * - its $200.00 payment of 18 August (`tg-card-0002`) landed by itself, so Needs you asks "Count
 *   the extra $165.00 toward August 2026's planned extra?": the payment less the card's $35.00
 *   minimum.
 */

/** The debt a payment into the Travel Card pays down. */
export const TRAVEL_PAYS_DEBT = 'deb-0001';

/** The planned extra Pay a card and Needs you offer: the Visa's for August. */
export const AUGUST_EXTRA = 'pe-0001';

/** Needs you's question about the 18 August payment. */
export const CARD_EXTRA_ASK = {
  transferGroupId: 'tg-card-0002',
  transactionId: 'txn-card-0002',
  cardId: 'acc-0003',
  cardName: 'Travel Card',
  fromAccountName: 'Everyday Checking',
  date: '2026-08-18',
  amount: '200.0000',
  currency: 'USD',
  countExtra: {
    plannedExtraId: AUGUST_EXTRA,
    month: '2026-08',
    amount: '165.0000',
    debtId: TRAVEL_PAYS_DEBT,
    debtName: 'Visa',
  },
} as const;
