import { Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { settle } from '../../../testing/helpers';
import {
  NOTHING_PLANNED,
  SUMMARY,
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
      summary: SUMMARY,
      state: 'ready',
      name: 'Alex',
      monthName: 'November',
      now: new Date(2026, 10, 20, 9, 0),
      today: '2026-11-20',
      canWrite: true,
      ...inputs,
    });
  /** As a reader sees it: the amount's element and the words around it run together. */
  const sentence = (fixture: ComponentFixture<unknown>) =>
    (element(fixture).querySelector('h1')?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('greets by first name with the weekday and date', async () => {
    const fixture = await hero();

    expect(said(element(fixture).querySelector('.greeting') as Node)).toBe(
      'Good morning, Alex · Friday, November 20',
    );
  });

  it('greets by the time of day on the device', async () => {
    const fixture = await hero({ now: new Date(2026, 10, 20, 18, 0) });

    expect(text(fixture)).toContain('Good evening, Alex');
  });

  it('says the month is covered, with what is left in its own element', async () => {
    const fixture = await hero();

    expect(sentence(fixture)).toBe("You're covered for November, with £837.00 still free.");
    expect(element(fixture).querySelector('h1 .amount')?.textContent?.trim()).toBe('£837.00');
    expect(text(fixture)).toContain(
      'Bills, envelopes, debt payments and goals are already counted.',
    );
  });

  it('says how far over plan the month is, without a minus, with the alert mark', async () => {
    const fixture = await hero({ summary: { ...SUMMARY, left: '-180.5000' } });

    expect(sentence(fixture)).toBe('November is over plan by £180.50.');
    expect(element(fixture).querySelector('h1 app-icon')).not.toBeNull();
  });

  it('says everything is planned when exactly nothing is left', async () => {
    const fixture = await hero({ summary: { ...SUMMARY, left: '0.0000' } });

    expect(sentence(fixture)).toBe('Everything coming in for November is planned.');
    expect(element(fixture).querySelector('h1 .amount')).toBeNull();
  });

  it('says nothing is planned and offers a member Add a paycheck, with no counted line', async () => {
    const fixture = await hero({ summary: NOTHING_PLANNED });

    expect(sentence(fixture)).toBe('Nothing planned for November yet.');
    expect(links(fixture)).toEqual(['/bills']);
    expect(text(fixture)).toContain('Add a paycheck');
    expect(text(fixture)).not.toContain('already counted');
    expect(text(fixture)).not.toContain('Bills still to pay');
  });

  it('offers a VIEWER nothing to add when nothing is planned', async () => {
    const fixture = await hero({ summary: NOTHING_PLANNED, canWrite: false });

    expect(sentence(fixture)).toBe('Nothing planned for November yet.');
    expect(links(fixture)).toEqual([]);
  });

  it('restates the summary’s income, committed and bills, and nothing else', async () => {
    const fixture = await hero({ summary: { ...SUMMARY, committed: '2363.0000' } });

    const figures = Array.from(element(fixture).querySelectorAll('dl > div')).map(said);
    expect(figures).toEqual([
      'Coming in £3,200.00',
      'Planned out £2,363.00',
      'Bills still to pay £266.00 of £1,200.00',
    ]);
  });

  it('leaves out Planned out from a server that sends no committed figure, and bills when none', async () => {
    const fixture = await hero({ summary: { ...SUMMARY, bills: '0.0000' } });

    const figures = Array.from(element(fixture).querySelectorAll('dl > div')).map(said);
    expect(figures).toEqual(['Coming in £3,200.00']);
  });

  it('counts the days to go, one, and the last day', async () => {
    expect(text(await hero())).toContain('10 days to go.');
    TestBed.resetTestingModule();
    expect(text(await hero({ today: '2026-11-29' }))).toContain('1 day to go.');
    TestBed.resetTestingModule();
    expect(text(await hero({ today: '2026-11-30' }))).toContain('Last day of November.');
  });

  it('says a failed read in words and Try again asks for it again', async () => {
    const fixture = await hero({ summary: null, state: 'failed' });
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);

    expect(sentence(fixture)).toBe("Couldn't load November.");
    element(fixture).querySelector('button')?.click();

    expect(retried).toBe(1);
  });

  it('shows a loading shape and no sentence while the summary is read', async () => {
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

  it('lists at most five', () => {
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
    ]);
  });

  it('lists a date read in two months once', () => {
    const salary = income('pay', 'Salary', [paycheck('2026-12-01')]);

    expect(comingUp([], [salary, salary], today)).toHaveLength(1);
  });
});

