import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, Provider, Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { apiErrorInterceptor } from '../../../core/http.interceptors';
import { OWNER, OWNER_MEMBERSHIP, fakeAuth } from '../../../testing/helpers';
import { Routes } from '../../../testing/serve';
import { Account } from '../../accounts/data/account.models';
import { BankConnection, BankQuestion } from '../../bank/data/bank.models';
import { BankPairOverview, BankPairRow, NO_PAIRS } from '../../bank/data/bank-pairs.models';
import { CONNECTION, QUESTION, page } from '../../bank/bank-testing';
import { Bill, BillOccurrence, BillSuggestion } from '../../bills/data/bills.models';
import {
  BillAsk,
  BillMark,
  BillMatchInbox,
  CardExtraAsk,
  CardPaymentAsk,
  ClaimAsk,
  HeldAsk,
} from '../../bills/data/statement-names';
import { RecordedCandidates } from '../../transactions/data/plan-link.models';
import { account, bill, billsPage, occurrence, pageOf } from '../../home/testing/home-fixtures';

/**
 * Test data for *Needs you*: one household in pounds on Friday 20 November 2026, 9am on the
 * device. Every read is empty unless a test says otherwise, so the detail a test is about is the
 * only one it names.
 */

export const TODAY = '2026-11-20';
export const NOW = new Date(2026, 10, 20, 9, 0);

/** Where *Not yet* is kept on this device. */
export const NOT_YET_KEY = 'budgetowl.needsYou.notYet';

@Component({ template: '' })
class Blank {}

export const as = (role: HouseholdRole) => ({
  ...OWNER,
  household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role },
});

/** A TestBed with the real services over a fake back end, and a signed-in `role`. */
export function setupWith<T>(
  component: Type<T> | null,
  role: HouseholdRole = 'MEMBER',
  providers: Provider[] = [],
) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([apiErrorInterceptor])),
      provideHttpClientTesting(),
      provideRouter([{ path: '**', component: Blank }]),
      { provide: AuthService, useValue: fakeAuth(as(role)) },
      ...providers,
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = component ? TestBed.createComponent(component) : null;
  return { fixture, http, root: (fixture?.nativeElement ?? null) as HTMLElement };
}

// --------------------------------------------------------------------------- accounts

/** Kept by hand: no bank link. */
export const CURRENT: Account = account('Current', '500.0000');
/** Linked to a bank: its bills are the statement matcher's to settle. */
export const LINKED: Account = account('Linked', '900.0000', { bank: { openQuestions: 0 } });

// --------------------------------------------------------------------------- bills kept by hand

/** A bill paid from {@link CURRENT} unless `options` says otherwise. */
export function keptBill(
  id: string,
  name: string,
  occurrences: BillOccurrence[],
  options: Partial<Bill> = {},
): Bill {
  return bill(id, name, occurrences, {
    paidFromAccountId: CURRENT.id,
    paidFromAccountName: CURRENT.name,
    ...options,
  });
}

export const due = (date: string, options: Partial<BillOccurrence> = {}) =>
  occurrence(date, { expectedAmount: '45.0000', ...options });

/** Gym, £45.00, due in two days from Current: one tap records it. */
export const GYM = keptBill('gym', 'Gym', [due('2026-11-22')]);

export function candidates(rows: RecordedCandidates['transactions'] = []): RecordedCandidates {
  return { currency: 'GBP', transactions: rows, truncated: false };
}

export const candidatesUrl = (billId: string, dueDate: string) =>
  `/api/bills/${billId}/occurrences/${dueDate}/transaction-candidates`;

// --------------------------------------------------------------------------- bill questions

export function inbox(options: Partial<BillMatchInbox> = {}): BillMatchInbox {
  const asks = options.asks ?? [];
  return {
    marked: [],
    asks,
    asksTotal: asks.length,
    currency: 'GBP',
    cardExtras: [],
    cardPaymentAsks: [],
    claimAsks: [],
    heldAsks: [],
    ...options,
  };
}

