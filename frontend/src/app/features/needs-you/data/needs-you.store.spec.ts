import { HttpRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Routes, refuse, serve, writes } from '../../../testing/serve';
import { BankQuestionsStore } from '../../bank/data/bank-questions.store';
import { BillMatchesStore } from '../../bills/data/bill-matches.store';
import {
  ASK,
  CARD_EXTRA,
  CARD_PAYMENT,
  CLAIM,
  CURRENT,
  GYM,
  HELD,
  NOT_YET_KEY,
  NOW,
  PAIRS,
  SAME_ONE,
  billsPage,
  due,
  inbox,
  keptBill,
  needsYouRoutes,
  page,
  pageOf,
  setupWith,
  suggestion,
  uncategorised,
} from '../testing/needs-you-fixtures';
import { KINDS, NeedsYouStore, Shown } from './needs-you.store';

/**
 * The one list *Needs you* and Home draw from (`bank-connections.md`, *Redesign (A)*): its order,
 * Home's first three, the count on the badges, and each kind loading and failing on its own.
 */

const STORES = [NeedsYouStore, BankQuestionsStore, BillMatchesStore];

/** One question of every kind. */
function everyKind(): Routes {
  return needsYouRoutes({
    '/api/bill-matches': inbox({
      asks: [ASK],
      cardExtras: [CARD_EXTRA],
      claimAsks: [CLAIM],
      heldAsks: [HELD],
      cardPaymentAsks: [CARD_PAYMENT],
    }),
    '/api/bank-matches': page([SAME_ONE]),
    '/api/bank-pairs': PAIRS,
    '/api/bills': billsPage([GYM]),
    '/api/bill-suggestions': pageOf([suggestion()]),
    '/api/transactions': uncategorised(['Corner shop']),
  });
}

const none = (): Shown => Object.fromEntries(KINDS.map((kind) => [kind, 0])) as unknown as Shown;

async function loaded(routes: Routes = needsYouRoutes()) {
  const { http } = setupWith(null, 'MEMBER', STORES);
  const store = TestBed.inject(NeedsYouStore);
  const loading = store.load();
  const reads = await serve(null, http, routes);
  await loading;
  return { store, http, reads };
}

