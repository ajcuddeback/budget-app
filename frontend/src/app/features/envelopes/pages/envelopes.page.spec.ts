import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { currentPeriod, shiftPeriod } from '../../../core/period';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  FakeAuth,
  fakeAuth,
  settle,
  stubDialogMethods,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { PeriodSummary } from '../../bills/data/bills.models';
import { BillsService } from '../../bills/data/bills.service';
import { PeriodSummaryService } from '../../bills/data/summary.service';
import { CategoriesService } from '../../categories/data/categories.service';
import {
  SUMMARY,
  bill,
  billsPage,
  categoryRow,
  occurrence,
  spendingGroup,
  spendingReport,
} from '../../home/testing/home-fixtures';
import { ReportsService } from '../../insights/data/reports.service';
import { Envelope, EnvelopeEntry, EnvelopePage } from '../data/envelope.models';
import { EnvelopesService } from '../data/envelopes.service';
import { EnvelopesPage } from './envelopes.page';

const GROCERIES: Envelope = {
  id: 'e1',
  name: 'Groceries',
  period: '2026-08',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  amount: '400.0000',
  spent: '191.1500',
  remaining: '208.8500',
  currency: 'GBP',
  entryCount: 2,
  empty: false,
  archived: false,
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 1,
};

const OVERSPENT: Envelope = {
  ...GROCERIES,
  id: 'e2',
  name: 'Eating out',
  amount: '30.0000',
  spent: '41.2000',
  remaining: '-11.2000',
  entryCount: 1,
};

const ENTRY: EnvelopeEntry = {
  id: 'n1',
  envelopeId: 'e1',
  date: '2026-08-03',
  amount: '86.4000',
  currency: 'GBP',
  payeeId: null,
  payeeName: 'Greenfield Market',
  note: null,
  source: 'MANUAL',
  transactionId: null,
  createdAt: '2026-08-03T16:20:00Z',
  updatedAt: '2026-08-03T16:20:00Z',
  version: 0,
};

const SYNCED: EnvelopeEntry = {
  ...ENTRY,
  id: 'n2',
  date: '2026-08-12',
  amount: '104.7500',
  source: 'SYNCED',
  transactionId: 't1',
};

const CURRENT: Account = {
  id: 'a1',
  name: 'Current',
  lastFour: null,
  type: 'CHECKING',
  currency: 'GBP',
  openingBalance: '100.0000',
  balance: '100.0000',
  archived: false,
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 0,
};

/** Logged with "Paid with": one save wrote this entry and its transaction. */
const PAID_WITH: EnvelopeEntry = {
  ...ENTRY,
  id: 'n3',
  source: 'SYNCED',
  transactionId: 't3',
  paidFromAccountId: 'a1',
  paidFromAccountName: 'Current',
  recordedTransaction: true,
};

const page = (envelopes: readonly Envelope[]): EnvelopePage => ({
  content: [...envelopes],
  totalAllocated: '430.0000',
  totalSpent: '232.3500',
  totalRemaining: '197.6500',
  currency: 'GBP',
  page: 0,
  size: 200,
  totalElements: envelopes.length,
  totalPages: 1,
});

/** A month whose summary says Still free is £25.90, with a breakdown for the bar. */
const MONTH: PeriodSummary = {
  ...SUMMARY,
  period: '2026-08',
  income: '3640.0000',
  left: '25.9000',
  committed: '3614.1000',
  breakdown: {
    bills: { amount: '2301.1000', items: [], notCounted: [] },
    envelopes: { amount: '711.2000', items: [], notCounted: [] },
    debtPayments: { amount: '400.0000', items: [], notCounted: [] },
    goals: { amount: '200.0000', items: [], notCounted: [] },
  },
};

