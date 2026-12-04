import { DEMO_IMPORT_PREVIEW } from './demo-data.js';

/**
 * Same one / New one and card payments in a statement preview (file-import.md, rule 13, #57 #65),
 * written by hand: a *shape* fixture of the API's "As built" block, not read back from the backend.
 * The mock's own preview carries neither question, so the user guide's captures never see these;
 * a spec routes them in explicitly.
 *
 * The frozen demo day is 2026-08-20. The statement is Everyday Checking's:
 *
 * - row 3 resembles a Greenfield Market row somebody recorded on 20 August (Same one is offered);
 * - row 5 resembles a row an earlier import wrote (`sameOffered: false`: New one or Skip);
 * - row 11 is a payment to a card, with the Travel Card suggested by a saved rule;
 * - row 12 is a payment to a card the household has not named: the person picks.
 */

const TRAVEL = {
  accountId: 'acc-0003',
  name: 'Travel Card',
  lastFour: '8820',
  pairWith: null,
} as const;

const AMEX = {
  accountId: 'acc-0006',
  name: 'Amex Gold',
  lastFour: '1005',
  pairWith: null,
} as const;

export const DEMO_IMPORT_PREVIEW_QUESTIONS = {
  ...DEMO_IMPORT_PREVIEW,
  counts: { read: 12, new: 8, duplicate: 2, suspected: 2, unreadable: 0, zero: 0 },
  attention: [
    {
      row: 3,
      kind: 'SUSPECTED_DUPLICATE',
      date: '2026-08-21',
      amount: '-92.15',
      payeeName: 'GREENFIELD MKT #12',
      code: null,
      column: null,
      text: null,
      resembles: { transactionId: 'txn-0010', date: '2026-08-20' },
      likelyMatch: {
        transactionId: 'txn-0010',
        date: '2026-08-20',
        payeeName: 'Greenfield Market',
        amount: '-92.15',
        adoptable: { date: true, payee: false },
        sameOffered: true,
      },
    },
    {
      row: 5,
      kind: 'SUSPECTED_DUPLICATE',
      date: '2026-08-22',
      amount: '-2.75',
      payeeName: 'CITY TRANSIT',
      code: null,
      column: null,
      text: null,
      resembles: { transactionId: 'txn-0011', date: '2026-08-22' },
      likelyMatch: {
        transactionId: 'txn-0011',
        date: '2026-08-22',
        payeeName: 'City Transit',
        amount: '-2.75',
        adoptable: { date: false, payee: false },
        sameOffered: false,
      },
    },
  ],
  cardPayments: [
    {
      row: 11,
      date: '2026-08-26',
      amount: '-300.00',
      payeeName: 'TRAVEL CARD EPAYMENT 8820',
      cardPayment: {
        side: 'BANK',
        suggested: 'acc-0003',
        why: 'RULE',
        pairWith: null,
        cards: [TRAVEL, AMEX],
      },
    },
    {
      row: 12,
      date: '2026-08-28',
      amount: '-150.00',
      payeeName: 'CREDIT CARD PAYMENT',
      cardPayment: {
        side: 'BANK',
        suggested: null,
        why: null,
        pairWith: null,
        cards: [TRAVEL, AMEX],
      },
    },
  ],
  cardPaymentsTruncated: true,
} as const;

/** The import rules saved for the Travel Card. */
export const DEMO_IMPORT_CARD_RULES = [
  {
    id: 'rule-0001',
    cardAccountId: 'acc-0003',
    pattern: 'TRAVEL CARD EPAYMENT',
    createdAt: '2026-08-12T09:30:00Z',
  },
  {
    id: 'rule-0002',
    cardAccountId: 'acc-0003',
    pattern: 'ONLINE PMT TRAVEL',
    createdAt: '2026-08-14T09:30:00Z',
  },
] as const;