/** One payable bill: Mark paid answers at once. */
export const ASK: BillAsk = {
  id: 'ask-1',
  reason: 'OUT_OF_RANGE',
  transactionId: 'row-1',
  date: '2026-11-03',
  amount: '142.1000',
  payeeName: 'VOLTA PIONEER',
  accountName: 'Current',
  choices: [
    {
      billId: 'volta',
      billName: 'VOLTA',
      dueDate: '2026-11-01',
      low: '60.0000',
      high: '80.0000',
      amountVaries: true,
    },
  ],
};

/** The name fits two bills: Mark paid opens one button per bill. */
export const SHARED_ASK: BillAsk = {
  ...ASK,
  id: 'ask-2',
  reason: 'SEVERAL_BILLS',
  choices: [ASK.choices[0], { ...ASK.choices[0], billId: 'gas', billName: 'VOLTA Gas' }],
};

/** No unpaid date near the charge: only Not this bill. */
export const NO_DATE_ASK: BillAsk = {
  ...ASK,
  id: 'ask-3',
  reason: 'NO_DATE',
  choices: [{ ...ASK.choices[0], dueDate: null }],
};

/** "Count the extra?": both answers mark VOLTA paid. */
export const EXTRA_ASK: BillAsk = {
  ...ASK,
  id: 'ask-4',
  countExtra: {
    plannedExtraId: 'pe-1',
    month: '2026-11',
    amount: '62.1000',
    debtId: 'deb-volta',
    debtName: 'VOLTA loan',
  },
};

export const CARD_EXTRA: CardExtraAsk = {
  transferGroupId: 'tg-1',
  transactionId: 'leg-1',
  cardId: 'visa',
  cardName: 'Visa',
  fromAccountName: 'Current',
  date: '2026-11-12',
  amount: '1400.0000',
  currency: 'GBP',
  countExtra: {
    plannedExtraId: 'pe-2',
    month: '2026-11',
    amount: '1350.0000',
    debtId: 'deb-visa',
    debtName: 'Visa',
  },
};

export const CLAIM: ClaimAsk = {
  occurrenceId: 'occ-claim',
  billId: 'mortgage',
  billName: 'Mortgage',
  dueDate: '2026-11-19',
  debtId: 'deb-home',
  debtName: 'Home loan',
  paymentId: 'pay-1',
  paymentAmount: '1800.0000',
  paymentDate: '2026-11-03',
  rowAmount: '1800.0000',
  rowDate: '2026-11-19',
  currency: 'GBP',
};

export const HELD: HeldAsk = {
  occurrenceId: 'occ-held',
  billId: 'mortgage',
  billName: 'Mortgage',
  dueDate: '2026-11-19',
  debtId: 'deb-home',
  debtName: 'Home loan',
  rowAmount: '1800.0000',
  rowDate: '2026-11-19',
  currency: 'GBP',
};

export const CARD_PAYMENT: CardPaymentAsk = {
  transactionId: 'row-card',
  date: '2026-11-12',
  amount: '900.0000',
  currency: 'GBP',
  payeeName: 'US BANK ONLINE PMT',
  accountName: 'Current',
  cards: [{ cardId: 'cap1', cardName: 'US Bank' }],
};

export const MARK: BillMark = {
  id: 'mark-1',
  transactionId: 'row-9',
  billId: 'water',
  billName: 'Water',
  dueDate: '2026-11-15',
  date: '2026-11-15',
  amount: '33.1000',
  accountName: 'Current',
};

// --------------------------------------------------------------------------- bank questions

export const SAME_ONE: BankQuestion = QUESTION;

function pairRow(over: Partial<BankPairRow>): BankPairRow {
  return {
    transactionId: 'r',
    accountId: 'a',
    accountName: 'Current',
    date: '2026-11-03',
    amount: '-500.0000',
    currency: 'GBP',
    payeeName: null,
    note: null,
    ...over,
  };
}

export const CREDIT = pairRow({
  transactionId: 'credit',
  accountName: 'Citi',
  amount: '500.0000',
  date: '2026-11-05',
});
export const FROM_CURRENT = pairRow({ transactionId: 'from-current' });

