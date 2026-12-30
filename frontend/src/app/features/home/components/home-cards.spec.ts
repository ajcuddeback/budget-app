import { Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { settle } from '../../../testing/helpers';
import {
  NOTHING_PLANNED,
  OVER_PLAN,
  SUMMARY,
  WITH_PARTS,
  account,
  bill,
  categoryRow,
  envelope,
  envelopePage,
  goal,
  goalPage,
  group,
  income,
  occurrence,
  pageOf,
  paycheck,
  plan,
  spendingGroup,
  spendingReport,
} from '../testing/home-fixtures';
import { AccountsCardComponent } from './accounts-card.component';
import { ComingUpCardComponent, comingUp } from './coming-up-card.component';
import { EnvelopesCardComponent } from './envelopes-card.component';
import { GoalsDebtCardComponent } from './goals-debt-card.component';
import { HomeHeroComponent } from './hero.component';
import { SpendingCardComponent } from '../../../shared/components/spending-card.component';
import { HomeWelcomeComponent } from './welcome.component';

async function render<T>(
  component: Type<T>,
  inputs: Record<string, unknown>,
): Promise<ComponentFixture<T>> {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(component);
  for (const [name, value] of Object.entries(inputs)) {
    fixture.componentRef.setInput(name, value);
  }
  await settle(fixture);
  return fixture;
}

/** What a reader sees, each piece of text apart, whitespace collapsed. */
function said(element: Node): string {
  const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
  const pieces: string[] = [];
  while (walker.nextNode()) {
    pieces.push(walker.currentNode.textContent ?? '');
  }
  return pieces.join(' ').replace(/\s+/g, ' ').trim();
}

const text = (fixture: ComponentFixture<unknown>): string => said(fixture.nativeElement as Node);

const element = (fixture: ComponentFixture<unknown>): HTMLElement =>
  fixture.nativeElement as HTMLElement;

const rows = (fixture: ComponentFixture<unknown>): string[] =>
  Array.from(element(fixture).querySelectorAll('li')).map(said);

const links = (fixture: ComponentFixture<unknown>): (string | null)[] =>
  Array.from(element(fixture).querySelectorAll('a')).map((link) => link.getAttribute('href'));

const buttons = (fixture: ComponentFixture<unknown>): string[] =>
  Array.from(element(fixture).querySelectorAll('button')).map(said);

describe('HomeHeroComponent', () => {
  const hero = (inputs: Record<string, unknown> = {}) =>
    render(HomeHeroComponent, {
      summary: WITH_PARTS,
      state: 'ready',
      monthName: 'November',
      today: '2026-11-20',
      canWrite: true,
      ...inputs,
    });
  /** As a screen reader names it: the amount's element and the words around it, one line. */
  const headline = (fixture: ComponentFixture<unknown>) =>
    (element(fixture).querySelector('h1')?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const bar = (fixture: ComponentFixture<unknown>) =>
    element(fixture).querySelector('[data-testid="month-bar"]');
  /** The month bar's text equivalent, row by row. */
  const table = (fixture: ComponentFixture<unknown>) =>
    Array.from(element(fixture).querySelectorAll('table tr')).map(said);

  it('says the date and the days to go instead of a greeting', async () => {
    const fixture = await hero();

    expect(said(element(fixture).querySelector('.when') as Node)).toBe(
      'Friday, November 20 · 10 days to go',
    );
    expect(text(fixture)).not.toMatch(/Good (morning|afternoon|evening)/);
  });

  it('leads with what is left, the amount in its own element', async () => {
    const fixture = await hero();

    expect(headline(fixture)).toBe('£837.00 left for November');
    expect(element(fixture).querySelector('h1 .amount')?.textContent?.trim()).toBe('£837.00');
  });

  it('says how far over plan the month is, without a minus, with the alert mark', async () => {
    const fixture = await hero({ summary: OVER_PLAN });

    expect(headline(fixture)).toBe('£180.00 over plan');
    expect(element(fixture).querySelector('h1 app-icon')).not.toBeNull();
  });

  it('says nothing is left, in figures, when exactly nothing is', async () => {
    const fixture = await hero({
      summary: { ...WITH_PARTS, left: '0.0000', committed: '3200.0000' },
    });

    expect(headline(fixture)).toBe('£0.00 left for November');
  });

  it('draws the month bar, its text equivalent stating every part from the summary', async () => {
    const fixture = await hero();

    expect(bar(fixture)?.getAttribute('aria-hidden')).toBe('true');
    expect(table(fixture)).toEqual([
      'Coming in £3,200.00',
      'Bills £900.00',
      'Envelopes £750.00',
      'Debt payments £603.00',
      'Goals £110.00',
      'Left £837.00',
    ]);
    expect(text(fixture)).toContain('Left £837.00');
  });

  it('gives each part of the bar its own colour, its key and small bar the same', async () => {
    const fixture = await hero();

    const parts = (selector: string) =>
      Array.from(element(fixture).querySelectorAll(selector)).map(
        (one) => one.className.match(/p-(\w+)/)?.[1],
      );
    expect(parts('.track .seg:not(.rest)')).toEqual(['bills', 'envelopes', 'debt', 'goals']);
    expect(parts('.labels li:not(.rest)')).toEqual(['bills', 'envelopes', 'debt', 'goals']);
    expect(element(fixture).querySelectorAll('.labels li .swatch')).toHaveLength(4);
  });

  it('over plan, marks what comes in and names what ran past it, in words', async () => {
    const fixture = await hero({ summary: OVER_PLAN });

    expect(text(fixture)).toContain('Coming in £3,200.00');
    expect(table(fixture)).toContain('Overspent £900.00');
    expect(table(fixture)).toContain('Not in plan £117.00');
    expect(table(fixture)).toContain('Left -£180.00');
    expect(element(fixture).querySelector('.past')).not.toBeNull();
  });

  it('draws no bar for a server that sends no committed figure', async () => {
    const fixture = await hero({ summary: SUMMARY });

    expect(bar(fixture)).toBeNull();
    expect(headline(fixture)).toBe('£837.00 left for November');
  });

  it('says nothing is planned, with an empty bar saying what fills it, and Add a paycheck', async () => {
    const fixture = await hero({ summary: NOTHING_PLANNED });

    expect(headline(fixture)).toBe('Nothing planned for November yet.');
    expect(text(fixture)).toContain('Your paychecks and bills fill this bar');
    expect(links(fixture)).toEqual(['/bills']);
    expect(text(fixture)).not.toContain('Bills to pay');
  });

  it('offers a VIEWER nothing to add when nothing is planned', async () => {
    const fixture = await hero({ summary: NOTHING_PLANNED, canWrite: false });

    expect(headline(fixture)).toBe('Nothing planned for November yet.');
    expect(links(fixture)).toEqual([]);
  });

  it('restates the summary’s income, committed and bills, and nothing else', async () => {
    const fixture = await hero();

    const figures = Array.from(element(fixture).querySelectorAll('dl > div')).map(said);
    expect(figures).toEqual([
      'Coming in £3,200.00',
      'Planned out £2,363.00',
      'Bills to pay £266.00 of £1,200.00',
    ]);
  });

  it('leaves out Planned out from a server that sends no committed figure, and bills when none', async () => {
    const fixture = await hero({ summary: { ...SUMMARY, bills: '0.0000' } });

    const figures = Array.from(element(fixture).querySelectorAll('dl > div')).map(said);
    expect(figures).toEqual(['Coming in £3,200.00']);
  });

  it('counts the days to go, one, and the last day', async () => {
    expect(text(await hero())).toContain('10 days to go');
    TestBed.resetTestingModule();
    expect(text(await hero({ today: '2026-11-29' }))).toContain('1 day to go');
    TestBed.resetTestingModule();
    expect(text(await hero({ today: '2026-11-30' }))).toContain('Last day of November');
  });

  it('says a failed read in words and Try again asks for it again', async () => {
    const fixture = await hero({ summary: null, state: 'failed' });
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);

    expect(headline(fixture)).toBe("Couldn't load November.");
    expect(bar(fixture)).toBeNull();
    element(fixture).querySelector('button')?.click();

    expect(retried).toBe(1);
  });

  it('shows a loading shape and no headline while the summary is read', async () => {
    const fixture = await hero({ summary: null, state: 'loading' });

    expect(element(fixture).querySelector('[role="status"]')).not.toBeNull();
    expect(element(fixture).querySelector('h1')).toBeNull();
  });

  it('explains how it is worked out when asked', async () => {
    const fixture = await hero();

    element(fixture).querySelector<HTMLButtonElement>('button')?.click();
    await settle(fixture);

    expect(text(fixture)).toContain(
      "What's left is what comes in this month, less everything already planned",
    );
  });
});

describe('comingUp', () => {
  const today = '2026-11-29';

  it('lists a paycheck not yet received within the fourteen days', () => {
    const rows = comingUp(
      [],
      [
        income('pay', 'Salary', [
          paycheck('2026-11-28'),
          paycheck('2026-12-01'),
          paycheck('2026-12-05', { received: true }),
          paycheck('2026-12-12'),
          paycheck('2026-12-13'),
        ]),
      ],
      today,
    );

    expect(rows.map((row) => `${row.kind} ${row.date}`)).toEqual([
      'pay 2026-12-01',
      'pay 2026-12-12',
    ]);
  });

  it('puts overdue bills first, then by date, bills before pay on the same day', () => {
    const rows = comingUp(
      [
        bill('rent', 'Rent', [occurrence('2026-12-01')]),
        bill('phone', 'Phone', [occurrence('2026-11-02', { overdue: true })]),
      ],
      [income('pay', 'Salary', [paycheck('2026-12-01'), paycheck('2026-11-30')])],
      today,
    );

    expect(rows.map((row) => `${row.name} ${row.date}`)).toEqual([
      'Phone 2026-11-02',
      'Salary 2026-11-30',
      'Rent 2026-12-01',
      'Salary 2026-12-01',
    ]);
  });

  it('lists everything in the window: the timeline has a place for each day', () => {
    const rows = comingUp(
      [
        bill(
          'gym',
          'Gym',
          ['01', '02', '03', '04'].map((day) => occurrence(`2026-12-${day}`)),
        ),
      ],
      [income('pay', 'Salary', [paycheck('2026-12-05'), paycheck('2026-12-06')])],
      today,
    );

    expect(rows.map((row) => row.date)).toEqual([
      '2026-12-01',
      '2026-12-02',
      '2026-12-03',
      '2026-12-04',
      '2026-12-05',
      '2026-12-06',
    ]);
  });

  it('lists a date read in two months once', () => {
    const salary = income('pay', 'Salary', [paycheck('2026-12-01')]);

    expect(comingUp([], [salary, salary], today)).toHaveLength(1);
  });
});

describe('ComingUpCardComponent', () => {
  const today = '2026-11-29';
  /** The timeline's stops that have something on them, as a reader hears each. */
  const stops = (fixture: ComponentFixture<unknown>) =>
    Array.from(element(fixture).querySelectorAll('ol > li:not([aria-hidden])')).map(said);
  const days = (fixture: ComponentFixture<unknown>) =>
    element(fixture).querySelectorAll('ol > li').length;

  it('starts with what is overdue, then each of the fourteen days, money in above money out', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [
        bill('b1', 'Rent', [occurrence('2026-11-01', { expectedAmount: '1200.0000' })]),
        bill('b2', 'Phone', [
          occurrence('2026-11-20', { expectedAmount: '25.5000', overdue: true }),
        ]),
        bill('b3', 'Gym', [
          occurrence('2026-11-29', { expectedAmount: '40.0000' }),
          occurrence('2026-12-12', { expectedAmount: '40.0000' }),
          occurrence('2026-12-13', { expectedAmount: '40.0000' }),
        ]),
        bill('b4', 'Internet', [occurrence('2026-11-30', { expectedAmount: '71.9900' })]),
        bill('b6', 'Paid already', [
          occurrence('2026-11-30', { status: 'PAID', actualAmount: '9.0000' }),
        ]),
      ],
      income: [income('pay', 'Salary', [paycheck('2026-11-30', { plannedAmount: '1600.0000' })])],
    });

    expect(days(fixture)).toBe(15);
    expect(stops(fixture)).toEqual([
      'Overdue Phone \u2212£25.50',
      'Today Gym \u2212£40.00',
      '30 Monday, Nov 30 Salary +£1,600.00 Internet \u2212£71.99',
      '12 Saturday, Dec 12 Gym \u2212£40.00',
    ]);
    // Every day of the window has its stop; the ones with nothing on them are only an axis.
    expect(element(fixture).querySelectorAll('ol > li[aria-hidden="true"]')).toHaveLength(11);
  });

  it('names a month’s first day by its month, and counts what does not fit on a day', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: ['A', 'B', 'C', 'D', 'E'].map((name) =>
        bill(name, name, [occurrence('2026-12-01', { expectedAmount: '1.0000' })]),
      ),
    });

    const stop = stops(fixture)[0];
    expect(stop).toContain('Dec 1');
    expect(stop).toContain('+2 more');
    expect(stop).not.toContain('D \u2212£1.00');
  });

  it('says which way money moves by sign and place, not colour alone', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [bill('b1', 'Gym', [occurrence('2026-11-30')])],
      income: [income('pay', 'Salary', [paycheck('2026-11-30')])],
    });

    expect(element(fixture).querySelector('.ins')?.textContent).toContain('+£1,600.00');
    expect(element(fixture).querySelector('.outs')?.textContent).toContain('\u2212');
    expect(text(fixture)).toContain('Money in');
    expect(text(fixture)).toContain('Money out');
  });

  it('keeps the link to where a bill is paid', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [
        {
          ...bill('b1', 'Phone', [occurrence('2026-11-30')]),
          payAtUrl: 'https://pay.example.test/bill',
          payAtHost: 'pay.example.test',
        },
      ],
    });

    expect(links(fixture)).toContain('https://pay.example.test/bill');
  });

  it('reaches the last of the fourteen days and not the day after', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [
        bill('b3', 'Gym', [
          occurrence('2026-12-12', { expectedAmount: '40.0000' }),
          occurrence('2026-12-13', { expectedAmount: '40.0000' }),
        ]),
      ],
    });

    expect(stops(fixture)).toEqual(['12 Saturday, Dec 12 Gym \u2212£40.00']);
  });

  it('names its bills in their own direction-neutral element', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [bill('b1', 'إيجار', [occurrence('2026-11-30')])],
    });

    expect(element(fixture).querySelector('[dir="auto"]')?.textContent).toBe('إيجار');
  });

  it('keeps the axis and says nothing is due in the next two weeks', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [bill('b1', 'Rent', [occurrence('2026-12-20')])],
    });

    expect(days(fixture)).toBe(14);
    expect(element(fixture).querySelector('p.card-note')?.textContent?.trim()).toBe(
      'Nothing due in the next two weeks',
    );
    expect(text(fixture)).not.toContain('Money in');
  });
});