describe('EnvelopesPage', () => {
  let auth: FakeAuth;
  const service = {
    list: vi.fn(),
    periods: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    archive: vi.fn(),
    unarchive: vi.fn(),
    remove: vi.fn(),
    log: vi.fn(),
    logEntry: vi.fn(),
    updateEntry: vi.fn(),
    removeEntry: vi.fn(),
    repeat: vi.fn(),
    stopRepeating: vi.fn(),
  };
  const categoriesService = { list: vi.fn() };
  const accountsService = { list: vi.fn() };
  const summaryService = { get: vi.fn() };
  const billsService = { list: vi.fn() };
  const reportsService = { spendingByCategory: vi.fn() };

  async function render(
    options: {
      role?: HouseholdRole;
      envelopes?: readonly Envelope[];
      summary?: Observable<PeriodSummary>;
      url?: string;
    } = {},
  ): Promise<ComponentFixture<EnvelopesPage>> {
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
    });
    for (const fn of Object.values(service)) fn.mockReset();
    categoriesService.list.mockReset();
    accountsService.list.mockReset();
    accountsService.list.mockReturnValue(
      of({
        // Another currency and an archived one are never offered as "Paid with".
        content: [
          CURRENT,
          { ...CURRENT, id: 'a2', name: 'Dollars', currency: 'USD' },
          { ...CURRENT, id: 'a3', name: 'Closed', archived: true },
        ],
        page: 0,
        size: 200,
        totalElements: 3,
        totalPages: 1,
      }),
    );

    service.list.mockReturnValue(of(page(options.envelopes ?? [GROCERIES, OVERSPENT])));
    service.periods.mockReturnValue(of(['2026-08']));
    service.log.mockReturnValue(
      of({ content: [SYNCED, ENTRY], page: 0, size: 50, totalElements: 2, totalPages: 1 }),
    );
    categoriesService.list.mockReturnValue(
      of({ content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 }),
    );
    summaryService.get.mockReturnValue(options.summary ?? of(MONTH));
    billsService.list.mockReturnValue(
      of({
        ...billsPage([
          bill('b1', 'Rent', [occurrence('2026-08-01', { status: 'PAID' })]),
          bill('b2', 'Water', [
            occurrence('2026-08-10', { overdue: true, expectedAmount: '42.0000' }),
          ]),
          bill('b3', 'Phone', [occurrence('2026-08-20', { expectedAmount: '30.0000' })]),
        ]),
        total: '1272.0000',
        outstanding: '72.0000',
      }),
    );
    reportsService.spendingByCategory.mockReturnValue(
      of(
        spendingReport(
          spendingGroup('GBP', '232.3500', [categoryRow('c1', 'Groceries', '191.1500')]),
        ),
      ),
    );

    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: EnvelopesService, useValue: service },
        { provide: CategoriesService, useValue: categoriesService },
        { provide: AccountsService, useValue: accountsService },
        { provide: PeriodSummaryService, useValue: summaryService },
        { provide: BillsService, useValue: billsService },
        { provide: ReportsService, useValue: reportsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    if (options.url) {
      await TestBed.inject(Router).navigateByUrl(options.url);
    }
    const fixture = TestBed.createComponent(EnvelopesPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<EnvelopesPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const root = (fixture: ComponentFixture<EnvelopesPage>): HTMLElement => fixture.nativeElement;
  const card = (fixture: ComponentFixture<EnvelopesPage>, name: string): HTMLButtonElement =>
    Array.from(root(fixture).querySelectorAll<HTMLButtonElement>('.envelope-card')).find((one) =>
      one.getAttribute('aria-label')?.startsWith(name),
    )!;
  const labelled = (fixture: ComponentFixture<EnvelopesPage>, label: string): HTMLButtonElement =>
    root(fixture).querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!;
  const log = (fixture: ComponentFixture<EnvelopesPage>): HTMLElement =>
    root(fixture).querySelector('app-envelope-log dialog')!;

  async function openLog(fixture: ComponentFixture<EnvelopesPage>, name: string): Promise<void> {
    card(fixture, name).click();
    await settle(fixture);
  }

  let restoreDialogs: () => void;
  beforeEach(() => {
    localStorage.clear();
    restoreDialogs = stubDialogMethods();
  });
  afterEach(() => {
    // The page goes first: an open sheet closes itself as it is destroyed.
    TestBed.resetTestingModule();
    restoreDialogs();
  });

  it('leads each card with what is left, and names the card with its figures', async () => {
    const fixture = await render();

    const groceries = card(fixture, 'Groceries');
    expect(groceries.textContent).toContain('£208.85');
    expect(groceries.textContent).toContain('left');
    expect(groceries.textContent).toContain('Spent £191.15 of £400.00');
    expect(groceries.getAttribute('aria-label')).toBe(
      'Groceries, £208.85 left, spent £191.15 of £400.00',
    );
  });

  it('says how far over an overspent envelope is rather than clamping it', async () => {
    const fixture = await render({ envelopes: [OVERSPENT] });

    const over = card(fixture, 'Eating out');
    expect(over.textContent).toContain('Over by £11.20');
    expect(over.classList.contains('is-over')).toBe(true);
    expect(over.getAttribute('aria-label')).toBe(
      'Eating out, over by £11.20, spent £41.20 of £30.00',
    );
  });

  it("draws each card's jar from what is left, and says when no amount is set", async () => {
    const unset = {
      ...GROCERIES,
      id: 'e4',
      name: 'Pets',
      amount: '0.0000',
      spent: '0.0000',
      remaining: '0.0000',
    };
    const fixture = await render({ envelopes: [GROCERIES, OVERSPENT, unset] });

    const state = (name: string) =>
      card(fixture, name).querySelector('app-jar')?.getAttribute('data-state');
    expect(state('Groceries')).toBe('part');
    expect(state('Eating out')).toBe('over');
    expect(state('Pets')).toBe('unset');
    expect(card(fixture, 'Pets').textContent).toContain('No amount set');
    expect(card(fixture, 'Groceries').querySelector('app-jar')?.getAttribute('aria-hidden')).toBe(
      'true',
    );
  });

  it("says what is left of the month's envelopes, from the server's totals", async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('.totals')?.textContent).toContain(
      '£197.65 left of £430.00',
    );
  });

  it('leads with Still free, and the legend says every figure the bar draws', async () => {
    const fixture = await render();

    const heading = root(fixture).querySelector('app-still-free-card h2')!;
    expect(heading.textContent).toContain('Still free this month');
    expect(heading.textContent).toContain('£25.90');
    expect(text(fixture)).toContain('Of £3,640.00 coming in, £3,614.10 is already planned.');
    const legend = root(fixture).querySelector('app-still-free-card .legend')!.textContent!;
    for (const said of ['Bills', '£2,301.10', 'Envelopes', '£711.20', 'Still free', '£25.90']) {
      expect(legend).toContain(said);
    }
    expect(
      root(fixture).querySelector('app-still-free-card .bar')?.getAttribute('aria-hidden'),
    ).toBe('true');
  });

  it('says a month over plan is over plan, with the size of it', async () => {
    const fixture = await render({ summary: of({ ...MONTH, left: '-12.5000' }) });

    const heading = root(fixture).querySelector('app-still-free-card h2')!;
    expect(heading.textContent).toContain('Over plan this month');
    expect(heading.textContent).toContain('£12.50');
    expect(heading.textContent).not.toContain('-');
  });

  it('keeps a failed card to itself, with Try again', async () => {
    const fixture = await render({ summary: throwError(() => apiError(500, 'internal')) });

    expect(text(fixture)).toContain("Couldn't load this");
    // Every other card still shows.
    expect(card(fixture, 'Groceries')).toBeTruthy();
    expect(text(fixture)).toContain('Bills this month');

    summaryService.get.mockReturnValue(of(MONTH));
    buttonNamed(root(fixture).querySelector('[role="alert"]')!, 'Try again').click();
    await settle(fixture);
    expect(root(fixture).querySelector('app-still-free-card')).not.toBeNull();
  });

  it('lists the unpaid bills, overdue first, with what is still to pay', async () => {
    const fixture = await render();

    const bills = root(fixture).querySelector('app-bills-month-card')!.textContent!;
    expect(bills).toContain('£72.00 still to pay of £1,272.00');
    expect(bills.indexOf('Water')).toBeLessThan(bills.indexOf('Phone'));
    expect(bills).toContain('Overdue');
    expect(bills).not.toContain('Rent');
  });

  it('moves between months and asks every card for the one it moved to', async () => {
    const fixture = await render();
    const asked = service.list.mock.lastCall?.[0] as string;

    labelled(fixture, 'Previous month').click();
    await settle(fixture);

    const now = service.list.mock.lastCall?.[0] as string;
    expect(now).toBe(shiftPeriod(asked, -1));
    expect(summaryService.get).toHaveBeenLastCalledWith(now);
    expect(billsService.list).toHaveBeenLastCalledWith(now, false);
  });

  describe("the owl's one fix", () => {
    const FUEL: Envelope = {
      ...OVERSPENT,
      id: 'e3',
      name: 'Fuel',
      amount: '50.0000',
      spent: '90.0000',
      remaining: '-40.0000',
      version: 4,
    };

    it('picks the envelope furthest over and says raising the plan moves no money', async () => {
      const fixture = await render({ envelopes: [GROCERIES, OVERSPENT, FUEL] });

      const note = root(fixture).querySelector('app-owl-note')!.textContent!;
      expect(note).toContain('Fuel went £40.00 over.');
      expect(note).toContain('Raising the plan moves no money. Still free stays the same.');
      expect(buttonNamed(root(fixture), 'Raise to £90.00')).toBeTruthy();
    });

    it('sends what was spent for this month only, then offers Undo with the old amount', async () => {
      const fixture = await render({ envelopes: [FUEL] });
      service.update.mockReturnValueOnce(
        of({ ...FUEL, amount: '90.0000', remaining: '0.0000', version: 5 }),
      );

      buttonNamed(root(fixture), 'Raise to £90.00').click();
      await settle(fixture);

      expect(service.update).toHaveBeenCalledWith('e3', {
        version: 4,
        amount: '90.0000',
        applyTo: 'THIS_MONTH',
      });
      expect(text(fixture)).toContain("Fuel's plan is now £90.00.");

      service.update.mockReturnValueOnce(of(FUEL));
      buttonNamed(root(fixture), 'Undo').click();
      await settle(fixture);

      expect(service.update).toHaveBeenLastCalledWith('e3', {
        version: 5,
        amount: '50.0000',
        applyTo: 'THIS_MONTH',
      });
      expect(text(fixture)).toContain("Fuel's plan is back to £50.00.");
    });

    it('drops an Undo that can no longer work, and says why', async () => {
      const fixture = await render({ envelopes: [FUEL] });
      service.update.mockReturnValueOnce(
        of({ ...FUEL, amount: '90.0000', remaining: '0.0000', version: 5 }),
      );
      buttonNamed(root(fixture), 'Raise to £90.00').click();
      await settle(fixture);

      // Someone else changed Fuel in between: the server refuses version 5.
      service.update.mockReturnValueOnce(throwError(() => apiError(409, 'conflict')));
      buttonNamed(root(fixture), 'Undo').click();
      await settle(fixture);

      expect(buttonNamedOrNull(root(fixture), /^Undo$/)).toBeNull();
      expect(root(fixture).querySelector('app-error-alert')?.textContent?.trim()).not.toBe('');
    });

    it('keeps the note when a raise is refused, and says why', async () => {
      const fixture = await render({ envelopes: [FUEL] });
      service.update.mockReturnValueOnce(throwError(() => apiError(409, 'conflict')));

      buttonNamed(root(fixture), 'Raise to £90.00').click();
      await settle(fixture);

      expect(root(fixture).querySelector('app-owl-note')?.textContent).toContain(
        'Fuel went £40.00 over.',
      );
      expect(root(fixture).querySelector('app-error-alert')?.textContent?.trim()).not.toBe('');
    });

    it('hides the note on Leave it, and keeps it hidden on this device', async () => {
      const fixture = await render({ envelopes: [FUEL] });

      buttonNamed(root(fixture), 'Leave it').click();
      await settle(fixture);
      expect(root(fixture).querySelector('app-owl-note')).toBeNull();

      TestBed.resetTestingModule();
      const again = await render({ envelopes: [FUEL] });
      expect(root(again).querySelector('app-owl-note')).toBeNull();
    });

    it('shows a viewer the two lines and no buttons', async () => {
      const fixture = await render({ role: 'VIEWER', envelopes: [FUEL] });

      const note = root(fixture).querySelector('app-owl-note')!;
      expect(note.textContent).toContain('Fuel went £40.00 over.');
      expect(note.querySelectorAll('button').length).toBe(0);
    });
  });

  it('opens the log from the card and says where every row came from', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });

    await openLog(fixture, 'Groceries');

    const rows = log(fixture).querySelector('.log')!;
    expect(service.log).toHaveBeenCalledWith('e1');
    expect(rows.textContent).toContain('£86.40');
    // A figure typed and one taken from a transaction are different kinds of claim.
    expect(rows.textContent).toContain('Typed');
    expect(rows.textContent).toContain('From a transaction');
  });

  it("opens Add envelope to this month from Home's quick action, amount first and repeating", async () => {
    const fixture = await render({ envelopes: [GROCERIES], url: '/budget?add=this-month' });
    service.create.mockReturnValue(of(GROCERIES));

    const dialog = root(fixture).querySelector('dialog')!;
    const fields = Array.from(dialog.querySelectorAll('input, select')).map((field) => field.id);
    expect(fields.slice(0, 4)).toEqual([
      'envelope-amount',
      'envelope-name',
      'envelope-category',
      'envelope-repeats',
    ]);
    expect(dialog.querySelector<HTMLInputElement>('#envelope-repeats')!.checked).toBe(true);
    expect(dialog.querySelector('#envelope-period')).toBeNull();

    for (const [id, value] of [
      ['#envelope-amount', '2000'],
      ['#envelope-name', 'Groceries'],
    ]) {
      const input = dialog.querySelector<HTMLInputElement>(id)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    await settle(fixture);
    buttonNamed(dialog, 'Save').click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith({
      name: 'Groceries',
      period: currentPeriod(),
      amount: '2000',
      repeats: true,
    });
  });

  it('opens New envelope from the header', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });

    buttonNamed(root(fixture), 'New envelope').click();
    await settle(fixture);

    expect(root(fixture).querySelector('dialog')?.textContent).toContain('Add an envelope');
  });

  it('says a repeat repeats, and stops it from the month chosen', async () => {
    const repeating = { ...GROCERIES, period: currentPeriod(), repeats: true, repeatsUntil: null };
    const fixture = await render({ envelopes: [repeating] });
    service.stopRepeating.mockReturnValue(of(undefined));

    expect(card(fixture, 'Groceries').textContent).toContain('Every month');
    await openLog(fixture, 'Groceries');
    expect(log(fixture).textContent).toContain('Repeats every month');
    buttonNamed(log(fixture), 'Stop repeating').click();
    await settle(fixture);
    buttonNamed(
      root(fixture).querySelector('app-stop-repeating-dialog dialog')!,
      'Stop repeating',
    ).click();
    await settle(fixture);

    expect(service.stopRepeating).toHaveBeenCalledWith('e1', shiftPeriod(currentPeriod(), 1));
  });

  it("offers last month's single envelopes beside this month's, and repeats the one chosen", async () => {
    const fixture = await render({ envelopes: [] });
    service.list.mockReturnValue(
      of({ ...page([GROCERIES]), couldRepeat: [{ ...GROCERIES, id: 'e9', name: 'Fuel' }] }),
    );
    service.repeat.mockReturnValue(of(GROCERIES));
    labelled(fixture, 'Next month').click();
    await settle(fixture);

    expect(text(fixture)).toContain('Repeat this every month?');
    // After the jars: the owl's fix is the one thing between Still free and the envelopes.
    const grid = root(fixture).querySelector('ul.grid')!;
    const offer = root(fixture).querySelector('section.offer')!;
    expect(grid.compareDocumentPosition(offer) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    buttonNamed(root(fixture), 'Repeat Fuel every month').click();
    await settle(fixture);

    expect(service.repeat).toHaveBeenCalledWith('e9');
  });

  describe('a fresh month', () => {
    const LAST_MONTH = [
      { ...GROCERIES, id: 'p1', name: 'Groceries', period: '2026-07' },
      { ...GROCERIES, id: 'p2', name: 'Fuel', period: '2026-07', amount: '120.0000' },
      { ...GROCERIES, id: 'p3', name: 'Gifts', period: '2026-07', amount: '50.0000' },
    ];

    async function fresh(role: HouseholdRole = 'OWNER'): Promise<ComponentFixture<EnvelopesPage>> {
      const fixture = await render({ role, envelopes: [] });
      service.list.mockReturnValue(of({ ...page([]), couldRepeat: LAST_MONTH }));
      labelled(fixture, 'Next month').click();
      await settle(fixture);
      return fixture;
    }

    it("says it is a fresh page and offers last month's envelopes with their amounts", async () => {
      const fixture = await fresh();

      const card = root(fixture).querySelector('app-fresh-month')!.textContent!;
      expect(card).toMatch(/is a fresh page/);
      expect(card).toContain('July had 3.');
      expect(card).toContain('Fuel');
      expect(card).toContain('£120.00');
      expect(buttonNamed(root(fixture), "Repeat July's 3 envelopes")).toBeTruthy();
      expect(buttonNamed(root(fixture), 'Start from scratch')).toBeTruthy();
    });

    it('repeats each in turn', async () => {
      const fixture = await fresh();
      service.repeat.mockReturnValue(of(GROCERIES));

      buttonNamed(root(fixture), "Repeat July's 3 envelopes").click();
      await settle(fixture);

      expect(service.repeat.mock.calls.map(([id]) => id)).toEqual(['p1', 'p2', 'p3']);
      expect(text(fixture)).toContain('They repeat every month now.');
    });

    it('stops at the first refusal and says which were repeated', async () => {
      const fixture = await fresh();
      service.repeat
        .mockReturnValueOnce(of(GROCERIES))
        .mockReturnValueOnce(throwError(() => apiError(409, 'envelope-limit-reached')));

      buttonNamed(root(fixture), "Repeat July's 3 envelopes").click();
      await settle(fixture);

      expect(service.repeat.mock.calls.map(([id]) => id)).toEqual(['p1', 'p2']);
      expect(text(fixture)).toContain('Stopped at Fuel. Repeated so far: Groceries.');
    });

    it('offers only Add an envelope when there is nothing to repeat', async () => {
      const fixture = await render({ envelopes: [] });

      expect(text(fixture)).toMatch(/is a fresh page/);
      expect(buttonNamed(root(fixture), 'Add an envelope')).toBeTruthy();
    });

    it('gives a viewer the sentence and no buttons', async () => {
      const fixture = await fresh('VIEWER');

      const card = root(fixture).querySelector('app-fresh-month')!;
      expect(card.textContent).toContain('Envelopes hold money for spending');
      expect(card.querySelectorAll('button').length).toBe(0);
    });
  });

  it('logs spend from an amount and nothing else', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.logEntry.mockReturnValue(of(ENTRY));

    await openLog(fixture, 'Groceries');
    buttonNamed(log(fixture), 'Log spend').click();
    await settle(fixture);

    const amount = root(fixture).querySelector<HTMLInputElement>('#entry-amount')!;
    // Deliberately not type="number": that hands back a double (ADR-0006).
    expect(amount.getAttribute('inputmode')).toBe('decimal');
    expect(amount.getAttribute('type')).toBe('text');
    amount.value = '18.40';
    amount.dispatchEvent(new Event('input'));
    await settle(fixture);
    buttonNamed(root(fixture), /Log it/).click();
    await settle(fixture);

    expect(service.logEntry).toHaveBeenCalledWith(
      'e1',
      expect.objectContaining({ amount: '18.40' }),
    );
  });

  it('records the spending in the account it was paid with, and remembers it', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.logEntry.mockReturnValue(of(PAID_WITH));

    await openLog(fixture, 'Groceries');
    buttonNamed(log(fixture), 'Log spend').click();
    await settle(fixture);
    const paidWith = root(fixture).querySelector<HTMLSelectElement>('#entry-paid-with')!;
    expect(Array.from(paidWith.options).map((option) => option.text.trim())).toEqual([
      'Not from an account',
      'Current',
    ]);
    expect(paidWith.value).toBe('');

    const amount = root(fixture).querySelector<HTMLInputElement>('#entry-amount')!;
    amount.value = '18.40';
    amount.dispatchEvent(new Event('input'));
    paidWith.value = 'a1';
    paidWith.dispatchEvent(new Event('change'));
    await settle(fixture);
    buttonNamed(root(fixture), /Log it/).click();
    await settle(fixture);

    expect(service.logEntry).toHaveBeenCalledWith(
      'e1',
      expect.objectContaining({ amount: '18.40', paidFromAccountId: 'a1' }),
    );
    buttonNamed(log(fixture), 'Log spend').click();
    await settle(fixture);
    expect(root(fixture).querySelector<HTMLSelectElement>('#entry-paid-with')!.value).toBe('a1');
  });

  it('says which account paid, and that deleting the entry deletes its transaction', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.log.mockReturnValue(
      of({ content: [PAID_WITH], page: 0, size: 50, totalElements: 1, totalPages: 1 }),
    );

    await openLog(fixture, 'Groceries');
    const link = log(fixture).querySelector<HTMLAnchorElement>('.log a');
    expect(link?.textContent).toContain('Paid from Current');
    expect(link?.getAttribute('href')).toBe('/transactions?transaction=t3');

    buttonNamed(log(fixture).querySelector('.log')!, 'Delete').click();
    await settle(fixture);
    expect(root(fixture).querySelector('app-confirm-dialog')?.textContent).toContain(
      'the transaction it recorded in Current is deleted',
    );
  });

  it('says what deleting an envelope takes and what it keeps', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });

    await openLog(fixture, 'Groceries');
    buttonNamed(log(fixture), 'Delete').click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('app-confirm-dialog');
    expect(dialog?.textContent).toContain('Its 2 entries');
    // The thing somebody is actually afraid of, answered before they commit.
    expect(dialog?.textContent).toContain('Transactions stay');
  });

  it('shows a viewer every figure and nothing that writes', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('£208.85');
    expect(buttonNamedOrNull(root(fixture), /New envelope/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Add an envelope/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Raise to/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Leave it/)).toBeNull();

    // The log is a read, and opens; nothing in it writes.
    await openLog(fixture, 'Groceries');
    expect(log(fixture).querySelector('.log')?.textContent).toContain('£86.40');
    for (const name of [/Log spend/, /Edit/, /Archive/, /Delete/, /Stop repeating/]) {
      expect(buttonNamedOrNull(log(fixture), name)).toBeNull();
    }
  });

  it('keeps the list and explains itself when a write is refused', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.archive.mockReturnValue(throwError(() => apiError(409, 'conflict')));

    await openLog(fixture, 'Groceries');
    buttonNamed(log(fixture), 'Archive').click();
    await settle(fixture);
    root(fixture)
      .querySelector<HTMLButtonElement>(
        'app-confirm-dialog .btn-danger, app-confirm-dialog .btn-primary',
      )!
      .click();
    await settle(fixture);

    // A refused write must not empty a screen full of money.
    expect(card(fixture, 'Groceries').textContent).toContain('£208.85');
    // Said once, inside the open envelope: on a phone the sheet covers the top of the page.
    expect(root(fixture).querySelectorAll('[role="alert"]').length).toBe(1);
    expect(log(fixture).querySelector('[role="alert"]')).not.toBeNull();
  });

  function buttonNamedOrNull(host: HTMLElement, name: RegExp): HTMLButtonElement | null {
    return (
      Array.from(host.querySelectorAll('button')).find((button) =>
        name.test(button.getAttribute('aria-label') ?? button.textContent ?? ''),
      ) ?? null
    );
  }
});
