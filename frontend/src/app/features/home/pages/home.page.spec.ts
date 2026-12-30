import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { OWNER, fakeAuth, settle } from '../../../testing/helpers';
import { Routes, refuse, serve, writes } from '../../../testing/serve';
import { NO_PAIRS } from '../../bank/data/bank-pairs.models';
import {
  ASK,
  CARD_EXTRA,
  CLAIM,
  HELD,
  MARK,
  PAIRS,
  candidates,
  candidatesUrl,
  connection,
  inbox,
  keptBill,
  needsYouRoutes,
  setupWith,
} from '../../needs-you/testing/needs-you-fixtures';
import {
  SUMMARY,
  WEEK,
  account,
  bill,
  billsPage,
  categoryRow,
  envelope,
  envelopePage,
  goal,
  goalPage,
  income,
  incomeList,
  occurrence,
  pageOf,
  paycheck,
  plan,
  spendingGroup,
  spendingReport,
} from '../testing/home-fixtures';
import { HomePage } from './home.page';

/**
 * Home (`dashboard.md`, *Redesign (A)*): each card reads its own endpoint for the device's month
 * and fails alone; *Needs you* shows the first three questions and answers them as its page does.
 */

const worth = (assetCount: number) => ({
  currency: 'GBP',
  netWorth: '141800.0000',
  assets: '410000.0000',
  accounts: '-200.0000',
  debts: '268000.0000',
  assetsByKind: [],
  notInTotal: [],
  trend: [],
  assetCount,
});

const NO_ADVICE = {
  period: '2026-11',
  currency: 'GBP',
  today: '2026-11-29',
  overBy: null,
  tips: [],
};

/** The month's bills: Rent paid, and Water due in December when the window reaches it. */
function monthBills(request: HttpRequest<unknown>) {
  const period = request.params.get('period');
  return billsPage([
    bill(`rent-${period}`, `Rent ${period}`, [occurrence(`${period}-01`, { status: 'PAID' })], {
      paidFromAccountId: 'acc-Linked',
    }),
    ...(period === '2026-12'
      ? [bill('water', 'Water', [occurrence('2026-12-02')], { paidFromAccountId: 'acc-Linked' })]
      : []),
  ]);
}

/** Every read Home makes, for one household in pounds with a little of everything. */
function homeRoutes(over: Routes = {}): Routes {
  return needsYouRoutes({
    '/api/periods/2026-11/summary': SUMMARY,
    '/api/periods/2026-11/advice': NO_ADVICE,
    '/api/bills': monthBills,
    '/api/income': incomeList([]),
    '/api/envelopes': envelopePage([envelope('Groceries', '750.0000', '42.1000')]),
    '/api/accounts': pageOf([
      account('Current', '57.5000'),
      account('Linked', '900.0000', { bank: { openQuestions: 0 } }),
    ]),
    '/api/goals': goalPage([goal('Japan', '890.0000', '3500.0000')]),
    '/api/debt-plan': plan(),
    '/api/reports/spending-by-category': spendingReport(
      spendingGroup('GBP', '780.0000', [categoryRow('c1', 'Groceries', '400.0000')]),
    ),
    '/api/net-worth': worth(0),
    '/api/net-worth/history': refuse(404, 'request-rejected'),
    '/api/bank-connections/status': refuse(404, 'request-rejected'),
    '/api/check-ins/current': WEEK,
    '/api/release-notes': { releases: [] },
    ...over,
  });
}

async function render(role: HouseholdRole = 'OWNER', routes: Routes = homeRoutes()) {
  const made = setupWith(HomePage, role);
  const reads = await serve(made.fixture, made.http, routes);
  return { ...made, fixture: made.fixture as ComponentFixture<HomePage>, reads };
}

const named = (element: Element | null) => element?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

const headings = (root: HTMLElement): string[] =>
  Array.from(root.querySelectorAll('h2')).map(named);

/** The card whose heading is `heading`. */
const card = (root: HTMLElement, heading: string): HTMLElement | null =>
  Array.from(root.querySelectorAll<HTMLElement>('section')).find(
    (section) => named(section.querySelector('h2')) === heading,
  ) ?? null;

const buttonNamed = (root: Element, name: string) =>
  Array.from(root.querySelectorAll('button')).find((one) => named(one) === name);

const CARDS = ['Goals and debt', 'Coming up', 'Envelopes', 'Spending by category', 'Accounts'];