describe('EnvelopesCardComponent', () => {
  it('shows the four with least left as a share, the open ones only', async () => {
    const fixture = await render(EnvelopesCardComponent, {
      monthName: 'November 2026',
      page: envelopePage([
        envelope('Groceries', '750.0000', '42.1000'),
        envelope('Fuel', '120.0000', '60.0000'),
        envelope('Eating out', '100.0000', '-18.0000'),
        envelope('Gifts', '0.0000', '0.0000'),
        envelope('Clothes', '200.0000', '190.0000'),
        { ...envelope('Old', '10.0000', '-99.0000'), archived: true },
      ]),
    });

    // A zero amount has no share and sorts first; then over, then least left of its amount.
    expect(rows(fixture)).toEqual([
      'Gifts £0.00 left of £0.00',
      'Eating out Over by £18.00',
      'Groceries £42.10 left of £750.00',
      'Fuel £60.00 left of £120.00',
    ]);
    expect(text(fixture)).toContain("Bars show what's left in each envelope.");
  });

  it('draws what is left as a bar: low under a fifth, outlined when over, hidden from assistive tech', async () => {
    const fixture = await render(EnvelopesCardComponent, {
      monthName: 'November 2026',
      page: envelopePage([
        envelope('Groceries', '750.0000', '42.1000'),
        envelope('Fuel', '120.0000', '60.0000'),
        envelope('Eating out', '100.0000', '-18.0000'),
      ]),
    });

    const tracks = Array.from(element(fixture).querySelectorAll<HTMLElement>('li .track'));
    expect(tracks.map((track) => track.className.match(/is-(\w+)/)?.[1])).toEqual([
      'over',
      'low',
      'ok',
    ]);
    expect(tracks.every((track) => track.getAttribute('aria-hidden') === 'true')).toBe(true);
    expect(tracks[2].querySelector<HTMLElement>('.fill')?.style.inlineSize).toBe('50%');
    // Over is said in words with its icon, never by the outline alone.
    expect(rows(fixture)[0]).toContain('Over by £18.00');
    expect(element(fixture).querySelector('li .is-over app-icon')).not.toBeNull();
  });

  it('breaks a tie by name', async () => {
    const fixture = await render(EnvelopesCardComponent, {
      monthName: 'November 2026',
      page: envelopePage([
        envelope('Zoo', '100.0000', '50.0000'),
        envelope('Art', '200.0000', '100.0000'),
      ]),
    });

    expect(rows(fixture).map((row) => row.split(' ')[0])).toEqual(['Art', 'Zoo']);
  });

  it('says there are none for the month', async () => {
    const fixture = await render(EnvelopesCardComponent, {
      monthName: 'November 2026',
      page: envelopePage([]),
    });

    expect(text(fixture)).toBe('No envelopes for November 2026');
    expect(element(fixture).querySelectorAll('.track.ghost')).toHaveLength(3);
  });
});