describe('NeedsYouStore', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(NOW);
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
  });

  describe('the order', () => {
    it('lists bill questions, then the bank’s, then kept by hand, suggestions, and the rows to sort', async () => {
      const { store } = await loaded(everyKind());

      expect(store.shownAll()).toEqual({
        billAsk: 1,
        cardExtra: 1,
        claim: 1,
        held: 1,
        cardPayment: 1,
        sameOne: 1,
        pairQuestion: 1,
        pairAsk: 1,
        kept: 1,
        suggestion: 1,
        uncategorised: 1,
      });
    });

    it('gives Home the first three in that order', async () => {
      const { store } = await loaded(everyKind());

      expect(store.shown(3)).toEqual({ ...none(), billAsk: 1, cardExtra: 1, claim: 1 });
    });

    it('cuts Home’s three across kinds, skipping the kinds that have none', async () => {
      const { store } = await loaded(
        needsYouRoutes({
          '/api/bill-matches': inbox({ asks: [ASK, { ...ASK, id: 'ask-9' }] }),
          '/api/bills': billsPage([GYM, keptBill('rent', 'Rent', [due('2026-11-21')])]),
        }),
      );

      expect(store.shown(3)).toEqual({ ...none(), billAsk: 2, kept: 1 });
    });
  });

  describe('the count', () => {
    it('adds the server’s totals, the kept and suggested bills, and one for the rows to sort', async () => {
      const { store } = await loaded(
        needsYouRoutes({
          // 4 open, 1 on this page.
          '/api/bank-matches': { ...page([SAME_ONE]), totalElements: 4 },
          // 1 question and 1 ask; the WAITING row is a label, not a question.
          '/api/bank-pairs': PAIRS,
          // 3 asks by the server's total + 4 others.
          '/api/bill-matches': inbox({
            asks: [ASK],
            asksTotal: 3,
            cardExtras: [CARD_EXTRA],
            claimAsks: [CLAIM],
            heldAsks: [HELD],
            cardPaymentAsks: [CARD_PAYMENT],
          }),
          '/api/bills': billsPage([GYM, keptBill('rent', 'Rent', [due('2026-11-21')])]),
          '/api/bill-suggestions': pageOf([suggestion()]),
          // Seven rows with no category are one card.
          '/api/transactions': uncategorised(['A', 'B', 'C'], 7),
        }),
      );

      expect(store.count()).toBe(4 + 2 + 7 + 2 + 1 + 1);
    });

    it('is zero when nothing needs an answer', async () => {
      const { store } = await loaded();

      expect(store.count()).toBe(0);
    });

    it('keeps the first three payees with no category, and counts them all', async () => {
      const { store } = await loaded(
        needsYouRoutes({ '/api/transactions': uncategorised(['A', null, 'C', 'D'], 12) }),
      );

      expect(store.uncategorised()).toEqual({ count: 12, payees: ['A', null, 'C'] });
    });
  });

  describe('a read that fails', () => {
    const cases: [string, readonly (keyof Shown)[]][] = [
      ['/api/bill-matches', ['billAsk', 'cardExtra', 'claim', 'held', 'cardPayment']],
      ['/api/bank-matches', ['sameOne']],
      ['/api/bank-pairs', ['pairQuestion', 'pairAsk']],
      ['/api/bills', ['kept']],
      ['/api/accounts', ['kept']],
      ['/api/bill-suggestions', ['suggestion']],
      ['/api/transactions', ['uncategorised']],
    ];

    it.each(cases)('at %s hides only its own kinds', async (url, hidden) => {
      const { store } = await loaded({ ...everyKind(), [url]: refuse(500) });

      const expected = Object.fromEntries(
        KINDS.map((kind) => [kind, hidden.includes(kind) ? 0 : 1]),
      );
      expect(store.shownAll()).toEqual(expected);
      expect(store.loaded()).toBe(true);
    });

    it('keeps the bank’s and the bills’ failure, to be said', async () => {
      const { store } = await loaded({
        ...everyKind(),
        '/api/bank-matches': refuse(500),
        '/api/bill-matches': refuse(503),
      });

      expect(store.bank.loadError()?.status).toBe(500);
      expect(store.bills.loadError()?.status).toBe(503);
    });

    it('reads a server a release behind as having none of those kinds, without a word', async () => {
      const { store } = await loaded({
        ...everyKind(),
        '/api/bank-matches': refuse(404, 'request-rejected'),
        '/api/bill-matches': refuse(404, 'request-rejected'),
        '/api/bill-suggestions': refuse(404, 'request-rejected'),
      });

      expect(store.bank.loadError()).toBeNull();
      expect(store.bills.loadError()).toBeNull();
      expect(store.shownAll().sameOne).toBe(0);
      expect(store.shownAll().billAsk).toBe(0);
      expect(store.shownAll().kept).toBe(1);
    });
  });

  describe('kept by hand', () => {
    it('still asks when the debts cannot be read', async () => {
      const { store } = await loaded(
        needsYouRoutes({ '/api/bills': billsPage([GYM]), '/api/debts': refuse(500) }),
      );

      expect(store.kept().map((item) => item.bill.name)).toEqual(['Gym']);
    });

    it('reads only this month’s bills while the week ahead stays in it', async () => {
      const { reads } = await loaded();

      expect(reads.filter((url) => url.startsWith('/api/bills?'))).toEqual([
        '/api/bills?period=2026-11&includeInactive=false',
      ]);
    });

    it('reads next month’s bills too once the week ahead reaches into it', async () => {
      vi.setSystemTime(new Date(2026, 10, 26, 9, 0));
      const { store, reads } = await loaded(
        needsYouRoutes({
          '/api/bills': (request: HttpRequest<unknown>) =>
            request.params.get('period') === '2026-12'
              ? billsPage([keptBill('rent', 'Rent', [due('2026-12-02')])])
              : billsPage([]),
        }),
      );

      expect(reads.filter((url) => url.startsWith('/api/bills?'))).toEqual([
        '/api/bills?period=2026-11&includeInactive=false',
        '/api/bills?period=2026-12&includeInactive=false',
      ]);
      expect(store.kept().map((item) => item.bill.name)).toEqual(['Rent']);
    });

    it('offers the open accounts in the household currency for the Mark paid dialog', async () => {
      const euro = { ...CURRENT, id: 'acc-euro', name: 'Euro', currency: 'EUR' };
      const closed = { ...CURRENT, id: 'acc-closed', name: 'Closed', archived: true };
      const { store } = await loaded(
        needsYouRoutes({ '/api/accounts': pageOf([CURRENT, euro, closed]) }),
      );

      expect(store.payableAccounts().map((one) => one.name)).toEqual(['Current']);
    });

    it('Not yet hides it on this device for the rest of today, and writes nothing', async () => {
      const { store, http } = await loaded(needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      store.keptNotYet(store.kept()[0]);

      expect(store.kept()).toEqual([]);
      expect(JSON.parse(localStorage.getItem(NOT_YET_KEY) ?? '{}')).toEqual({
        'gym:2026-11-22': '2026-11-20',
      });
      expect(writes(http)).toEqual([]);
    });

    it('hides on the next read what was put off today', async () => {
      localStorage.setItem(NOT_YET_KEY, JSON.stringify({ 'gym:2026-11-22': '2026-11-20' }));

      const { store } = await loaded(needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      expect(store.kept()).toEqual([]);
    });

    it('asks again the next day about what was put off yesterday', async () => {
      localStorage.setItem(NOT_YET_KEY, JSON.stringify({ 'gym:2026-11-22': '2026-11-19' }));

      const { store } = await loaded(needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      expect(store.kept().map((item) => item.bill.name)).toEqual(['Gym']);
    });

    it('forgets yesterday’s answers when it saves today’s', async () => {
      localStorage.setItem(NOT_YET_KEY, JSON.stringify({ 'old:2026-11-01': '2026-11-19' }));
      const { store } = await loaded(needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      store.keptNotYet(store.kept()[0]);

      expect(JSON.parse(localStorage.getItem(NOT_YET_KEY) ?? '{}')).toEqual({
        'gym:2026-11-22': '2026-11-20',
      });
    });

    it('reads stored answers it cannot parse as none', async () => {
      localStorage.setItem(NOT_YET_KEY, 'not json');

      const { store } = await loaded(needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      expect(store.kept().map((item) => item.bill.name)).toEqual(['Gym']);
    });
  });

  describe('the last bank check', () => {
    it('takes the newest last check and the soonest next one across connections', async () => {
      const { store } = await loaded(
        needsYouRoutes({
          '/api/bank-connections': pageOf([
            { lastSyncAt: '2026-11-20T06:00:00Z', nextCheckAt: '2026-11-20T18:00:00Z' },
            { lastSyncAt: '2026-11-20T07:00:00Z', nextCheckAt: '2026-11-20T12:00:00Z' },
            { lastSyncAt: null },
          ]),
        }),
      );

      expect(store.banksInUse()).toBe(true);
      expect(store.lastCheck()).toBe('2026-11-20T07:00:00Z');
      expect(store.nextCheck()).toBe('2026-11-20T12:00:00Z');
    });

    it('has no check where no connection is listed, or the read fails', async () => {
      const { store } = await loaded(needsYouRoutes({ '/api/bank-connections': refuse(500) }));

      expect(store.banksInUse()).toBe(false);
      expect(store.lastCheck()).toBeNull();
      expect(store.nextCheck()).toBeNull();
    });
  });
});