describe('ComingUpCardComponent', () => {
  const today = '2026-11-29';

  it('lists overdue first, then the next two weeks by date, at most five', async () => {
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
        bill('b5', 'Water', [occurrence('2026-12-02', { expectedAmount: '33.1000' })]),
        bill('b6', 'Paid already', [
          occurrence('2026-11-30', { status: 'PAID', actualAmount: '9.0000' }),
        ]),
        bill('b7', 'Council tax', [occurrence('2026-12-10', { expectedAmount: '150.0000' })]),
      ],
    });

    expect(rows(fixture)).toEqual([
      'PH Phone Was due Nov 20, 2026 Overdue \u2212£25.50',
      'GY Gym Today \u2212£40.00',
      'IN Internet Tomorrow \u2212£71.99',
      'WA Water In 3 days \u2212£33.10',
      'CT Council tax In 11 days \u2212£150.00',
    ]);
  });

  it('shows a paycheck as money in, with the account it goes into', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [],
      income: [income('pay', 'Salary', [paycheck('2026-12-01', { plannedAmount: '1600.0000' })])],
    });

    expect(rows(fixture)).toEqual(['Salary In 2 days · into Current +£1,600.00']);
  });

  it('leaves out the account of a paycheck that names none', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [],
      income: [
        income('pay', 'Salary', [paycheck('2026-11-30')], { accountId: null, accountName: null }),
      ],
    });

    expect(rows(fixture)).toEqual(['Salary Tomorrow +£1,600.00']);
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

    expect(rows(fixture)).toEqual(['GY Gym In 13 days \u2212£40.00']);
  });

  it('names its bills in their own direction-neutral element', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [bill('b1', 'إيجار', [occurrence('2026-11-30')])],
    });

    expect(element(fixture).querySelector('[dir="auto"]')?.textContent).toBe('إيجار');
  });

  it('says nothing is due in the next two weeks', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [bill('b1', 'Rent', [occurrence('2026-12-20')])],
    });

    expect(text(fixture)).toBe('Nothing due in the next two weeks');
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
      'Gifts £0.00 left',
      'Eating out Over by £18.00',
      'Groceries £42.10 left',
      'Fuel £60.00 left',
    ]);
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
      'Current •4412 By hand £100.00',
      'Savings By hand £200.00',
      'Card By hand £300.00',
      'Cash By hand £400.00',
      'Joint By hand £500.00',
      'ISA By hand £600.00',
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

    expect(rows(fixture)[0]).toMatch(/^Linked Bank · \d{1,2}:\d{2} (AM|PM) £10\.00$/);
    expect(rows(fixture)[1]).toBe('Never checked Bank £20.00');
  });

  it('names the currency of a balance in another, and never sums them', async () => {
    const fixture = await render(AccountsCardComponent, {
      currency: 'GBP',
      page: pageOf([
        account('Current', '100.0000'),
        account('Euro account', '50.0000', { currency: 'EUR' }),
      ]),
    });

    expect(rows(fixture)).toEqual(['Current By hand £100.00', 'Euro account By hand €50.00 EUR']);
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

  it('says there are no goals yet, archived ones aside', async () => {
    const fixture = await card({
      page: goalPage([goal('Old', '1.0000', '2.0000', { archived: true })]),
    });

    expect(text(fixture)).toBe('No goals yet');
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
  });
});