describe('AccountsCardComponent', () => {
  it('lists up to six open ones in the endpoint’s order, with no total', async () => {
    const names = ['Current', 'Savings', 'Card', 'Cash', 'Joint', 'ISA', 'Pension'];
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([
        account('Closed', '1.0000', { archived: true }),
        ...names.map((name, index) =>
          account(name, `${index + 1}00.0000`, name === 'Current' ? { lastFour: '4412' } : {}),
        ),
      ]),
    });

    expect(rows(fixture)).toEqual([
      'Current •4412 £100.00 By hand',
      'Savings £200.00 By hand',
      'Card £300.00 By hand',
      'Cash £400.00 By hand',
      'Joint £500.00 By hand',
      'ISA £600.00 By hand',
    ]);
    expect(text(fixture)).not.toMatch(/total/i);
  });

  it('says a linked account’s figures come from the bank, as of its last check', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([
        account('Linked', '10.0000', {
          bank: { openQuestions: 0, lastSyncedAt: '2026-11-20T06:00:00Z' },
        }),
        account('Never checked', '20.0000', { bank: { openQuestions: 0 } }),
      ]),
    });

    expect(rows(fixture)[0]).toMatch(/^Linked £10\.00 Bank · \d{1,2}:\d{2} (AM|PM)$/);
    expect(rows(fixture)[1]).toBe('Never checked £20.00 Bank');
  });

  it('names the currency of a balance in another, and never sums them', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([
        account('Current', '100.0000'),
        account('Euro account', '50.0000', { currency: 'EUR' }),
      ]),
    });

    expect(rows(fixture)).toEqual(['Current £100.00 By hand', 'Euro account €50.00 EUR By hand']);
    expect(text(fixture)).not.toContain('150');
  });

  it('adds net worth under the accounts once there is one, opening its page', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([account('Current', '100.0000')]),
      worth: { currency: 'GBP', netWorth: '141800.0000', assetCount: 1 },
    });

    expect(text(fixture)).toContain('Net worth £141,800.00');
    expect(links(fixture)).toEqual(['/net-worth']);
    expect(element(fixture).querySelector('app-sparkline')).toBeNull();
  });

  it('draws net worth over time from the history, named by its first and last points', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([account('Current', '100.0000')]),
      worth: { currency: 'GBP', netWorth: '141800.0000', assetCount: 1 },
      history: {
        currency: 'GBP',
        startsOn: '2026-06-30',
        startsWith: null,
        points: [
          { day: '2026-06-30', netWorth: '120000.0000', assets: '0', accounts: '0', debts: '0' },
          { day: '2026-07-31', netWorth: '-500.0000', assets: '0', accounts: '0', debts: '0' },
          { day: '2026-11-20', netWorth: '141800.0000', assets: '0', accounts: '0', debts: '0' },
        ],
        parts: [],
      },
    });

    const line = element(fixture).querySelector('app-sparkline');
    expect(line?.getAttribute('role')).toBe('img');
    expect(line?.getAttribute('aria-label')).toBe(
      'Net worth: £120,000.00 on Jun 30, 2026, £141,800.00 today',
    );
    expect(line?.querySelector('path.line')?.getAttribute('d')).toMatch(
      /^M 0 [\d.]+ L 50 40 L 100 0$/,
    );
  });

  it('leaves the line out when the history has under two points or could not be read', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([account('Current', '100.0000')]),
      worth: { currency: 'GBP', netWorth: '141800.0000', assetCount: 1 },
      history: { currency: 'GBP', startsOn: null, startsWith: null, points: [], parts: [] },
    });

    expect(element(fixture).querySelector('app-sparkline')).toBeNull();
  });

  it('draws a card’s limit as a bar of what it owes, and says when it is past it', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([
        account('Travel card', '-1250.0000', { type: 'CREDIT_CARD', creditLimit: '5000.0000' }),
        account('Store card', '-600.0000', { type: 'CREDIT_CARD', creditLimit: '500.0000' }),
        account('In credit', '20.0000', { type: 'CREDIT_CARD', creditLimit: '1000.0000' }),
        account('Plain card', '-10.0000', { type: 'CREDIT_CARD', creditLimit: null }),
      ]),
    });

    const fills = Array.from(element(fixture).querySelectorAll<HTMLElement>('.limit .fill'));
    expect(fills.map((fill) => fill.style.inlineSize)).toEqual(['25%', '100%', '0%']);
    expect(rows(fixture)[0]).toContain('of £5,000.00 limit');
    expect(rows(fixture)[1]).toContain('Over the £500.00 limit');
    expect(element(fixture).querySelector('.limit-text.is-over app-icon')).not.toBeNull();
    expect(rows(fixture)[3]).not.toContain('limit');
    expect(element(fixture).querySelector('.limit .track')?.getAttribute('aria-hidden')).toBe(
      'true',
    );
  });

  it('says there are no accounts yet', async () => {
    const fixture = await render(AccountsCardComponent, { page: pageOf([]) });

    expect(text(fixture)).toBe('No accounts yet');
  });
});

