/**
 * Over by, named by account, and the tips (#30, #31, docs/features/money-flow.md), **written by
 * hand** in the shape `AdviceIT` asserts: `DemoFixtureIT` has not been taught the route yet. The
 * accounts are the demo household's own, and every figure is worked out from its figures as the
 * server would, so a capture never contradicts the page around it.
 *
 * - `over`: the overspent month (`DEMO_PERIOD_SUMMARY_OVERSPENT`, $177.50 short). The latest
 *   charges past the plan: $120.00 out of Everyday Checking (Emergency Fund holds enough to cover
 *   it) and $57.50 on the Travel Card, due Aug 28, which checking can pay. One tip.
 * - `tips`: the demo month as it is ($25.90 left), not over. Two tips: pay the Travel Card, and
 *   $62.00 of card spending outside the plan is more than what is left.
 */
export type AdviceMode = 'over' | 'tips' | 'unsupported';

/** $318.44 × 22.9% × 30 / 365 = $5.99, about $6. Checking: $2,480.15 − $318.44 − $1,200.00. */
export const PAY_TRAVEL_CARD_TIP = {
  key: 'card-interest:acc-0003:2026-08-28',
  kind: 'PAY_CARD_TO_AVOID_INTEREST',
  accountId: 'acc-0003',
  accountName: 'Travel Card',
  fromAccountId: 'acc-0001',
  fromAccountName: 'Everyday Checking',
  amount: '318.4400',
  dueDate: '2026-08-28',
  interest: '6.0000',
  apr: '22.900',
  days: 30,
  fromBalance: '2480.1500',
  billsBefore: '1200.0000',
  incomeBefore: '0.0000',
  lowestBalance: '961.7100',
  left: null,
  cards: [],
} as const;

export const CARD_SPENDING_TIP = {
  key: 'card-spending:2026-08',
  kind: 'CARD_SPENDING_PAST_LEFT',
  accountId: null,
  accountName: null,
  fromAccountId: null,
  fromAccountName: null,
  amount: '62.0000',
  dueDate: null,
  interest: null,
  apr: null,
  days: null,
  fromBalance: null,
  billsBefore: null,
  incomeBefore: null,
  lowestBalance: null,
  left: '25.9000',
  cards: [{ accountId: 'acc-0003', accountName: 'Travel Card', amount: '62.0000' }],
} as const;

const OVER_BY = {
  amount: '177.5000',
  fromSpending: '177.5000',
  planned: '0.0000',
  notFromAnAccount: '0.0000',
  accounts: [
    {
      accountId: 'acc-0001',
      accountName: 'Everyday Checking',
      accountType: 'CHECKING',
      amount: '120.0000',
      coverFrom: { accountId: 'acc-0002', accountName: 'Emergency Fund', balance: '6120.0000' },
      dueDate: null,
      owed: null,
      incomeCovers: null,
    },
    {
      accountId: 'acc-0003',
      accountName: 'Travel Card',
      accountType: 'CREDIT_CARD',
      amount: '57.5000',
      coverFrom: null,
      dueDate: '2026-08-28',
      owed: '318.4400',
      incomeCovers: true,
    },
  ],
} as const;

/**
 * The advice for a month, less the tips this page has dismissed. Tips are for the current month
 * only, which on the frozen demo day is August 2026; Over by is for the month asked.
 */
export function demoAdvice(
  mode: Exclude<AdviceMode, 'unsupported'>,
  period: string,
  dismissed: ReadonlySet<string>,
) {
  const current = period === '2026-08';
  const tips = !current
    ? []
    : mode === 'over'
      ? [PAY_TRAVEL_CARD_TIP]
      : [PAY_TRAVEL_CARD_TIP, CARD_SPENDING_TIP];
  return {
    period,
    currency: 'USD',
    today: '2026-08-20',
    overBy: mode === 'over' && current ? OVER_BY : null,
    tips: tips.filter((tip) => !dismissed.has(tip.key)),
  };
}