describe('HomePage', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 29, 9, 0));
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
  });

  describe('the cards', () => {
    it('says the date, not a greeting, and leads with what is left', async () => {
      const { root } = await render();

      expect(root.textContent).toContain('Sunday, November 29 · 1 day to go');
      expect(root.textContent).not.toContain('Good morning');
      expect(named(root.querySelector('h1'))).toBe('£837.00 left for November');
    });

    it('reads every card for the device’s month', async () => {
      const { root, reads } = await render();

      expect(headings(root)).toEqual(CARDS);
      expect(reads).toContain('/api/periods/2026-11/summary');
      expect(reads).toContain(
        '/api/envelopes?period=2026-11&includeArchived=false&page=0&size=200',
      );
      expect(reads).toContain('/api/reports/spending-by-category?from=2026-11&to=2026-11');
      expect(card(root, 'Accounts')?.textContent).toContain('£57.50');
      expect(card(root, 'Goals and debt')?.textContent).toContain('Japan');
      // The prompt says what the server counted, and opens the check-in.
      expect(root.querySelector('aside')?.textContent).toContain(
        '3 charges waiting on a category.',
      );
    });

    it('reads next month’s bills and pay too when the two weeks ahead cross month end', async () => {
      const { root, reads } = await render();

      expect(reads).toContain('/api/bills?period=2026-12&includeInactive=false');
      expect(reads).toContain('/api/income?period=2026-12&includeInactive=false');
      expect(card(root, 'Coming up')?.textContent).toContain('Water');
    });

    it('reads only this month’s bills and pay when the window stays inside it', async () => {
      vi.setSystemTime(new Date(2026, 10, 10, 9, 0));
      const { reads } = await render(
        'OWNER',
        homeRoutes({ '/api/periods/2026-11/advice': NO_ADVICE }),
      );

      expect(reads.filter((url) => url.startsWith('/api/bills?'))).not.toContain(
        '/api/bills?period=2026-12&includeInactive=false',
      );
      expect(reads.filter((url) => url.startsWith('/api/income?'))).toEqual([
        '/api/income?period=2026-11&includeInactive=false',
      ]);
    });

    it('lists paychecks still to come in Coming up, beside the bills', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({
          '/api/income': (request: HttpRequest<unknown>) =>
            incomeList(
              request.params.get('period') === '2026-12'
                ? [income('pay', 'Salary', [paycheck('2026-12-01')])]
                : [],
            ),
        }),
      );

      expect(card(root, 'Coming up')?.textContent).toContain('Salary');
      expect(card(root, 'Coming up')?.textContent).toContain('+£1,600.00');
    });

    it('lists the bills alone when the pay cannot be read', async () => {
      const { root } = await render('OWNER', homeRoutes({ '/api/income': refuse(500) }));

      expect(card(root, 'Coming up')?.textContent).toContain('Water');
      expect(card(root, 'Coming up')?.textContent).not.toContain("Couldn't load this.");
    });

    it('fails one card alone, and Try again reads only that card', async () => {
      let goalReads = 0;
      const { fixture, http, root } = await render(
        'OWNER',
        homeRoutes({
          '/api/goals': () =>
            ++goalReads === 1 ? refuse(500) : goalPage([goal('Japan', '890.0000', '3500.0000')]),
        }),
      );

      const failed = card(root, 'Goals and debt');
      expect(failed?.textContent).toContain("Couldn't load this.");
      expect(card(root, 'Accounts')?.textContent).toContain('Current');
      buttonNamed(failed!, 'Try again')?.click();
      const reads = await serve(
        fixture,
        http,
        homeRoutes({ '/api/goals': goalPage([goal('Japan', '890.0000', '3500.0000')]) }),
      );

      expect(reads.map((url) => url.split('?')[0])).toEqual(['/api/goals']);
      expect(card(root, 'Goals and debt')?.textContent).toContain('Japan');
    });

    it('fails the hero alone, says so, and Try again reads the summary again', async () => {
      const { fixture, http, root } = await render(
        'OWNER',
        homeRoutes({ '/api/periods/2026-11/summary': refuse(500) }),
      );

      expect(named(root.querySelector('h1'))).toBe("Couldn't load November.");
      expect(headings(root)).toEqual(CARDS);
      buttonNamed(root, 'Try again')?.click();
      const reads = await serve(fixture, http, homeRoutes());

      expect(reads).toEqual(['/api/periods/2026-11/summary']);
      expect(named(root.querySelector('h1'))).toContain('£837.00 left for November');
    });

    it('has no debt line for a household with no debts', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({ '/api/debt-plan': plan({ debtCount: 0, currencies: [] }) }),
      );

      expect(card(root, 'Goals and debt')?.textContent).not.toContain('owed');
    });

    it('adds net worth to Accounts once the household has an asset, restating the server', async () => {
      const { root } = await render('OWNER', homeRoutes({ '/api/net-worth': worth(1) }));

      expect(card(root, 'Accounts')?.textContent).toContain('Net worth');
      expect(card(root, 'Accounts')?.textContent).toContain('£141,800.00');
      // The history read 404s, as on a server a release behind: the figure stays, with no line.
      expect(card(root, 'Accounts')?.querySelector('app-sparkline')).toBeNull();
    });

    it('draws net worth over time once the history answers, asking for all of it', async () => {
      const { root, reads } = await render(
        'OWNER',
        homeRoutes({
          '/api/net-worth': worth(1),
          '/api/net-worth/history': {
            currency: 'GBP',
            startsOn: '2026-01-31',
            startsWith: null,
            points: [
              {
                day: '2026-01-31',
                netWorth: '120000.0000',
                assets: '0',
                accounts: '0',
                debts: '0',
              },
              {
                day: '2026-11-29',
                netWorth: '141800.0000',
                assets: '0',
                accounts: '0',
                debts: '0',
              },
            ],
            parts: [],
          },
        }),
      );

      expect(reads).toContain('/api/net-worth/history?range=all');
      expect(
        card(root, 'Accounts')?.querySelector('app-sparkline')?.getAttribute('aria-label'),
      ).toBe('Net worth: £120,000.00 on Jan 31, 2026, £141,800.00 today');
    });

    it('never asks for net worth history while there is no figure to show', async () => {
      const { reads } = await render();

      expect(reads.some((url) => url.startsWith('/api/net-worth/history'))).toBe(false);
    });

    it('shows no net worth when it cannot be read', async () => {
      const { root } = await render('OWNER', homeRoutes({ '/api/net-worth': refuse(500) }));

      expect(card(root, 'Accounts')?.textContent).not.toContain('Net worth');
      expect(card(root, 'Accounts')?.textContent).toContain('£57.50');
    });

    it('hides the check-in prompt when it cannot be read', async () => {
      const { root } = await render('OWNER', homeRoutes({ '/api/check-ins/current': refuse(500) }));

      expect(root.querySelector('aside')).toBeNull();
      expect(headings(root)).toEqual(CARDS);
    });

    it('shows the tips beside the hero, with Pay for a member and no Dismiss (#31)', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({
          '/api/periods/2026-11/advice': {
            ...NO_ADVICE,
            overBy: {
              amount: '90.0000',
              fromSpending: '90.0000',
              planned: '0.0000',
              notFromAnAccount: '0.0000',
              accounts: [
                {
                  accountId: 'acc-citi',
                  accountName: 'CITI',
                  accountType: 'CREDIT_CARD',
                  amount: '90.0000',
                  coverFrom: null,
                  dueDate: null,
                  owed: '90.0000',
                  incomeCovers: null,
                },
              ],
            },
            tips: [
              {
                key: 'card-interest:acc-citi:2026-12-15',
                kind: 'PAY_CARD_TO_AVOID_INTEREST',
                accountId: 'acc-citi',
                accountName: 'CITI',
                fromAccountId: 'acc-current',
                fromAccountName: 'Current',
                amount: '1240.0000',
                dueDate: '2026-12-15',
                interest: '34.0000',
                apr: '24.990',
                days: 40,
                fromBalance: '3000.0000',
                billsBefore: '0.0000',
                incomeBefore: '0.0000',
                lowestBalance: '1760.0000',
                left: null,
                cards: [],
              },
            ],
          },
        }),
      );
      const tips = card(root, 'Tips');

      expect(root.textContent).toContain('£90.00 more than planned is on CITI.');
      expect(tips?.textContent).toContain('Pay CITI £1,240.00 from Current');
      expect(
        tips?.querySelector('a[href="/accounts/acc-citi/card?pay=acc-current"]'),
      ).not.toBeNull();
      expect(tips?.querySelector('button.btn')).toBeNull();
    });
  });

  describe('a household being set up', () => {
    it('welcomes a household with no open account in place of the cards', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({ '/api/accounts': pageOf([account('Old', '0.0000', { archived: true })]) }),
      );

      expect(named(root.querySelector('h1'))).toBe('Welcome, Alex');
      expect(headings(root)).not.toContain('Coming up');
    });

    it('ticks the plan step from the bills read and the envelope step from the envelopes', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({
          '/api/accounts': pageOf([]),
          '/api/envelopes': envelopePage([]),
        }),
      );

      const steps = Array.from(root.querySelectorAll('ol > li')).map(named);
      expect(steps[0]).toContain('Add an account by hand');
      expect(steps[1]).toContain('Done');
      expect(steps[2]).toContain('Add an envelope');
    });

    it('tells a VIEWER the household is being set up, with nothing to press', async () => {
      const { root } = await render('VIEWER', homeRoutes({ '/api/accounts': pageOf([]) }));

      expect(root.textContent).toContain('Your household is still being set up.');
      expect(root.querySelectorAll('button')).toHaveLength(0);
    });

    it('says how far set-up has got, and Continue goes to the next step', async () => {
      const { root } = await render('OWNER', homeRoutes({ '/api/envelopes': envelopePage([]) }));

      expect(named(root.querySelector('.setup-line'))).toBe('Set-up: 2 of 3 done Continue');
      expect(root.querySelector('.setup-line a')?.getAttribute('href')).toBe('/budget');
    });

    it('sends set-up to Bills & income while nothing is planned', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({ '/api/envelopes': envelopePage([]), '/api/bills': billsPage([]) }),
      );

      expect(named(root.querySelector('.setup-line'))).toBe('Set-up: 1 of 3 done Continue');
      expect(root.querySelector('.setup-line a')?.getAttribute('href')).toBe('/bills');
    });

    it('says nothing of set-up once all three are done, or to a VIEWER', async () => {
      const done = await render();
      expect(done.root.querySelector('.setup-line')).toBeNull();
      TestBed.resetTestingModule();

      const viewer = await render('VIEWER', homeRoutes({ '/api/envelopes': envelopePage([]) }));
      expect(viewer.root.querySelector('.setup-line')).toBeNull();
    });
  });

  describe('Needs you', () => {
    const questions = () =>
      homeRoutes({
        '/api/bill-matches': inbox({ asks: [ASK], cardExtras: [CARD_EXTRA], heldAsks: [HELD] }),
        '/api/bills': (request: HttpRequest<unknown>) =>
          request.params.get('period') === '2026-11'
            ? billsPage([
                keptBill('gym', 'Gym', [occurrence('2026-11-30', { expectedAmount: '45.0000' })]),
              ])
            : billsPage([]),
      });

    it('shows the first three questions, the count, and See all', async () => {
      const { root } = await render('OWNER', questions());
      const needsYou = card(root, 'Needs you')!;

      expect(needsYou.textContent).toContain('4 open');
      expect(needsYou.textContent).toContain('VOLTA: £142.10');
      expect(needsYou.textContent).toContain('Count the extra £1,350.00');
      expect(needsYou.textContent).toContain('Your bank paid Mortgage');
      expect(needsYou.textContent).not.toContain('Kept by hand · Gym');
      expect(needsYou.querySelector('a[href="/needs-you"]')).not.toBeNull();
    });

    it('answers as the page does, then reads again what the answer moved', async () => {
      const routes = homeRoutes({
        '/api/bills': (request: HttpRequest<unknown>) =>
          request.params.get('period') === '2026-11'
            ? billsPage([
                keptBill('gym', 'Gym', [occurrence('2026-11-30', { expectedAmount: '45.0000' })]),
              ])
            : billsPage([]),
        [candidatesUrl('gym', '2026-11-30')]: candidates(),
      });
      const { fixture, http, root } = await render('OWNER', routes);

      buttonNamed(root, "It's paid")!.click();
      await serve(fixture, http, routes);
      const write = http.expectOne({ method: 'PUT', url: '/api/bills/gym/occurrences/2026-11-30' });
      expect(write.request.body).toEqual({
        status: 'PAID',
        today: '2026-11-29',
        requireTransaction: true,
        paidFromAccountId: 'acc-Current',
      });
      write.flush(occurrence('2026-11-30', { status: 'PAID' }));
      const reads = await serve(fixture, http, homeRoutes());

      // The hero, Coming up, the balances, the envelopes and the spending say what is true now.
      const read = reads.map((url) => url.split('?')[0]);
      expect(read).toContain('/api/periods/2026-11/summary');
      expect(read).toContain('/api/accounts');
      expect(read).toContain('/api/envelopes');
      expect(read).toContain('/api/reports/spending-by-category');
      expect(read.filter((url) => url === '/api/bills').length).toBeGreaterThanOrEqual(2);
      expect(card(root, 'Needs you')?.textContent).toContain('Gym marked paid.');
    });

    it('gives a VIEWER the questions and no answer, and writes nothing', async () => {
      const { http, root } = await render('VIEWER', questions());

      expect(card(root, 'Needs you')?.textContent).toContain('VOLTA: £142.10');
      // Only the hero's "How is this worked out?", which opens words and writes nothing.
      expect(root.querySelectorAll('button:not([aria-expanded])')).toHaveLength(0);
      expect(writes(http)).toEqual([]);
    });

    it('is left out when nothing needs an answer and banks are not in use', async () => {
      const { root } = await render();

      expect(headings(root)).not.toContain('Needs you');
    });

    it('says everything is handled, and when the banks were checked, where they are in use', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({
          '/api/bank-connections': pageOf([
            connection({ lastSyncAt: new Date(2026, 10, 29, 6, 0).toISOString() }),
          ]),
        }),
      );
      const needsYou = card(root, 'Needs you')!;

      expect(needsYou.textContent).toContain('Everything else is handled.');
      expect(needsYou.textContent).toContain('Banks checked 6:00 AM');
      expect(needsYou.textContent).not.toContain('open');
    });

    it('cuts the three across kinds in the page’s order', async () => {
      const { root } = await render(
        'OWNER',
        homeRoutes({
          '/api/bill-matches': inbox({ claimAsks: [CLAIM] }),
          '/api/bank-pairs': PAIRS,
        }),
      );
      const needsYou = card(root, 'Needs you')!;

      expect(needsYou.textContent).toContain('Was your £1,800.00 payment');
      expect(needsYou.textContent).toContain('Which account paid this?');
      expect(needsYou.textContent).toContain("Paid from an account Nightjar Budget doesn't track?");
    });
  });

  describe('the matched line', () => {
    const matched = (role: HouseholdRole = 'OWNER') =>
      render(
        role,
        homeRoutes({
          '/api/bank-pairs': { ...NO_PAIRS, paired: PAIRS.paired },
          '/api/bill-matches': inbox({ marked: [MARK] }),
        }),
      );

    it('says once what was matched, naming the bills, and Review opens Needs you', async () => {
      const { root } = await matched();
      const line = root.querySelector('.matched-line')!;

      expect(named(line)).toContain('2 matched from your bank');
      expect(named(line)).toContain('Water is marked paid.');
      expect(line.querySelector('a')?.getAttribute('href')).toBe('/needs-you');
    });

    it('Hide clears both the pairs and the marks it counted', async () => {
      const { fixture, http, root } = await matched();

      buttonNamed(root.querySelector('.matched-line')!, 'Hide')!.click();
      const pairs = http.expectOne({ method: 'POST', url: '/api/bank-pairs/dismiss' });
      const bills = http.expectOne({ method: 'POST', url: '/api/bill-matches/reviewed' });
      expect(pairs.request.body).toEqual({ ids: ['p1'] });
      expect(bills.request.body).toEqual({ ids: ['mark-1'] });
      pairs.flush(null);
      bills.flush(null);
      await serve(fixture, http, homeRoutes());

      expect(root.querySelector('.matched-line')).toBeNull();
    });

    it('gives a VIEWER nothing to hide', async () => {
      const { root } = await matched('VIEWER');

      expect(root.querySelector('.matched-line')).not.toBeNull();
      expect(buttonNamed(root, 'Hide')).toBeUndefined();
    });

    it('draws nothing with nothing matched, or on a server without bank connections', async () => {
      const quiet = await render();
      expect(quiet.root.querySelector('.matched-line')).toBeNull();
      TestBed.resetTestingModule();

      const behind = await render(
        'OWNER',
        homeRoutes({
          '/api/bank-pairs': refuse(404, 'request-rejected'),
          '/api/bank-matches': refuse(404, 'request-rejected'),
        }),
      );
      expect(behind.root.querySelector('.matched-line')).toBeNull();
      expect(behind.root.querySelector('[role="alert"]')).toBeNull();
    });
  });

  it('asks nothing and shows the invitation to someone with no household', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: AuthService, useValue: fakeAuth({ ...OWNER, household: null }) },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(HomePage);
    await settle(fixture);

    expect((fixture.nativeElement as HTMLElement).querySelector('app-no-household')).not.toBeNull();
    // The release notes are everybody's; nothing about money is asked for.
    expect(
      http.match((request) => request.url !== '/api/release-notes').map((one) => one.request.url),
    ).toEqual([]);
  });
});