describe('GoalsDebtCardComponent', () => {
  const card = (inputs: Record<string, unknown>) =>
    render(GoalsDebtCardComponent, { debtState: 'ready', plan: null, ...inputs });

  it('shows up to three goals, not reached first, each opening its goal', async () => {
    const fixture = await card({
      page: goalPage([
        goal('Bike', '500.0000', '500.0000', { reached: true }),
        goal('Japan', '890.0000', '3500.0000', { targetMonth: '2027-11' }),
        goal('Fund', '2340.0000', '6000.0000'),
        goal('Car', '10.0000', '9000.0000'),
      ]),
    });

    expect(rows(fixture)).toEqual([
      'Japan £890.00 of £3,500.00 · by Nov 2027',
      'Fund £2,340.00 of £6,000.00',
      'Car £10.00 of £9,000.00',
    ]);
    expect(links(fixture)).toEqual(['/goals/gol-Japan', '/goals/gol-Fund', '/goals/gol-Car']);
  });

  it('shows a reached goal after the others, marked Reached', async () => {
    const fixture = await card({
      page: goalPage([
        goal('Bike', '500.0000', '500.0000', { reached: true }),
        goal('Fund', '2340.0000', '6000.0000'),
      ]),
    });

    expect(rows(fixture)).toEqual([
      'Fund £2,340.00 of £6,000.00',
      'Bike Reached £500.00 of £500.00',
    ]);
  });

  it('restates the plan currency’s owed, the count and the debt-free month, opening the plan', async () => {
    const fixture = await card({ page: goalPage([]), plan: plan() });

    expect(text(fixture)).toBe('No goals yet Debt-free March 2029 £26,480.00 owed across 3 debts');
    expect(links(fixture)).toEqual(['/debt-plan']);
  });

  it('draws the plan’s balance falling to zero, named in words, from the series it sends', async () => {
    const cleared = group('GBP', '26480.0000', '2029-03');
    cleared.selected = {
      ...cleared.selected,
      series: [
        { month: '2026-11', balance: '26480.0000' },
        { month: '2027-11', balance: '13000.0000' },
        { month: '2029-03', balance: '0.0000' },
      ],
    };
    const fixture = await card({ page: goalPage([]), plan: plan({ currencies: [cleared] }) });

    const line = element(fixture).querySelector('app-sparkline');
    expect(line?.getAttribute('aria-label')).toBe(
      "What's owed on the plan: £26,480.00 now, nothing by March 2029",
    );
    expect(line?.querySelector('path.line')?.getAttribute('d')).toMatch(
      /^M 0 0 L 50 [\d.]+ L 100 40$/,
    );
    expect(text(fixture)).toContain('Now Mar 2029');
  });

  it('draws no payoff line for a plan that does not clear', async () => {
    const stuck = group('GBP', '480.0000', null);
    stuck.selected = {
      ...stuck.selected,
      series: [
        { month: '2026-11', balance: '480.0000' },
        { month: '2026-12', balance: '470.0000' },
      ],
    };
    const fixture = await card({
      page: goalPage([]),
      plan: plan({ debtCount: 1, currencies: [stuck] }),
    });

    expect(element(fixture).querySelector('app-sparkline')).toBeNull();
  });

  it('names other currencies without adding them in', async () => {
    const fixture = await card({
      page: goalPage([]),
      plan: plan({
        mixedCurrency: true,
        debtCount: 4,
        currencies: [
          group('GBP', '26480.0000', '2029-03'),
          group('EUR', '900.0000', '2027-01', false),
        ],
      }),
    });

    expect(text(fixture)).toContain('£26,480.00 owed across 4 debts');
    expect(text(fixture)).toContain('and debts in 1 other currency');
    expect(text(fixture)).not.toContain('900');
  });

  it('below its minimums says what is owed and points to the plan', async () => {
    const fixture = await card({
      page: goalPage([]),
      plan: plan({ debtCount: 1, currencies: [group('GBP', '480.0000', null)] }),
    });

    expect(text(fixture)).toBe('No goals yet See the plan £480.00 owed on 1 debt');
  });

  it('has no debt line for a household with no debts', async () => {
    const fixture = await card({
      page: goalPage([goal('Fund', '2340.0000', '6000.0000')]),
      plan: plan({ debtCount: 0, currencies: [] }),
    });

    expect(links(fixture)).toEqual(['/goals/gol-Fund']);
  });

  it('fails the debt line alone, leaving the goals, and Try again asks for it', async () => {
    const fixture = await card({
      page: goalPage([goal('Fund', '2340.0000', '6000.0000')]),
      debtState: 'failed',
    });
    let retried = 0;
    fixture.componentInstance.retryDebt.subscribe(() => retried++);

    expect(text(fixture)).toContain('Fund');
    expect(text(fixture)).toContain("Couldn't load this.");
    element(fixture).querySelector('button')?.click();

    expect(retried).toBe(1);
  });

  it('says there are no goals yet, archived ones aside, over an empty track', async () => {
    const fixture = await card({
      page: goalPage([goal('Old', '1.0000', '2.0000', { archived: true })]),
    });

    expect(text(fixture)).toBe('No goals yet');
    expect(element(fixture).querySelector('.bar.ghost')).not.toBeNull();
  });
});

