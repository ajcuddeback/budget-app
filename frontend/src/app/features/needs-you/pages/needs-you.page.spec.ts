import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { IDEMPOTENCY_KEY_HEADER } from '../../../core/idempotent-writes';
import { settle } from '../../../testing/helpers';
import { Routes, refuse, reply, serve, writes } from '../../../testing/serve';
import { BankQuestion } from '../../bank/data/bank.models';
import { NO_PAIRS } from '../../bank/data/bank-pairs.models';
import {
  ASK,
  CARD_EXTRA,
  CARD_PAYMENT,
  CLAIM,
  CURRENT,
  EXTRA_ASK,
  GYM,
  HELD,
  LINKED,
  MARK,
  NOT_YET_KEY,
  NOW,
  NO_DATE_ASK,
  PAIRS,
  PAIR_QUESTIONS_ONLY,
  TRANSFER_QUESTION,
  SAME_ONE,
  SHARED_ASK,
  billsPage,
  candidates,
  candidatesUrl,
  connection,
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
import { NeedsYouPage } from './needs-you.page';

/**
 * *Needs you* (`bank-connections.md`, *Redesign (A)*): every answer calls the endpoint it always
 * did, says in one line what the tap moves, and survives losing a race with another screen.
 */

async function open(role: HouseholdRole, routes: Routes = needsYouRoutes()) {
  const made = setupWith(NeedsYouPage, role);
  const reads = await serve(made.fixture, made.http, routes);
  return { ...made, fixture: made.fixture!, reads };
}

const text = (root: HTMLElement) => root.textContent?.replace(/\s+/g, ' ').trim() ?? '';

const named = (element: Element) => element.textContent?.replace(/\s+/g, ' ').trim() ?? '';

/** Which endpoints were read, each once, without their queries. */
const endpoints = (reads: string[]) => [...new Set(reads.map((url) => url.split('?')[0]))].sort();

/** Every read the page makes for its questions: what an answer that landed reads again. */
const EVERY_KIND = [
  '/api/accounts',
  '/api/bank-matches',
  '/api/bank-pairs',
  '/api/bill-matches',
  '/api/bill-suggestions',
  '/api/bills',
  '/api/debts',
  '/api/transactions',
];

/** The button whose words are exactly `name`: "No" is not "None of these". */
function button(root: Element, name: string): HTMLButtonElement {
  const found = Array.from(root.querySelectorAll('button')).find((one) => named(one) === name);
  if (!found) {
    const offered = Array.from(root.querySelectorAll('button')).map(named);
    throw new Error(`no button "${name}" among ${JSON.stringify(offered)}`);
  }
  return found;
}

/** The first button whose words start with `start`. */
function buttonFrom(root: Element, start: string): HTMLButtonElement {
  const found = Array.from(root.querySelectorAll('button')).find((one) =>
    named(one).startsWith(start),
  );
  if (!found) {
    throw new Error(`no button starting "${start}"`);
  }
  return found;
}

const buttonNames = (root: HTMLElement) => Array.from(root.querySelectorAll('button')).map(named);

/** What a screen reader reads after a control's own name. */
function describedBy(root: HTMLElement, control: HTMLElement): string {
  return (control.getAttribute('aria-describedby') ?? '')
    .split(' ')
    .filter(Boolean)
    .map((id) => named(root.querySelector(`[id="${id}"]`)!))
    .join(' | ');
}

describe('NeedsYouPage', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(NOW);
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
  });

  describe('the list', () => {
    it('counts the questions in its heading', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({
          '/api/bill-matches': inbox({ asks: [ASK] }),
          '/api/bills': billsPage([GYM]),
        }),
      );

      expect(named(root.querySelector('h2')!)).toBe('2 questions');
    });

    it('says one question in the singular', async () => {
      const { root } = await open('MEMBER', needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      expect(named(root.querySelector('h2')!)).toBe('1 question');
    });

    it('lists the kinds in their one order', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({
          '/api/transactions': uncategorised(['Corner shop']),
          '/api/bill-suggestions': pageOf([suggestion()]),
          '/api/bills': billsPage([GYM]),
          '/api/bank-pairs': PAIR_QUESTIONS_ONLY,
          '/api/bank-matches': page([SAME_ONE]),
          '/api/bill-matches': inbox({ asks: [ASK], heldAsks: [HELD] }),
        }),
      );

      const all = text(root);
      const at = [
        'VOLTA: £142.10',
        'Your bank paid Mortgage',
        'CORNER SHOP',
        'Which account paid this?',
        "Paid from an account Nightjar Budget doesn't track?",
        'Kept by hand · Gym',
        'Netflix looks like a monthly bill',
        '1 charge needs a category',
      ].map((words) => all.indexOf(words));
      expect(at.every((one) => one >= 0)).toBe(true);
      expect([...at].sort((a, b) => a - b)).toEqual(at);
    });

    it('says only that everything else is handled when nothing needs an answer', async () => {
      const { root } = await open('MEMBER');

      expect(root.querySelector('h2')).toBeNull();
      expect(text(root)).toContain('Everything else is handled.');
      expect(text(root)).not.toContain('Banks checked');
    });

    it('says when the banks were last checked where bank connections are in use', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({
          '/api/bank-connections': pageOf([
            connection({ lastSyncAt: new Date(2026, 10, 20, 6, 0).toISOString() }),
          ]),
        }),
      );

      expect(text(root)).toContain('Everything else is handled.');
      expect(text(root)).toContain('Banks checked today at 6:00 AM.');
    });

    it('says how many more bank questions show once these are answered', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bank-matches': { ...page([SAME_ONE]), totalElements: 3 } }),
      );

      expect(text(root)).toContain('2 more show after these are answered.');
    });
  });

  describe('a read that fails', () => {
    it('hides only the bank’s questions, says so, and lists the rest', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({
          '/api/bank-matches': refuse(500),
          '/api/bill-matches': inbox({ asks: [ASK] }),
          '/api/bills': billsPage([GYM]),
        }),
      );

      expect(root.querySelector('[role="alert"]')).not.toBeNull();
      expect(text(root)).toContain('Kept by hand · Gym');
      expect(text(root)).toContain('VOLTA: £142.10');
      expect(text(root)).not.toContain('CORNER SHOP');
    });

    it('reads again on Try again', async () => {
      const { fixture, http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bank-matches': refuse(500) }),
      );

      button(root, 'Try again').click();
      await serve(fixture, http, needsYouRoutes({ '/api/bank-matches': page([SAME_ONE]) }));

      expect(text(root)).toContain('CORNER SHOP');
      expect(root.querySelector('[role="alert"]')).toBeNull();
    });

    it('hides a kind a server a release behind does not have, without a word', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({
          '/api/bank-matches': refuse(404, 'request-rejected'),
          '/api/bill-suggestions': refuse(404, 'request-rejected'),
          '/api/bills': billsPage([GYM]),
        }),
      );

      expect(root.querySelector('[role="alert"]')).toBeNull();
      expect(text(root)).toContain('Kept by hand · Gym');
    });
  });

  describe('after an answer lands', () => {
    it('reads every kind again: one answer can settle another kind’s question', async () => {
      const { fixture, http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [ASK] }) }),
      );

      button(root, 'Mark paid').click();
      http.expectOne({ method: 'POST', url: '/api/bill-matches/ask-1/mark-paid' }).flush(null);
      const reads = await serve(fixture, http, needsYouRoutes());

      expect(endpoints(reads)).toEqual(EVERY_KIND);
    });

    it('takes one answer at a time, across every kind', async () => {
      const { fixture, http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bank-matches': page([SAME_ONE]), '/api/bills': billsPage([GYM]) }),
      );

      button(root, 'New one').click();
      await settle(fixture);

      expect(writes(http).map((one) => one.request.url)).toEqual(['/api/bank-matches/q1/answer']);
      expect(button(root, "It's paid").disabled).toBe(true);
    });
  });

  describe('bill questions', () => {
    it('Mark paid with one bill marks that bill at once', async () => {
      const { fixture, http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [ASK] }) }),
      );

      button(root, 'Mark paid').click();
      const write = http.expectOne({ method: 'POST', url: '/api/bill-matches/ask-1/mark-paid' });
      expect(write.request.body).toEqual({ billId: 'volta', dueDate: '2026-11-01' });
      write.flush(null);
      await serve(fixture, http, needsYouRoutes());

      expect(text(root)).not.toContain('VOLTA');
    });

    it('Mark paid with several bills marks the one chosen', async () => {
      const { fixture, http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [SHARED_ASK] }) }),
      );

      button(root, 'Mark paid').click();
      await settle(fixture);
      expect(writes(http)).toEqual([]);
      button(root, 'Mark VOLTA Gas paid').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bill-matches/ask-2/mark-paid' });
      expect(write.request.body).toEqual({ billId: 'gas', dueDate: '2026-11-01' });
    });

    it('Not this bill leaves the charge as it is', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [NO_DATE_ASK] }) }),
      );

      button(root, 'Not this bill').click();

      const write = http.expectOne({
        method: 'POST',
        url: '/api/bill-matches/ask-3/not-this-bill',
      });
      expect(write.request.body).toBeNull();
    });

    it('Count the extra marks the bill paid and counts the extra', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [EXTRA_ASK] }) }),
      );

      button(root, 'Yes, count it').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bill-matches/ask-4/mark-paid' });
      expect(write.request.body).toEqual({
        billId: 'volta',
        dueDate: '2026-11-01',
        countExtra: true,
      });
    });

    it('a card payment’s extra is counted with what the question offered', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ cardExtras: [CARD_EXTRA] }) }),
      );

      button(root, 'Yes, count it').click();

      const write = http.expectOne({ method: 'POST', url: '/api/card-payments/tg-1/count-extra' });
      expect(write.request.body).toEqual({
        count: true,
        plannedExtraId: 'pe-2',
        amount: '1350.0000',
      });
    });

    it('an early payment claimed as the date’s names the payment', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ claimAsks: [CLAIM] }) }),
      );

      button(root, 'Yes, that was it').click();

      const write = http.expectOne({
        method: 'POST',
        url: '/api/bill-matches/claims/occ-claim/yes',
      });
      expect(write.request.body).toEqual({ paymentId: 'pay-1' });
    });

    it('an early payment that was another logs the bank’s, with an Idempotency-Key', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ claimAsks: [CLAIM] }) }),
      );

      button(root, 'No, this is another one').click();

      const write = http.expectOne({
        method: 'POST',
        url: '/api/bill-matches/claims/occ-claim/no',
      });
      expect(write.request.body).toEqual({});
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
    });

    it('a held bank payment is recorded on the debt, with an Idempotency-Key', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ heldAsks: [HELD] }) }),
      );

      button(root, 'Yes, record it').click();

      const write = http.expectOne({
        method: 'POST',
        url: '/api/bill-matches/held/occ-held/record',
      });
      expect(write.request.body).toEqual({});
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
    });

    it('a card payment is recorded to the card named, with an Idempotency-Key', async () => {
      const { http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ cardPaymentAsks: [CARD_PAYMENT] }) }),
      );

      button(root, 'Yes, it paid US Bank').click();

      const write = http.expectOne({ method: 'POST', url: '/api/card-payments/from-row/row-card' });
      expect(write.request.body).toEqual({ cardId: 'cap1' });
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
    });

    it('reads the bill questions again after an answer that lost a race', async () => {
      const { fixture, http, root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [ASK] }) }),
      );

      button(root, 'Mark paid').click();
      reply(
        http.expectOne({ method: 'POST', url: '/api/bill-matches/ask-1/mark-paid' }),
        refuse(409, 'conflict'),
      );
      const reads = await serve(fixture, http, needsYouRoutes());

      expect(reads).toEqual(['/api/bill-matches']);
      expect(text(root)).not.toContain('VOLTA: £142.10');
    });
  });

  describe('Same one?', () => {
    const asked = (question: BankQuestion = SAME_ONE) =>
      open('MEMBER', needsYouRoutes({ '/api/bank-matches': page([question]) }));

    it('Same one answers with the question’s token and an Idempotency-Key', async () => {
      const { fixture, http, root } = await asked();

      button(root, 'Same one').click();
      const write = http.expectOne({ method: 'POST', url: '/api/bank-matches/q1/answer' });
      expect(write.request.body).toEqual({ answer: 'SAME', matchToken: 'tok' });
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
      write.flush({ answer: 'SAME', transactionId: 't1' });
      await serve(fixture, http, needsYouRoutes());

      expect(text(root)).toContain('Matched to your entry.');
      expect(text(root)).not.toContain('CORNER SHOP');
    });

    it('New one adds the bank’s row', async () => {
      const { http, root } = await asked();

      button(root, 'New one').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bank-matches/q1/answer' });
      expect(write.request.body).toEqual({ answer: 'NEW', matchToken: 'tok' });
    });

    it('Skip for good sends nothing until it is asked once more and confirmed', async () => {
      const { fixture, http, root } = await asked();

      button(root, 'Skip for good').click();
      await settle(fixture);

      expect(writes(http)).toEqual([]);
      const group = root.querySelector('[role="group"]')!;
      expect(group.getAttribute('aria-label')).toBe('Skip this for good?');
      button(group, 'Yes, skip it').click();
      const write = http.expectOne({ method: 'POST', url: '/api/bank-matches/q1/answer' });
      expect(write.request.body).toEqual({ answer: 'SKIP', matchToken: 'tok' });
    });

    it('Cancel takes Skip back and sends nothing', async () => {
      const { fixture, http, root } = await asked();

      button(root, 'Skip for good').click();
      await settle(fixture);
      button(root, 'Cancel').click();
      await settle(fixture);

      expect(writes(http)).toEqual([]);
      expect(buttonNames(root)).toContain('Skip for good');
      expect(root.querySelector('[role="group"]')).toBeNull();
    });

    it('offers only New one and Skip for good when the entry cannot be adopted or is gone', async () => {
      const { root } = await asked({ ...SAME_ONE, match: null });

      expect(buttonNames(root)).toEqual(['New one', 'Skip for good']);
    });

    it('words a row the bank already brought in by what each answer keeps (rule 28a)', async () => {
      const { fixture, http, root } = await asked({ ...SAME_ONE, bankRowId: 'row-1' });

      expect(text(root)).toContain('You recorded this after the bank brought it in.');
      expect(text(root)).not.toContain('Skip keeps the bank row out');
      expect(buttonNames(root)).toEqual([
        "Keep yours, with the bank's details",
        'Keep both',
        "Remove the bank's copy",
      ]);
      button(root, "Remove the bank's copy").click();
      await settle(fixture);
      button(root, 'Yes, skip it').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bank-matches/q1/answer' });
      expect(write.request.body).toEqual({ answer: 'SKIP', matchToken: 'tok' });
      write.flush({ answer: 'SKIP', transactionId: null });
      await serve(fixture, http, needsYouRoutes());
      expect(text(root)).toContain("Removed the bank's copy.");
    });

    it('can only keep both once the two no longer match', async () => {
      const { root } = await asked({ ...SAME_ONE, bankRowId: 'row-1', match: null });

      expect(buttonNames(root)).toEqual(['Keep both']);
    });

    it.each([
      ['a stale match', refuse(409, 'bank-match-stale'), 'The bank rows changed.'],
      ['any other conflict', refuse(409, 'conflict'), 'That conflicts with a change'],
      ['a question gone since', refuse(404, 'not-found'), 'That could not be found.'],
    ])('reads the questions again after %s, and says why in words', async (_, refusal, words) => {
      const { fixture, http, root } = await asked();

      button(root, 'New one').click();
      reply(http.expectOne({ method: 'POST', url: '/api/bank-matches/q1/answer' }), refusal);
      const reads = await serve(fixture, http, needsYouRoutes());

      expect(endpoints(reads)).toEqual(['/api/bank-matches', '/api/bank-pairs']);
      expect(text(root)).toContain(words);
      // The re-read is what is true now: it was answered elsewhere.
      expect(text(root)).not.toContain('CORNER SHOP');
    });

    it('does not read again after a refusal that is not a race', async () => {
      const { fixture, http, root } = await asked();

      button(root, 'New one').click();
      reply(http.expectOne({ method: 'POST', url: '/api/bank-matches/q1/answer' }), refuse(500));
      const reads = await serve(fixture, http, needsYouRoutes());

      expect(reads).toEqual([]);
      expect(text(root)).toContain('CORNER SHOP');
    });
  });

  describe('a changed amount (rule 22a)', () => {
    const asked = (question: BankQuestion) =>
      open('MEMBER', needsYouRoutes({ '/api/bank-matches': page([question]) }));

    it('shows the old and the new amount and offers Same one', async () => {
      const { root } = await asked({
        ...SAME_ONE,
        amount: '-48.0000',
        match: { ...SAME_ONE.match!, amount: '-40.0000', adoptsAmount: true, amountHeldBy: null },
      });

      expect(text(root)).toContain("Your $40.00 → bank's $48.00");
      expect(buttonNames(root)).toContain('Same one');
    });

    it('says in one line why a bill payment keeps its amount', async () => {
      const { root } = await asked({
        ...SAME_ONE,
        amount: '-48.0000',
        match: {
          ...SAME_ONE.match!,
          amount: '-40.0000',
          sameOffered: false,
          adoptsAmount: false,
          amountHeldBy: 'BILL',
        },
      });

      expect(text(root)).toContain("Your $40.00 → bank's $48.00");
      expect(text(root)).toContain('It paid a bill, so its amount stays.');
      expect(text(root)).not.toContain('already came from a bank');
      expect(buttonNames(root)).not.toContain('Same one');
    });

    it('shows no change for an exact match', async () => {
      const { root } = await asked(SAME_ONE);

      expect(text(root)).not.toContain('→');
    });
  });

  describe('the matcher’s questions', () => {
    const asked = () => open('MEMBER', needsYouRoutes({ '/api/bank-pairs': PAIR_QUESTIONS_ONLY }));

    it('Which account paid this pairs with the account chosen, with an Idempotency-Key', async () => {
      const { fixture, http, root } = await asked();

      button(root, 'Choose the account').click();
      await settle(fixture);
      expect(writes(http)).toEqual([]);
      buttonFrom(root, 'Current ·').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bank-pairs/rows/credit/answer' });
      expect(write.request.body).toEqual({ answer: 'PAIR', withTransactionId: 'from-current' });
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
    });

    it('None of these is remembered', async () => {
      const { http, root } = await asked();

      button(root, 'None of these').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bank-pairs/rows/credit/answer' });
      expect(write.request.body).toEqual({ answer: 'NONE', withTransactionId: null });
    });

    it('a card payment nobody matched is marked paid from outside', async () => {
      const { fixture, http, root } = await asked();

      expect(text(root)).not.toContain('£40.00');
      button(root, 'Yes, mark it').click();
      const write = http.expectOne({ method: 'POST', url: '/api/bank-pairs/rows/ask/answer' });
      expect(write.request.body).toEqual({ answer: 'OUTSIDE', withTransactionId: null });
      write.flush({ answer: 'OUTSIDE', transferGroupId: null });
      await serve(fixture, http, needsYouRoutes());

      expect(text(root)).toContain('Marked as paid from outside. Card charges stay unpaid.');
    });

    it('says a stale pair in words and reads the matcher again', async () => {
      const { fixture, http, root } = await asked();

      button(root, 'None of these').click();
      reply(
        http.expectOne({ method: 'POST', url: '/api/bank-pairs/rows/credit/answer' }),
        refuse(409, 'bank-pair-stale'),
      );
      const reads = await serve(fixture, http, needsYouRoutes());

      expect(reads).toEqual(['/api/bank-pairs']);
      expect(text(root)).toContain('That changed since you looked.');
    });
  });

  describe('is this a transfer (2026-12-30)', () => {
    const asked = () => open('MEMBER', needsYouRoutes({ '/api/bank-pairs': TRANSFER_QUESTION }));

    it('names the other account and Yes pairs it with its one candidate', async () => {
      const { http, root } = await asked();

      expect(text(root)).toContain('Is this a transfer to Joint Checking?');
      expect(text(root)).toContain('Joint Savings');
      expect(writes(http)).toEqual([]);
      button(root, 'Yes, pair them').click();

      const write = http.expectOne({
        method: 'POST',
        url: '/api/bank-pairs/rows/overdraft-out/answer',
      });
      expect(write.request.body).toEqual({ answer: 'PAIR', withTransactionId: 'overdraft-in' });
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
    });

    it('No is None of these, remembered', async () => {
      const { http, root } = await asked();

      button(root, 'No').click();

      const write = http.expectOne({
        method: 'POST',
        url: '/api/bank-pairs/rows/overdraft-out/answer',
      });
      expect(write.request.body).toEqual({ answer: 'NONE', withTransactionId: null });
    });

    it('a viewer reads the question and is offered no answer', async () => {
      const { root } = await open(
        'VIEWER',
        needsYouRoutes({ '/api/bank-pairs': TRANSFER_QUESTION }),
      );

      expect(text(root)).toContain('Is this a transfer to Joint Checking?');
      expect(root.querySelector('[data-testid="transfer-question"] button')).toBeNull();
    });
  });

  describe('kept by hand', () => {
    const GYM_CANDIDATES = candidatesUrl('gym', '2026-11-22');
    const GYM_OCCURRENCE = '/api/bills/gym/occurrences/2026-11-22';
    /** What the server answers to the mark: paid by a transaction it recorded in Current. */
    const PAID = due('2026-11-22', {
      status: 'PAID',
      recorded: true,
      transactionId: 'tx-new',
      paidFromAccountId: CURRENT.id,
    });

    const kept = (bills = [GYM], over: Routes = {}) =>
      open('MEMBER', needsYouRoutes({ '/api/bills': billsPage(bills), ...over }));

    async function markGymPaid(made: Awaited<ReturnType<typeof kept>>) {
      button(made.root, "It's paid").click();
      await serve(made.fixture, made.http, { [GYM_CANDIDATES]: candidates() });
      made.http.expectOne({ method: 'PUT', url: GYM_OCCURRENCE }).flush(PAID);
      await serve(made.fixture, made.http, needsYouRoutes());
    }

    it('asks with the bill, the amount, the account the bank can’t see and the due date', async () => {
      const { root } = await kept();

      expect(text(root)).toContain('Kept by hand · Gym');
      expect(text(root)).toContain("Record this month's £45.00 payment?");
      expect(text(root)).toContain("Your bank can't see Current. Due Nov 22, 2026.");
    });

    it('says a loan the bank can’t see, and a date gone by', async () => {
      const { root } = await kept([
        keptBill('loan', 'Car loan', [due('2026-11-02', { overdue: true })], {
          debtId: 'deb-car',
          debtName: 'Car',
        }),
      ]);

      expect(text(root)).toContain("Your bank can't see this loan. Was due Nov 2, 2026.");
    });

    it("It's paid records it as Bills' Mark paid does, from the account the bill names (rule 13)", async () => {
      const { fixture, http, root } = await kept();

      button(root, "It's paid").click();
      const looked = await serve(fixture, http, { [GYM_CANDIDATES]: candidates() });
      expect(looked).toEqual([GYM_CANDIDATES]);
      const write = http.expectOne({ method: 'PUT', url: GYM_OCCURRENCE });
      expect(write.request.body).toEqual({
        status: 'PAID',
        today: '2026-11-20',
        requireTransaction: true,
        paidFromAccountId: CURRENT.id,
      });
      expect(write.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
      write.flush(PAID);
      const reread = await serve(fixture, http, needsYouRoutes());

      // The bills and accounts are read again, so what is asked is what is true now.
      expect(endpoints(reread)).toEqual(EVERY_KIND);
      expect(text(root)).toContain('Gym marked paid.');
      expect(text(root)).not.toContain('Kept by hand · Gym');
    });

    it("It's paid on a debt's bill opens Mark paid, so the debt is the person's to say", async () => {
      const loan = keptBill('gym', 'Car loan', [due('2026-11-22')], {
        debtId: 'deb-car',
        debtName: 'Car',
      });
      const { fixture, http, root } = await kept([loan]);

      button(root, "It's paid").click();
      // The sheet reads what it offers, as it does on Bills.
      await serve(fixture, http, needsYouRoutes({ [GYM_CANDIDATES]: candidates() }));

      expect(root.querySelector('dialog')).not.toBeNull();
      expect(text(root)).toContain('Mark Car loan paid');
      expect(writes(http)).toEqual([]);
    });

    it.each([
      ['ALREADY_LOGGED', 'the loan already has this payment'],
      ['ASKED', "We'll ask you in Needs you about the loan"],
    ])('says what the server did on the loan when it logged none (%s)', async (skipped, said) => {
      const loan = keptBill('gym', 'Car loan', [due('2026-11-22')], {
        debtId: 'deb-car',
        debtName: 'Car',
      });
      const { fixture, http, root } = await kept([loan]);
      button(root, "It's paid").click();
      await serve(fixture, http, needsYouRoutes({ [GYM_CANDIDATES]: candidates() }));

      root.querySelector<HTMLButtonElement>('dialog button[type=submit]')!.click();
      await settle(fixture);
      http
        .expectOne({ method: 'PUT', url: GYM_OCCURRENCE })
        .flush({ ...PAID, debtPaymentRecorded: false, debtPaymentSkipped: skipped });
      await serve(fixture, http, needsYouRoutes());

      // What the server did on the loan, never the box as it was sent (0.8.2).
      expect(text(root)).toContain(said);
      expect(text(root)).not.toContain('Car loan marked paid.');
    });

    it("It's paid with no account to record from opens Mark paid and writes nothing", async () => {
      const { fixture, http, root } = await kept([
        keptBill('gym', 'Gym', [due('2026-11-22')], {
          paidFromAccountId: null,
          paidFromAccountName: null,
        }),
      ]);

      button(root, "It's paid").click();
      // The sheet reads what it offers, as it does on Bills.
      await serve(fixture, http, needsYouRoutes({ [GYM_CANDIDATES]: candidates() }));

      expect(root.querySelector('dialog')).not.toBeNull();
      expect(text(root)).toContain('Mark Gym paid');
      expect(writes(http)).toEqual([]);
    });

    it("It's paid with the payment already recorded offers that row, and writes nothing", async () => {
      const { fixture, http, root } = await kept();
      const row = {
        id: 'tx-gym',
        accountId: CURRENT.id,
        accountName: CURRENT.name,
        date: '2026-11-19',
        amount: '-45.0000',
        currency: 'GBP',
        payeeName: 'PUREGYM',
        daysFromDue: -3,
        suggestedBy: { kind: 'PAYEE' },
      };

      button(root, "It's paid").click();
      await serve(fixture, http, needsYouRoutes({ [GYM_CANDIDATES]: candidates([row as never]) }));

      expect(root.querySelector('dialog')).not.toBeNull();
      expect(text(root)).toContain('Already recorded?');
      expect(writes(http)).toEqual([]);
    });

    it('Undo takes back what the mark recorded, once it reads that it is unchanged', async () => {
      const made = await kept();
      await markGymPaid(made);
      const { fixture, http, root } = made;

      button(root, 'Undo').click();
      const looked = await serve(fixture, http, {
        '/api/bills/gym': keptBill('gym', 'Gym', [PAID]),
      });
      expect(looked).toEqual(['/api/bills/gym?period=2026-11']);
      http.expectOne({ method: 'DELETE', url: GYM_OCCURRENCE }).flush(null);
      await serve(fixture, http, needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      expect(text(root)).toContain('Undone.');
      expect(text(root)).toContain('Kept by hand · Gym');
    });

    it.each([
      ['paid by another transaction', { transactionId: 'tx-other' }],
      ['paid from another account', { paidFromAccountId: 'acc-Savings' }],
      ['no longer paid', { status: 'DUE' as const, transactionId: null }],
    ])('Undo leaves a payment %s since as it is, and says so', async (_, since) => {
      const made = await kept();
      await markGymPaid(made);
      const { fixture, http, root } = made;

      button(root, 'Undo').click();
      await serve(fixture, http, {
        '/api/bills/gym': keptBill('gym', 'Gym', [{ ...PAID, ...since }]),
        ...needsYouRoutes(),
      });

      expect(writes(http)).toEqual([]);
      expect(text(root)).toContain('That payment changed since, so it was left as it is.');
    });

    it("shows the server's refusal and reads the bills again", async () => {
      const { fixture, http, root } = await kept();

      button(root, "It's paid").click();
      await serve(fixture, http, { [GYM_CANDIDATES]: candidates() });
      reply(http.expectOne({ method: 'PUT', url: GYM_OCCURRENCE }), refuse(409, 'conflict'));
      const reads = await serve(fixture, http, needsYouRoutes({ '/api/bills': billsPage([GYM]) }));

      expect(endpoints(reads)).toEqual(['/api/accounts', '/api/bills', '/api/debts']);
      expect(text(root)).toContain('That conflicts with a change made elsewhere.');
      expect(text(root)).not.toContain('Gym marked paid.');
    });

    it('Not yet hides it until tomorrow on this device, and writes nothing', async () => {
      const { fixture, http, root } = await kept();

      button(root, 'Not yet').click();
      await settle(fixture);

      expect(text(root)).not.toContain('Kept by hand · Gym');
      expect(writes(http)).toEqual([]);
      expect(JSON.parse(localStorage.getItem(NOT_YET_KEY)!)).toEqual({
        'gym:2026-11-22': '2026-11-20',
      });
    });

    it('does not ask about a bill paid from a bank-linked account', async () => {
      const { root } = await kept(
        [keptBill('gym', 'Gym', [due('2026-11-22')], { paidFromAccountId: LINKED.id })],
        { '/api/accounts': pageOf([CURRENT, LINKED]) },
      );

      expect(text(root)).not.toContain('Kept by hand');
    });
  });

  describe('looks like a bill', () => {
    const suggested = () =>
      open(
        'MEMBER',
        needsYouRoutes({
          '/api/bill-suggestions': pageOf([suggestion()]),
          '/api/bills': billsPage([
            keptBill('tv', 'TV licence', [], { paidFromAccountId: LINKED.id }),
            keptBill('stream', 'Streaming', [], { paidFromAccountId: LINKED.id }),
          ]),
        }),
      );

    it('says the payee, how often, how much and when next', async () => {
      const { root } = await suggested();

      expect(text(root)).toContain('Netflix looks like a monthly bill');
      expect(text(root)).toContain('£10.99 · next about Dec 5, 2026 · seen 4 times');
    });

    it("It's a bill I have links the payee to the bill chosen", async () => {
      const { fixture, http, root } = await suggested();

      button(root, "It's a bill I have").click();
      await settle(fixture);
      const select = root.querySelector('select')!;
      select.value = 'stream';
      select.dispatchEvent(new Event('change'));
      await settle(fixture);
      button(root, 'Link it').click();

      const write = http.expectOne({ method: 'POST', url: '/api/bill-suggestions/links' });
      expect(write.request.body).toEqual({
        payeeId: 'payee-netflix',
        accountId: CURRENT.id,
        billId: 'stream',
      });
      write.flush(null);
      await serve(fixture, http, needsYouRoutes());
      expect(text(root)).toContain('Linked to Streaming.');
    });

    it('Not a bill stops suggesting it, and Undo suggests it again', async () => {
      const { fixture, http, root } = await suggested();

      button(root, 'Not a bill').click();
      const write = http.expectOne({ method: 'POST', url: '/api/bill-suggestions/dismissals' });
      expect(write.request.body).toEqual({ payeeId: 'payee-netflix' });
      write.flush(null);
      await serve(fixture, http, needsYouRoutes());
      expect(text(root)).toContain("Netflix won't be suggested again.");

      button(root, 'Undo').click();
      http
        .expectOne({ method: 'DELETE', url: '/api/bill-suggestions/dismissals/payee-netflix' })
        .flush(null);
      await serve(
        fixture,
        http,
        needsYouRoutes({ '/api/bill-suggestions': pageOf([suggestion()]) }),
      );

      expect(text(root)).toContain('Netflix looks like a monthly bill');
    });

    it('Add as a bill opens the bill form filled from the suggestion, writing nothing', async () => {
      const { fixture, http, root } = await suggested();

      button(root, 'Add as a bill').click();
      await settle(fixture);

      expect(TestBed.inject(Router).url).toBe('/bills?suggest=payee-netflix:acc-Current');
      expect(writes(http)).toEqual([]);
    });
  });

  describe('needs a category', () => {
    it('counts the rows, names the first payees, and opens them on Transactions', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/transactions': uncategorised(['Corner shop', null, 'Bakery'], 5) }),
      );

      expect(text(root)).toContain('5 charges need a category');
      expect(text(root)).toContain('Corner shop, No payee, Bakery');
      const link = Array.from(root.querySelectorAll('a')).find((a) => named(a) === 'Sort them');
      expect(link?.getAttribute('href')).toBe('/transactions?filter=uncategorised');
    });

    it('reads only the rows with no category', async () => {
      const { reads } = await open('MEMBER');

      expect(reads.find((url) => url.startsWith('/api/transactions'))).toContain(
        'uncategorised=true',
      );
    });
  });

  describe('the note under each answer', () => {
    /** Each kind's note, and the answer it is tied to for a screen reader. */
    const cases: [string, Routes, string, string][] = [
      [
        'a bill ask with one bill',
        { '/api/bill-matches': inbox({ asks: [ASK] }) },
        'Mark paid',
        'Marks VOLTA paid with this charge. No new money is recorded.',
      ],
      [
        'a bill ask with several bills',
        { '/api/bill-matches': inbox({ asks: [SHARED_ASK] }) },
        'Mark paid',
        'Marks the bill you choose paid with this charge. No new money is recorded.',
      ],
      [
        'Count the extra',
        { '/api/bill-matches': inbox({ asks: [EXTRA_ASK] }) },
        'Yes, count it',
        'Marks VOLTA paid with this charge. No new money is recorded.',
      ],
      [
        'a card payment’s extra',
        { '/api/bill-matches': inbox({ cardExtras: [CARD_EXTRA] }) },
        'Yes, count it',
        'Only the plan changes. No money moves either way.',
      ],
      [
        'an early payment',
        { '/api/bill-matches': inbox({ claimAsks: [CLAIM] }) },
        'Yes, that was it',
        "'Yes' logs nothing new. 'No' logs the bank's payment on Home loan.",
      ],
      [
        'a held bank payment',
        { '/api/bill-matches': inbox({ heldAsks: [HELD] }) },
        'Yes, record it',
        "Logs the bank's payment on Home loan. No new money is recorded.",
      ],
      [
        'a payment to one card',
        { '/api/bill-matches': inbox({ cardPaymentAsks: [CARD_PAYMENT] }) },
        'Yes, it paid US Bank',
        'Makes this charge the payment to US Bank. No new money is recorded.',
      ],
      [
        'a payment to one of several cards',
        {
          '/api/bill-matches': inbox({
            cardPaymentAsks: [
              {
                ...CARD_PAYMENT,
                cards: [...CARD_PAYMENT.cards, { cardId: 'citi', cardName: 'Citi' }],
              },
            ],
          }),
        },
        'Yes, choose the card',
        'Makes this charge a card payment. No new money is recorded.',
      ],
      [
        'Same one?',
        { '/api/bank-matches': page([SAME_ONE]) },
        'Same one',
        "'Same one' keeps your row and adds the bank's details. Nothing is counted twice.",
      ],
      [
        'Which account paid this?',
        { '/api/bank-pairs': { ...NO_PAIRS, questions: PAIRS.questions } },
        'Choose the account',
        'Pairing makes it one transfer. No money is added.',
      ],
      [
        'paid from outside',
        { '/api/bank-pairs': { ...NO_PAIRS, waiting: PAIRS.waiting } },
        'Yes, mark it',
        'Card charges stay unpaid.',
      ],
      [
        'kept by hand',
        { '/api/bills': billsPage([GYM]) },
        "It's paid",
        "'It's paid' takes £45.00 from Current.",
      ],
      [
        'kept by hand paying a debt',
        {
          '/api/bills': billsPage([
            keptBill('loan', 'Car loan', [due('2026-11-22')], { debtId: 'd', debtName: 'Car' }),
          ]),
        },
        "It's paid",
        "'It's paid' opens Mark paid, so you can say whether it pays down Car.",
      ],
      [
        'kept by hand with no account',
        {
          '/api/bills': billsPage([
            keptBill('gym', 'Gym', [due('2026-11-22')], { paidFromAccountId: null }),
          ]),
        },
        "It's paid",
        "You'll choose the account it came from.",
      ],
      [
        'a suggested bill',
        { '/api/bill-suggestions': pageOf([suggestion()]) },
        'Add as a bill',
        'Adding it plans £10.99 monthly. No money moves.',
      ],
    ];

    it.each(cases)(
      'for %s says what the tap moves, tied to its answer',
      async (_, routes, answer, note) => {
        const { root } = await open('MEMBER', needsYouRoutes(routes));

        expect(describedBy(root, button(root, answer))).toContain(note);
      },
    );

    it('for a bill ask with only Not this bill says it leaves the charge', async () => {
      const { root } = await open(
        'MEMBER',
        needsYouRoutes({ '/api/bill-matches': inbox({ asks: [NO_DATE_ASK] }) }),
      );

      expect(text(root)).toContain("'Not this bill' leaves the charge as it is.");
    });
  });

  describe('Done for you', () => {
    const done = (role: HouseholdRole = 'MEMBER') =>
      open(
        role,
        needsYouRoutes({
          '/api/bank-pairs': { ...NO_PAIRS, paired: PAIRS.paired },
          '/api/bill-matches': inbox({ marked: [MARK] }),
        }),
      );

    it('lists what was matched on its own, each with Undo', async () => {
      const { root } = await done();

      expect(text(root)).toContain('Done for you');
      expect(text(root)).toContain("Matched from your bank. Undo if anything's wrong.");
      expect(text(root)).toContain('Paired the £500.00 card payment from Current');
      expect(text(root)).toContain('Marked Water paid: £33.10 from Current');
    });

    it('Undo of a pair takes it back, with an Idempotency-Key', async () => {
      const { fixture, http, root } = await done();

      buttonFrom(root.querySelector('[aria-labelledby="needs-you-done"]')!, 'Undo').click();
      const undo = http.expectOne({ method: 'POST', url: '/api/bank-pairs/p1/undo' });
      expect(undo.request.headers.get(IDEMPOTENCY_KEY_HEADER)).toBeTruthy();
      undo.flush(null);
      await serve(
        fixture,
        http,
        needsYouRoutes({ '/api/bill-matches': inbox({ marked: [MARK] }) }),
      );

      expect(text(root)).toContain('Undone. Both are back as they were.');
      expect(text(root)).not.toContain('Paired the £500.00');
    });

    it('Undo of a bill marked paid takes that mark back', async () => {
      const { http, root } = await done();

      (root.querySelector('[aria-label="Undo Water"]') as HTMLButtonElement).click();

      http.expectOne({ method: 'POST', url: '/api/bill-matches/mark-1/undo' });
    });

    it('Hide all clears the matched pairs and the marked bills', async () => {
      const { fixture, http, root } = await done();

      button(root, 'Hide all').click();
      const pairs = http.expectOne({ method: 'POST', url: '/api/bank-pairs/dismiss' });
      const bills = http.expectOne({ method: 'POST', url: '/api/bill-matches/reviewed' });
      expect(pairs.request.body).toEqual({ ids: ['p1'] });
      expect(bills.request.body).toEqual({ ids: ['mark-1'] });
      pairs.flush(null);
      bills.flush(null);
      await serve(fixture, http, needsYouRoutes());

      expect(text(root)).not.toContain('Done for you');
    });

    it('gives a VIEWER the list with no Undo and no Hide all', async () => {
      const { root } = await done('VIEWER');

      expect(text(root)).toContain('Done for you');
      expect(buttonNames(root)).toEqual([]);
    });
  });

  describe('a VIEWER', () => {
    const everything = () =>
      needsYouRoutes({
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

    it('sees every question, is told who answers, and has no answer to press', async () => {
      const { root } = await open('VIEWER', everything());

      expect(text(root)).toContain('An owner or member answers these.');
      expect(text(root)).toContain('VOLTA: £142.10');
      expect(text(root)).toContain('CORNER SHOP');
      expect(text(root)).toContain('Kept by hand · Gym');
      expect(text(root)).toContain('Netflix looks like a monthly bill');
      expect(buttonNames(root)).toEqual([]);
    });

    it('sees no note, since there is no answer it explains', async () => {
      const { root } = await open('VIEWER', everything());

      expect(text(root)).not.toContain('No new money is recorded.');
      expect(text(root)).not.toContain("'It's paid' takes");
    });

    it('still has the link to sort the rows, and nothing was written', async () => {
      const { http, root } = await open('VIEWER', everything());

      const link = Array.from(root.querySelectorAll('a')).find((a) => named(a) === 'Sort them');
      expect(link).toBeDefined();
      expect(writes(http)).toEqual([]);
    });
  });
});