export const PAIRS: BankPairOverview = {
  paired: [
    {
      id: 'p1',
      transferGroupId: 'g1',
      amount: '500.0000',
      currency: 'GBP',
      cardPayment: true,
      from: FROM_CURRENT,
      to: CREDIT,
      createdAt: '2026-11-05T10:00:00Z',
    },
  ],
  questions: [{ row: CREDIT, candidates: [FROM_CURRENT] }],
  waiting: [
    {
      row: pairRow({ transactionId: 'ask', accountName: 'Citi', amount: '90.0000' }),
      state: 'ASK',
      askFrom: '2026-11-09',
    },
    {
      row: pairRow({ transactionId: 'wait', accountName: 'Citi', amount: '40.0000' }),
      state: 'WAITING',
      askFrom: '2026-11-25',
    },
  ],
};

export const PAIR_QUESTIONS_ONLY: BankPairOverview = { ...PAIRS, paired: [] };

/** The overdraft from savings into checking, whose checking side a rule filed (2026-12-30). */
export const OVERDRAFT_OUT = pairRow({
  transactionId: 'overdraft-out',
  accountName: 'Joint Savings',
  amount: '-612.4000',
  date: '2026-12-28',
});
export const OVERDRAFT_IN = pairRow({
  transactionId: 'overdraft-in',
  accountName: 'Joint Checking',
  amount: '612.4000',
  date: '2026-12-28',
});

export const TRANSFER_QUESTION: BankPairOverview = {
  paired: [],
  questions: [{ row: OVERDRAFT_OUT, candidates: [OVERDRAFT_IN], kind: 'IS_TRANSFER' }],
  waiting: [],
};

// --------------------------------------------------------------------------- the rest

/** `GET /api/debts`: only `debts` is read here. */
export function debtList(debts: { id: string; accountId: string | null }[]) {
  return {
    debts,
    strategy: 'AVALANCHE',
    currency: 'GBP',
    owed: '0.0000',
    debtMinimums: '0.0000',
    debtCount: debts.length,
  };
}

export function suggestion(options: Partial<BillSuggestion> = {}): BillSuggestion {
  return {
    payeeId: 'payee-netflix',
    payeeName: 'Netflix',
    accountId: CURRENT.id,
    accountName: CURRENT.name,
    amount: '10.9900',
    amountVaries: false,
    tolerance: null,
    cadence: 'MONTHLY',
    occurrences: 4,
    lastDate: '2026-11-05',
    nextDate: '2026-12-05',
    categoryId: null,
    schedule: { kind: 'MONTHLY', dayOfMonth: 5, month: null, dayOfWeek: null, anchorDate: null },
    ...options,
  };
}

/** The ledger's uncategorised read: `total` rows, the first of them with these payees. */
export function uncategorised(payees: (string | null)[], total = payees.length) {
  return {
    content: payees.map((payeeName, index) => ({ id: `t${index}`, payeeName })),
    pageTotal: null,
    pageTotalCurrency: null,
    page: 0,
    size: 50,
    totalElements: total,
    totalPages: total === 0 ? 0 : 1,
  };
}

export const connection = (options: Partial<BankConnection> = {}): BankConnection => ({
  ...CONNECTION,
  ...options,
});

/** Every read *Needs you* makes, each empty: nothing needs you. */
export function quiet(): Routes {
  return {
    '/api/bank-matches': page([]),
    '/api/bank-pairs': NO_PAIRS,
    '/api/bill-matches': inbox(),
    '/api/bills': billsPage([]),
    '/api/accounts': pageOf([CURRENT]),
    '/api/debts': debtList([]),
    '/api/bill-suggestions': pageOf([]),
    '/api/transactions': uncategorised([]),
    '/api/bank-connections': pageOf([]),
  };
}

/** {@link quiet}, with these reads instead. */
export function needsYouRoutes(over: Routes = {}): Routes {
  return { ...quiet(), ...over };
}

export { page, pageOf, billsPage };