describe('HomeWelcomeComponent', () => {
  const welcome = (inputs: Record<string, unknown> = {}) =>
    render(HomeWelcomeComponent, {
      name: 'Alex',
      canWrite: true,
      steps: { accounts: false, plan: false, envelopes: false },
      ...inputs,
    });
  const steps = (fixture: ComponentFixture<unknown>) =>
    Array.from(element(fixture).querySelectorAll('ol > li')).map(said);

  it('welcomes by name with three steps, each with what to add', async () => {
    const fixture = await welcome();

    expect(said(element(fixture).querySelector('h1') as Node)).toBe('Welcome, Alex');
    expect(steps(fixture)).toEqual([
      "1 Add where your money lives A checking account, a card, savings. Add an account by hand Some accounts, like many mortgages, can't link. They work by hand.",
      '2 Tell it what comes in and goes out Your paycheck and regular bills. Add a paycheck Add a bill',
      '3 Fill your first envelope Money for things that change week to week. Add an envelope',
    ]);
    expect(links(fixture)).toEqual(['/accounts', '/bills', '/bills', '/budget']);
  });

  it('ticks a step whose read is not empty, and offers nothing more for it', async () => {
    const fixture = await welcome({ steps: { accounts: false, plan: true, envelopes: false } });

    // The step's number gives way to the tick.
    expect(steps(fixture)[1]).toBe(
      'Tell it what comes in and goes out Your paycheck and regular bills. Done',
    );
    expect(links(fixture)).toEqual(['/accounts', '/budget']);
  });

  it('offers Link a bank only where bank connections are in use', async () => {
    const fixture = await welcome({ banks: true });

    expect(links(fixture).slice(0, 2)).toEqual(['/accounts', '/bank-connections']);
  });

  it('tells a VIEWER the household is being set up, with no steps and nothing to press', async () => {
    const fixture = await welcome({ canWrite: false });

    expect(text(fixture)).toContain('Your household is still being set up.');
    expect(steps(fixture)).toEqual([]);
    expect(links(fixture)).toEqual([]);
    expect(buttons(fixture)).toEqual([]);
  });
});

