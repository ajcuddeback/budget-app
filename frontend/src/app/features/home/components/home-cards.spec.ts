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
  occurrence,
  pageOf,
  plan,
  spendingGroup,
  spendingReport,
} from '../testing/home-fixtures';
import { AccountsCardComponent } from './accounts-card.component';
import { ComingUpCardComponent } from './coming-up-card.component';
import { DebtCardComponent } from './debt-card.component';
import { EnvelopesCardComponent } from './envelopes-card.component';
import { GoalsCardComponent } from './goals-card.component';
import { SpendingCardComponent } from '../../../shared/components/spending-card.component';
import { WhatsLeftCardComponent } from './whats-left-card.component';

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

const rows = (fixture: ComponentFixture<unknown>): string[] =>
  Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('li')).map(said);

const links = (fixture: ComponentFixture<unknown>): (string | null)[] =>
  Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).map((link) =>
    link.getAttribute('href'),
  );

describe('WhatsLeftCardComponent', () => {
  it('leads with the summary’s own left and restates what is still to pay', async () => {
    const fixture = await render(WhatsLeftCardComponent, {
      summary: SUMMARY,
      monthName: 'November 2026',
    });

    expect(text(fixture)).toContain('£837.00 left to spend');
    expect(text(fixture)).toContain('£266.00 of £1,200.00 still to pay');
    // A server older than 0.5.0 sends no committed figure, and the card says nothing of one.
    expect(text(fixture)).not.toContain('committed');
  });

  it('says what is left is the income less what is committed, as the server sent them', async () => {
    const fixture = await render(WhatsLeftCardComponent, {
      summary: { ...SUMMARY, committed: '2363.0000' },
      monthName: 'November 2026',
    });

    expect(text(fixture)).toContain('£3,200.00 income − £2,363.00 committed');
  });

  it('shows a short month as negative, never clamped', async () => {
    const fixture = await render(WhatsLeftCardComponent, {
      summary: { ...SUMMARY, left: '-180.5000' },
      monthName: 'November 2026',
    });

    expect(text(fixture)).toContain('-£180.50 short this month');
    expect(fixture.nativeElement.querySelector('.is-short')).not.toBeNull();
  });

  it('says nothing is planned when every term is zero', async () => {
    const fixture = await render(WhatsLeftCardComponent, {
      summary: NOTHING_PLANNED,
      monthName: 'November 2026',
    });

    expect(text(fixture)).toBe('Nothing planned for November 2026 yet');
  });

  it('is not empty while any one term is set', async () => {
    const fixture = await render(WhatsLeftCardComponent, {
      summary: { ...NOTHING_PLANNED, goalsSetAside: '50.0000', left: '-50.0000' },
      monthName: 'November 2026',
    });

    expect(text(fixture)).toContain('-£50.00 short this month');
    // No bills, so no "£0.00 of £0.00 still to pay".
    expect(text(fixture)).not.toContain('still to pay');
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
      'Phone Nov 20, 2026 Overdue £25.50',
      'Gym Today £40.00',
      'Internet Tomorrow £71.99',
      'Water In 3 days £33.10',
      'Council tax In 11 days £150.00',
    ]);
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

    expect(rows(fixture)).toEqual(['Gym In 13 days £40.00']);
  });

  it('names its bills in their own direction-neutral element', async () => {
    const fixture = await render(ComingUpCardComponent, {
      today,
      bills: [bill('b1', 'إيجار', [occurrence('2026-11-30')])],
    });

    expect(fixture.nativeElement.querySelector('[dir="auto"]').textContent).toBe('إيجار');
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
  it('shows the three with least left as a share, and how many there are', async () => {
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
    ]);
    expect(text(fixture)).toContain('All envelopes (5)');
    expect(links(fixture)).toEqual(['/envelopes']);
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
  it('lists up to six in the endpoint’s order, with no total', async () => {
    const names = ['Current', 'Savings', 'Card', 'Cash', 'Joint', 'ISA', 'Pension'];
    const fixture = await render(AccountsCardComponent, {
      page: pageOf(
        names.map((name, index) =>
          account(name, `${index + 1}00.0000`, name === 'Current' ? { lastFour: '4412' } : {}),
        ),
      ),
    });

    expect(rows(fixture)).toEqual([
      'Current •4412 £100.00',
      'Savings £200.00',
      'Card £300.00',
      'Cash £400.00',
      'Joint £500.00',
      'ISA £600.00',
    ]);
    expect(text(fixture)).toContain('All accounts (7)');
    expect(text(fixture)).not.toMatch(/total/i);
    expect(fixture.nativeElement.querySelector('h3')).toBeNull();
  });

  it('groups by currency only when there is more than one, and never sums them', async () => {
    const fixture = await render(AccountsCardComponent, {
      page: pageOf([
        account('Current', '100.0000'),
        account('Euro account', '50.0000', { currency: 'EUR' }),
      ]),
    });

    const headings = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('h3')).map(
      (heading) => heading.textContent?.trim(),
    );
    expect(headings).toEqual(['Euro (EUR)', 'British Pound (GBP)']);
    expect(text(fixture)).not.toContain('150');
  });

  it('says there are no accounts yet', async () => {
    const fixture = await render(AccountsCardComponent, { page: pageOf([]) });

    expect(text(fixture)).toBe('No accounts yet');
  });
});

describe('GoalsCardComponent', () => {
  it('shows up to three, not reached first, each opening its goal', async () => {
    const fixture = await render(GoalsCardComponent, {
      page: goalPage([
        goal('Bike', '500.0000', '500.0000', { reached: true }),
        goal('Japan', '890.0000', '3500.0000', { targetMonth: '2027-11' }),
        goal('Fund', '2340.0000', '6000.0000'),
        goal('Car', '10.0000', '9000.0000'),
      ]),
    });

    expect(rows(fixture)).toEqual([
      'Japan, November 2027 £890.00 of £3,500.00',
      'Fund £2,340.00 of £6,000.00',
      'Car £10.00 of £9,000.00',
    ]);
    expect(links(fixture)).toEqual(['/goals/gol-Japan', '/goals/gol-Fund', '/goals/gol-Car']);
  });

  it('says there are no goals yet, archived ones aside', async () => {
    const fixture = await render(GoalsCardComponent, {
      page: goalPage([goal('Old', '1.0000', '2.0000', { archived: true })]),
    });

    expect(text(fixture)).toBe('No goals yet');
  });
});

describe('DebtCardComponent', () => {
  it('restates the plan currency’s owed, the count and the debt-free month', async () => {
    const fixture = await render(DebtCardComponent, { plan: plan() });

    expect(text(fixture)).toBe('£26,480.00 owed · 3 debts Debt-free March 2029');
    expect(links(fixture)).toEqual([]);
  });

  it('names other currencies without adding them in', async () => {
    const fixture = await render(DebtCardComponent, {
      plan: plan({
        mixedCurrency: true,
        debtCount: 4,
        currencies: [
          group('GBP', '26480.0000', '2029-03'),
          group('EUR', '900.0000', '2027-01', false),
        ],
      }),
    });

    expect(text(fixture)).toContain('£26,480.00 owed · 4 debts');
    expect(text(fixture)).toContain('and debts in 1 other currency');
    expect(text(fixture)).not.toContain('900');
  });

  it('below its minimums says what is owed and points to the plan', async () => {
    const fixture = await render(DebtCardComponent, {
      plan: plan({ debtCount: 1, currencies: [group('GBP', '480.0000', null)] }),
    });

    expect(text(fixture)).toBe('£480.00 owed · 1 debt See the plan');
    expect(links(fixture)).toEqual(['/debt-plan']);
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