describe('SpendingCardComponent', () => {
  const inputs = (report: ReturnType<typeof spendingReport>) => ({
    report,
    monthName: 'November 2026',
    lastMonthName: 'October 2026',
  });
  const widths = (fixture: ComponentFixture<unknown>): string[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('.fill')).map(
      (fill) => fill.style.width,
    );

  it('restates the endpoint’s totals and each row’s spending', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup('GBP', '780.0000', [
            categoryRow('c1', 'Groceries', '400.0000'),
            categoryRow('c2', 'Dining', '100.0000'),
          ]),
        ),
      ),
    );

    expect(text(fixture)).toContain('£780.00 spent so far in November 2026');
    expect(text(fixture)).toContain('October 2026: £1,000.00 in all');
    expect(rows(fixture)).toEqual(['Groceries £400.00', 'Dining £100.00']);
  });

  it('draws bars as a ratio of the first row, at least 2px, hidden from assistive tech', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup('GBP', '400.0100', [
            categoryRow('c1', 'Groceries', '400.0000'),
            categoryRow('c2', 'Dining', '100.0000'),
            categoryRow('c3', 'Tiny', '0.0100'),
          ]),
        ),
      ),
    );

    expect(widths(fixture)).toEqual(['100%', '25%', '0.0025%']);
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.fill')?.closest('[aria-hidden="true"]')).not.toBeNull();
    expect(element.querySelector('.fill')?.className).toBe('fill');
    expect(element.querySelector('ul')?.getAttribute('aria-label')).toBe(
      'Spending by category in November 2026, largest first',
    );
    expect(element.querySelector('.bar-name')?.getAttribute('dir')).toBe('auto');
  });

  it('draws this month against last on one scale, hidden from assistive tech', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(spendingGroup('GBP', '750.0000', [categoryRow('c1', 'Food', '750.0000')])),
      ),
    );

    const versus = element(fixture).querySelector<HTMLElement>('[data-testid="spending-versus"]');
    expect(versus?.getAttribute('aria-hidden')).toBe('true');
    const fills = Array.from(versus?.querySelectorAll<HTMLElement>('.versus-fill') ?? []);
    // November's £750.00 against October's £1,000.00: the larger is the full bar.
    expect(fills.map((fill) => fill.style.width)).toEqual(['75%', '100%']);
    expect(said(versus!)).toBe('November 2026 October 2026');
  });

  it('draws no comparison when last month had no spending', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup('GBP', '50.0000', [categoryRow('c1', 'Food', '50.0000')], {
            comparedSpending: '0.0000',
          }),
        ),
      ),
    );

    expect(element(fixture).querySelector('[data-testid="spending-versus"]')).toBeNull();
  });

  it('shows at most six rows and links to Insights for the rest', async () => {
    const categories = Array.from({ length: 8 }, (_, index) =>
      categoryRow(`c${index}`, `Category ${index}`, `${800 - index * 10}.0000`),
    );
    const fixture = await render(
      SpendingCardComponent,
      inputs(spendingReport(spendingGroup('GBP', '3000.0000', categories))),
    );

    expect(rows(fixture)).toHaveLength(6);
    expect(text(fixture)).toContain('All categories (8)');
    expect(links(fixture)).toEqual(['/insights']);
  });

  it('skips rows with no share and leaves out last month when it was zero', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup(
            'GBP',
            '50.0000',
            [
              categoryRow('c1', 'Groceries', '50.0000'),
              categoryRow('c2', 'Refunds', '-5.0000', null),
            ],
            { comparedSpending: '0.0000' },
          ),
        ),
      ),
    );

    expect(rows(fixture)).toEqual(['Groceries £50.00']);
    expect(text(fixture)).not.toContain('in all');
    expect(text(fixture)).not.toContain('All categories');
  });

  it('uses the base currency group and names the others without adding them in', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup('EUR', '900.0000', [categoryRow('e1', 'Reisen', '900.0000')]),
          spendingGroup('GBP', '780.0000', [categoryRow('c1', 'Groceries', '780.0000')]),
          spendingGroup('USD', '20.0000', [categoryRow('u1', 'Gifts', '20.0000')]),
        ),
      ),
    );

    expect(text(fixture)).toContain('£780.00 spent so far');
    expect(text(fixture)).toContain('and spending in 2 other currencies');
    expect(text(fixture)).not.toContain('900');
    expect(text(fixture)).not.toContain('Reisen');
  });

  it('falls back to the first group when none is in the base currency', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup('EUR', '900.0000', [categoryRow('e1', 'Reisen', '900.0000')]),
          spendingGroup('USD', '20.0000', [categoryRow('u1', 'Gifts', '20.0000')]),
        ),
      ),
    );

    expect(rows(fixture)).toEqual(['Reisen €900.00']);
    expect(text(fixture)).toContain('and spending in 1 other currency');
  });

  it('says what needs a category and links to the uncategorised filter', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(
        spendingReport(
          spendingGroup('GBP', '450.0000', [categoryRow('c1', 'Groceries', '400.0000')], {
            uncategorised: { spending: '50.0000', count: 3 },
          }),
        ),
      ),
    );

    expect(text(fixture)).toContain('£50.00 needs a category (3)');
    const link = (fixture.nativeElement as HTMLElement).querySelector('a');
    expect(link?.getAttribute('href')).toBe('/transactions?filter=uncategorised');
  });

  it('says there is no spending yet when nothing qualifies and nothing needs a category', async () => {
    const fixture = await render(
      SpendingCardComponent,
      inputs(spendingReport(spendingGroup('GBP', '0.0000', [], { comparedSpending: '0.0000' }))),
    );

    expect(text(fixture)).toBe('No spending yet in November 2026');
    expect((fixture.nativeElement as HTMLElement).querySelector('ul')).toBeNull();
    expect(element(fixture).querySelectorAll('.track.ghost')).toHaveLength(2);
  });
});
