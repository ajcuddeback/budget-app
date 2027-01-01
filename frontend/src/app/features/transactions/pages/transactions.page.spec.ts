import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach } from 'vitest';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  FakeAuth,
  fakeAuth,
  settle,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { CategoriesService } from '../../categories/data/categories.service';
import { Category } from '../../categories/data/category.models';
import { Tag } from '../../categories/data/tag.models';
import { TagsService } from '../../categories/data/tags.service';
import { Ledger, LedgerQuery, Transaction } from '../data/transaction.models';
import { PlanCandidates } from '../data/plan-link.models';
import { PlanLinkService } from '../data/plan-link.service';
import { TransactionsService } from '../data/transactions.service';
import { TransactionsPage } from './transactions.page';
import { BillsService } from '../../bills/data/bills.service';
import { stubDialogs } from '../../../testing/dialog-stub';

const CURRENT: Account = {
  id: 'a1',
  name: 'Current',
  lastFour: '4412',
  type: 'CHECKING',
  currency: 'GBP',
  openingBalance: '100.0000',
  balance: '57.5000',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-11T09:00:00Z',
  version: 1,
  empty: false,
};

const RETIRED: Account = { ...CURRENT, id: 'a2', name: 'Old card', archived: true };

const GROCERIES: Category = {
  id: 'c3',
  name: 'Groceries',
  kind: 'EXPENSE',
  parentId: null,
  parentName: null,
  archived: false,
  createdAt: '2026-11-01T09:00:00Z',
  updatedAt: '2026-11-01T09:00:00Z',
  version: 0,
};

const SHOP: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Current',
  date: '2026-11-11',
  amount: '-42.5000',
  currency: 'GBP',
  payeeId: 'p1',
  payeeName: 'Tesco',
  categoryId: 'c3',
  categoryName: 'Groceries',
  categoryParentName: null,
  note: 'weekly shop',
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-11-11T09:00:00Z',
  updatedAt: '2026-11-11T09:00:00Z',
  version: 2,
};

const UNFILED: Transaction = {
  ...SHOP,
  id: 't2',
  date: '2026-11-12',
  amount: '-9.9900',
  payeeId: null,
  payeeName: null,
  categoryId: null,
  categoryName: null,
  note: null,
};

const ledger = (transactions: readonly Transaction[], overrides: Partial<Ledger> = {}): Ledger => ({
  content: [...transactions],
  pageTotal: '-52.4900',
  pageTotalCurrency: 'GBP',
  page: 0,
  size: 50,
  totalElements: transactions.length,
  totalPages: 1,
  ...overrides,
});

describe('TransactionsPage', () => {
  stubDialogs();

  let auth: FakeAuth;
  // A test that fixes the clock puts it back; the rest run on the real one, which none relies on.
  afterEach(() => vi.useRealTimers());
  const service = {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    suggestPayees: vi.fn(),
    duplicates: vi.fn(),
    payeeHistory: vi.fn(),
  };
  const planLinks = {
    candidates: vi.fn(),
    formCandidates: vi.fn(),
    attach: vi.fn(),
    detach: vi.fn(),
  };
  const NONE: PlanCandidates = {
    transactionId: 't1',
    kind: 'NONE',
    reason: 'TRANSFER',
    currency: 'GBP',
    bills: [],
    income: [],
    truncated: false,
  };
  const BILLS: PlanCandidates = {
    transactionId: 't1',
    kind: 'BILL',
    reason: null,
    currency: 'GBP',
    bills: [
      {
        billId: 'b1',
        billName: 'Water',
        dueDate: '2026-11-10',
        expectedAmount: '40.0000',
        tolerance: null,
        overdue: false,
        amountMatches: false,
        suggested: false,
        suggestedBy: null,
        debtId: null,
        debtName: null,
        debtPrompt: false,
      },
      {
        billId: 'b2',
        billName: 'Groceries club',
        dueDate: '2026-11-12',
        expectedAmount: '42.5000',
        tolerance: null,
        overdue: false,
        amountMatches: true,
        suggested: true,
        suggestedBy: 'NAME_MATCH',
        debtId: null,
        debtName: null,
        debtPrompt: false,
      },
    ],
    income: [],
    truncated: false,
  };
  const accountsService = { list: vi.fn() };
  const categoriesService = { list: vi.fn() };
  const tagsService = { listOrNone: vi.fn() };

  async function render(
    options: {
      role?: HouseholdRole;
      transactions?: readonly Transaction[];
      accounts?: readonly Account[];
      ledgerOverrides?: Partial<Ledger>;
      /** The query string the page was opened with, for a link that arrives pre-filtered. */
      query?: Record<string, string>;
      /** The household's tags (#96). None unless given. */
      tags?: readonly Tag[];
      /** Answers each list query on its own, for a test about which query was asked. */
      list?: (query: LedgerQuery) => Ledger;
      /** What `GET /api/transactions/{id}` answers, for a `?transaction=` link. */
      get?: Transaction;
      /** The household's categories; Groceries alone unless given. */
      categories?: readonly Category[];
      /** What `GET /api/transactions?payeeId=` answers for the panel's chips; nothing unless given. */
      payeeHistory?: readonly Transaction[];
    } = {},
  ): Promise<ComponentFixture<TransactionsPage>> {
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
    });
    for (const fn of Object.values(service)) fn.mockReset();
    accountsService.list.mockReset();
    categoriesService.list.mockReset();
    tagsService.listOrNone.mockReset();
    tagsService.listOrNone.mockReturnValue(of([...(options.tags ?? [])]));
    for (const fn of Object.values(planLinks)) fn.mockReset();
    planLinks.candidates.mockReturnValue(of(NONE));
    planLinks.formCandidates.mockReturnValue(of({ ...NONE, transactionId: null }));
    service.duplicates.mockReturnValue(of({ windowDays: 3, duplicates: [], truncated: false }));

    service.list.mockReturnValue(
      of(ledger(options.transactions ?? [UNFILED, SHOP], options.ledgerOverrides)),
    );
    if (options.get) {
      service.get.mockReturnValue(of(options.get));
    }
    const answer = options.list;
    if (answer) {
      service.list.mockImplementation((query: LedgerQuery) => of(answer(query)));
    }
    service.suggestPayees.mockReturnValue(of([]));
    service.payeeHistory.mockReturnValue(
      options.payeeHistory ? of(ledger(options.payeeHistory)) : throwError(() => apiError(404)),
    );
    accountsService.list.mockReturnValue(
      of({
        content: [...(options.accounts ?? [CURRENT])],
        page: 0,
        size: 200,
        totalElements: 1,
        totalPages: 1,
      }),
    );
    categoriesService.list.mockReturnValue(
      of({
        content: [...(options.categories ?? [GROCERIES])],
        page: 0,
        size: 200,
        totalElements: 1,
        totalPages: 1,
      }),
    );

    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: TransactionsService, useValue: service },
        { provide: PlanLinkService, useValue: planLinks },
        { provide: AccountsService, useValue: accountsService },
        { provide: CategoriesService, useValue: categoriesService },
        { provide: TagsService, useValue: tagsService },
        ...(options.query
          ? [
              {
                provide: ActivatedRoute,
                useValue: {
                  snapshot: { queryParamMap: convertToParamMap(options.query) },
                  queryParamMap: of(convertToParamMap(options.query)),
                },
              },
            ]
          : []),
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(TransactionsPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<TransactionsPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const root = (fixture: ComponentFixture<TransactionsPage>): HTMLElement => fixture.nativeElement;

  /** The timeline's rows: each one button, named by its payee first (see the list's rowLabel). */
  const rowButtons = (fixture: ComponentFixture<TransactionsPage>): HTMLButtonElement[] =>
    Array.from(root(fixture).querySelectorAll<HTMLButtonElement>('app-transaction-list button'));

  function rowNamed(fixture: ComponentFixture<TransactionsPage>, payee: string): HTMLButtonElement {
    const row = rowButtons(fixture).find((button) =>
      button.getAttribute('aria-label')?.startsWith(`${payee},`),
    );
    if (!row) {
      throw new Error(`no row for ${payee}`);
    }
    return row;
  }

  const panelOf = (fixture: ComponentFixture<TransactionsPage>): HTMLElement | null =>
    root(fixture).querySelector<HTMLElement>('app-detail-panel');

  /** Opens the detail panel on a row, as a click on it does, and hands back the panel. */
  async function openRow(
    fixture: ComponentFixture<TransactionsPage>,
    payee: string,
  ): Promise<HTMLElement> {
    rowNamed(fixture, payee).click();
    await settle(fixture);
    const panel = panelOf(fixture);
    if (!panel) {
      throw new Error(`the panel did not open on ${payee}`);
    }
    return panel;
  }

  /** The panel's "Split, tags or a note": Edit, where the row's old Edit button went. */
  async function openEdit(
    fixture: ComponentFixture<TransactionsPage>,
    payee: string,
  ): Promise<void> {
    buttonNamed(await openRow(fixture, payee), /Split, tags or a note/).click();
    await settle(fixture);
  }

  /**
   * Answers the *Needs you* reads the page makes after every ledger read (bill-matches,
   * bank-matches, bank-pairs) at the HTTP boundary. Unanswered they stay pending, and the counts
   * that wait on them (the mascot note, "Nothing here yet") never land. Any left out fails, as an
   * older server's 404 would: the page must ignore that.
   */
  async function answerNeedsYou(
    fixture: ComponentFixture<TransactionsPage>,
    answers: { inbox?: object; questions?: object; pairs?: object } = {},
  ): Promise<void> {
    const http = TestBed.inject(HttpTestingController);
    const reply = (url: string, body: object | undefined) => {
      for (const request of http.match((one) => one.url === url)) {
        if (body === undefined) {
          request.flush(null, { status: 404, statusText: 'Not Found' });
        } else {
          request.flush(body);
        }
      }
    };
    reply('/api/bill-matches', answers.inbox);
    reply('/api/bank-matches', answers.questions);
    reply('/api/bank-pairs', answers.pairs);
    await settle(fixture);
  }

  const CITI: Account = {
    ...CURRENT,
    id: 'c1',
    name: 'Citi',
    type: 'CREDIT_CARD',
    balance: '-300.0000',
  };

  it('offers Pay a card to an owner when the household has an open card', async () => {
    const fixture = await render({ accounts: [CURRENT, CITI] });
    expect(buttonNamed(root(fixture), 'Pay a card')).toBeTruthy();
  });

  it('offers no Pay a card without a card, or with only an archived one', async () => {
    const without = await render();
    expect(() => buttonNamed(root(without), 'Pay a card')).toThrow();
  });

  it('offers no Pay a card for an archived card alone', async () => {
    const archived = await render({ accounts: [CURRENT, { ...CITI, archived: true }] });
    expect(() => buttonNamed(root(archived), 'Pay a card')).toThrow();
  });

  it('gives a viewer no Pay a card, with a card in the household', async () => {
    const fixture = await render({ role: 'VIEWER', accounts: [CURRENT, CITI] });
    expect(() => buttonNamed(root(fixture), 'Pay a card')).toThrow();
  });

  it('lists the ledger with payee, amount and category', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Tesco');
    expect(text(fixture)).toContain('Groceries');
    expect(text(fixture)).toContain('weekly shop');
    expect(text(fixture)).toContain('£42.50');
  });

  it('says a transaction needs a category rather than leaving a blank', async () => {
    const fixture = await render();

    // The thing a person is meant to act on, not an absence to skim past: said in the row's name.
    expect(rowNamed(fixture, 'No payee').getAttribute('aria-label')).toContain('Needs a category');
    expect(rowNamed(fixture, 'Tesco').getAttribute('aria-label')).not.toContain('Needs a category');
  });

  it('asks the server for only uncategorised transactions when that filter is pressed', async () => {
    const fixture = await render();
    service.list.mockClear();

    buttonNamed(root(fixture), /Needs a category/).click();
    await settle(fixture);

    // The queue is all-time: the month's dates go with it, or older rows would never be found.
    const queries = service.list.mock.calls.map(([query]) => query);
    expect(queries.length).toBeGreaterThan(0);
    for (const query of queries) {
      expect(query).toEqual(expect.objectContaining({ uncategorised: true, page: 0 }));
      expect(query.from).toBeUndefined();
      expect(query.to).toBeUndefined();
    }
  });

  it('goes back to the whole month when "needs a category" is pressed again', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 1, 14, 12));
    const fixture = await render();
    buttonNamed(root(fixture), /Needs a category/).click();
    await settle(fixture);
    service.list.mockClear();

    buttonNamed(root(fixture), /Needs a category/).click();
    await settle(fixture);

    // February of a non-leap year, so the last day is not simply "the 30th or 31st".
    expect(service.list).toHaveBeenCalledWith(
      expect.objectContaining({ from: '2026-02-01', to: '2026-02-28', page: 0 }),
    );
    expect(service.list.mock.calls.some(([query]) => query.categoryId !== undefined)).toBe(false);
  });

  it('opens on the "needs a category" queue when the link that brought it asked for it', async () => {
    // Insights' "Give them a category" is /transactions?filter=uncategorised.
    const fixture = await render({ query: { filter: 'uncategorised' } });

    expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ uncategorised: true }));
    expect(buttonNamed(root(fixture), /Needs a category/).getAttribute('aria-pressed')).toBe(
      'true',
    );
  });

  it('opens on the payee the jump bar chose, by id, on every date, and lets it go', async () => {
    const lantern: Transaction = { ...SHOP, payeeId: 'p1', payeeName: 'Lantern Cafe' };
    const fixture = await render({ transactions: [lantern], query: { payeeId: 'p1' } });

    expect(service.list).toHaveBeenCalledWith(
      expect.objectContaining({ payeeId: 'p1', from: undefined, to: undefined }),
    );
    expect(service.list).not.toHaveBeenCalledWith(
      expect.objectContaining({ search: expect.anything() }),
    );
    const chip = root(fixture).querySelector<HTMLButtonElement>('[data-testid="payee-filter"]')!;
    expect(chip.textContent).toContain('Lantern Cafe');
    expect(chip.getAttribute('aria-pressed')).toBe('true');

    chip.click();
    await settle(fixture);
    const last = service.list.mock.calls
      .map(([query]) => query)
      .filter((q) => !q.uncategorised)
      .at(-1);
    expect(last?.payeeId).toBeUndefined();
    expect(root(fixture).querySelector('[data-testid="payee-filter"]')).toBeNull();
  });

  it('never reads a payee name from the address', async () => {
    await render({ query: { search: 'Lantern Cafe' } });

    expect(service.list).not.toHaveBeenCalledWith(
      expect.objectContaining({ search: 'Lantern Cafe' }),
    );
  });

  describe('opened by the + button or the jump bar', () => {
    // The page drops ?do= from the address; this page's route is a stand-in, so that is skipped.
    let navigate: ReturnType<typeof vi.spyOn>;
    beforeEach(() => {
      navigate = vi.spyOn(Router.prototype, 'navigate').mockResolvedValue(true);
    });
    afterEach(() => navigate.mockRestore());

    it('opens Add spending once the accounts are in', async () => {
      const fixture = await render({ query: { do: 'add' } });

      expect(root(fixture).querySelector('dialog')?.textContent).toContain('Add spending');
    });

    it('opens nothing for a viewer', async () => {
      const fixture = await render({ role: 'VIEWER', query: { do: 'add' } });

      expect(root(fixture).querySelector('dialog')).toBeNull();
    });
  });

  it('clears a chosen category when "needs a category" is pressed, since both is a contradiction', async () => {
    const fixture = await render();
    const select = root(fixture).querySelector<HTMLSelectElement>('#filter-category')!;

    select.value = 'c3';
    select.dispatchEvent(new Event('change'));
    await settle(fixture);
    expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ categoryId: 'c3' }));
    service.list.mockClear();

    buttonNamed(root(fixture), /Needs a category/).click();
    await settle(fixture);

    // Every read now is the queue's (the ledger's and its count's alike), and none keeps c3.
    const queries = service.list.mock.calls.map(([query]) => query);
    expect(queries.length).toBeGreaterThan(0);
    for (const query of queries) {
      expect(query.uncategorised).toBe(true);
      expect(query.categoryId).toBeUndefined();
    }
  });

  it('goes back to the first page whenever a filter changes', async () => {
    const fixture = await render({ ledgerOverrides: { totalPages: 3, totalElements: 120 } });

    buttonNamed(root(fixture), /Show more/).click();
    await settle(fixture);
    expect(service.list).toHaveBeenLastCalledWith(expect.objectContaining({ page: 1 }));
    service.list.mockClear();

    const search = root(fixture).querySelector<HTMLInputElement>('#filter-search')!;
    search.value = 'lidl';
    search.dispatchEvent(new Event('change'));
    await settle(fixture);

    // Page 2 of a different query is not a page at all.
    expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ search: 'lidl', page: 0 }));
    expect(service.list.mock.calls.every(([query]) => query.page === 0)).toBe(true);
  });

  it('does not offer an archived account for a new transaction', async () => {
    const fixture = await render({ accounts: [CURRENT, RETIRED] });

    buttonNamed(root(fixture), /Add spending/).click();
    await settle(fixture);

    const options = Array.from(
      root(fixture).querySelectorAll<HTMLOptionElement>('#transaction-account option'),
    ).map((option) => option.textContent?.trim());
    expect(options.some((label) => label?.includes('Current'))).toBe(true);
    expect(options.some((label) => label?.includes('Old card'))).toBe(false);
  });

  it('tells somebody to add an account before offering an entry form', async () => {
    const fixture = await render({ accounts: [] });

    expect(text(fixture)).toContain('has to go somewhere');
  });

  it('offers a viewer no header action at all', async () => {
    const fixture = await render({ role: 'VIEWER', accounts: [CURRENT, CITI] });

    for (const action of [/Move money/, /Pay a card/, /Add spending/]) {
      expect(() => buttonNamed(root(fixture), action)).toThrow();
    }
    expect(text(fixture)).not.toContain('Import a file');
  });

  it('opens a viewer a panel of facts with no control in it', async () => {
    const fixture = await render({ role: 'VIEWER' });

    const panel = await openRow(fixture, 'Tesco');

    expect(panel.textContent).toContain('Groceries');
    const controls = Array.from(panel.querySelectorAll('button')).map((button) =>
      button.getAttribute('aria-label'),
    );
    expect(controls).toEqual([]);
    // Nor does it ask what the row might pay: the answer is only for somebody who can link it.
    expect(planLinks.candidates).not.toHaveBeenCalled();
  });

  describe('Mark cleared', () => {
    const PENDING: Transaction = {
      ...SHOP,
      id: 't3',
      payeeName: 'Lidl',
      status: 'PENDING',
      version: 5,
    };
    const markCleared = (panel: HTMLElement): HTMLButtonElement =>
      buttonNamed(panel, /Mark cleared/);

    it('is offered on a pending row only, and sends just the status and version', async () => {
      const fixture = await render({ transactions: [SHOP, PENDING] });
      service.update.mockReturnValue(of({ ...PENDING, status: 'CLEARED', version: 6 }));

      const cleared = await openRow(fixture, 'Tesco');
      expect(() => markCleared(cleared)).toThrow();

      markCleared(await openRow(fixture, 'Lidl')).click();
      await settle(fixture);

      expect(service.update).toHaveBeenCalledWith('t3', { version: 5, status: 'CLEARED' });
      expect(text(fixture)).toContain('Marked as cleared.');
    });

    it('is not offered to a viewer', async () => {
      const fixture = await render({ role: 'VIEWER', transactions: [PENDING] });

      const panel = await openRow(fixture, 'Lidl');

      expect(panel.textContent).toContain('Pending');
      expect(text(fixture)).not.toContain('Mark cleared');
    });

    it('says why and reloads the ledger when the version was stale', async () => {
      const fixture = await render({ transactions: [PENDING] });
      service.update.mockReturnValue(throwError(() => apiError(409, 'stale-version')));
      const panel = await openRow(fixture, 'Lidl');
      const loads = service.list.mock.calls.length;

      markCleared(panel).click();
      await settle(fixture);

      expect(service.list.mock.calls.length).toBeGreaterThan(loads);
      expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
    });
  });

  describe('deleting a payment with a move from savings (#212)', () => {
    const paid: Transaction = {
      ...SHOP,
      payeeName: 'Northbank Insurance',
      amount: '-600.0000',
      bill: { billId: 'b9', name: 'Car insurance', dueDate: '2026-11-15' },
    };

    /**
     * The bills read before the delete, as the shell reads this month's on every page: whether the
     * server offers saving up, and whether Car insurance saves up in it. Null reads none.
     */
    type Seen = { offered: boolean; saving: boolean } | null;

    async function askToDelete(seen: Seen): Promise<ComponentFixture<TransactionsPage>> {
      const fixture = await render({ transactions: [paid] });
      const http = TestBed.inject(HttpTestingController);
      if (seen) {
        TestBed.inject(BillsService).list('2026-12', false).subscribe();
        http
          .expectOne((one) => one.url === '/api/bills')
          .flush({
            content: [
              {
                id: 'b9',
                name: 'Car insurance',
                occurrences: [],
                ...(seen.saving ? { saveUp: { accountId: 'a2', accountName: 'Savings' } } : {}),
              },
            ],
            ...(seen.offered ? { saveUpOffered: true } : {}),
          });
      }
      await openEdit(fixture, 'Northbank Insurance');
      buttonNamed(root(fixture).querySelector('app-transaction-dialog')!, /^\s*Delete\s*$/).click();
      await settle(fixture);
      return fixture;
    }

    /** Opens the delete confirmation and answers the bill's month with this occurrence. */
    async function confirmation(
      occurrence: Record<string, unknown>,
      seen: Seen = { offered: true, saving: true },
    ): Promise<string> {
      const fixture = await askToDelete(seen);
      // The confirmation is open before the month answers.
      expect(root(fixture).querySelector('app-confirm-dialog')?.textContent).toContain(
        'Your account balance goes back to what it was.',
      );
      const http = TestBed.inject(HttpTestingController);
      const month = http.expectOne((one) => one.url === '/api/bills');
      expect(month.request.params.get('period')).toBe('2026-11');
      // A retired bill's payment can still have its move.
      expect(month.request.params.get('includeInactive')).toBe('true');
      month.flush({
        content: [
          {
            id: 'b9',
            name: 'Car insurance',
            saveUp: { accountId: 'a2', accountName: 'Savings' },
            occurrences: [{ dueDate: '2026-11-15', status: 'PAID', ...occurrence }],
          },
        ],
      });
      await settle(fixture);
      return root(fixture).querySelector('app-confirm-dialog')?.textContent ?? '';
    }

    it('says the move goes too when the payment recorded it', async () => {
      const text = await confirmation({
        fundCovered: '600.0000',
        fundMoveTransactionId: 't8',
        fundMoveRecorded: true,
      });
      expect(text).toContain('This also removes the £600.00 move from Savings.');
      expect(text).not.toContain('unlinks');
    });

    it('says the bank’s transfer is only unlinked when the payment linked it', async () => {
      const text = await confirmation({
        fundCovered: '600.0000',
        fundMoveTransactionId: 't8',
        fundMoveRecorded: false,
      });
      expect(text).toContain("This unlinks the bank's transfer from Savings.");
      expect(text).not.toContain('removes the');
    });

    it('says the move goes too on a server a release behind, which sends no fundMoveRecorded', async () => {
      const text = await confirmation({ fundCovered: '600.0000', fundMoveTransactionId: 't8' });
      expect(text).toContain('This also removes the £600.00 move from Savings.');
    });

    it('says nothing more when the payment has no move', async () => {
      const text = await confirmation({ fundCovered: '600.0000' });
      expect(text).not.toContain('Savings');
      expect(text).toContain('Your account balance goes back to what it was.');
    });

    it('reads the month when the server has stopped offering it but the bill still saves up', async () => {
      const text = await confirmation(
        { fundCovered: '600.0000', fundMoveTransactionId: 't8', fundMoveRecorded: true },
        { offered: false, saving: true },
      );
      expect(text).toContain('This also removes the £600.00 move from Savings.');
    });

    it('asks nothing more of a server that does not offer saving up (a release behind)', async () => {
      const fixture = await askToDelete({ offered: false, saving: false });
      TestBed.inject(HttpTestingController).expectNone((one) => one.url === '/api/bills');
      expect(root(fixture).querySelector('app-confirm-dialog')?.textContent).toContain(
        'Your account balance goes back to what it was.',
      );
    });

    it('asks nothing more while no bills have been read', async () => {
      const fixture = await askToDelete(null);
      TestBed.inject(HttpTestingController).expectNone((one) => one.url === '/api/bills');
      expect(root(fixture).querySelector('app-confirm-dialog')?.textContent).not.toContain(
        'move from',
      );
    });
  });

  it('reads as before when the payment moved nothing back (#212)', async () => {
    const fixture = await render();
    await openEdit(fixture, 'Tesco');
    buttonNamed(root(fixture).querySelector('app-transaction-dialog')!, /^\s*Delete\s*$/).click();
    await settle(fixture);
    // Tesco pays no bill: nothing more is read, and the confirmation reads as before.
    TestBed.inject(HttpTestingController).expectNone((one) => one.url === '/api/bills');
    expect(root(fixture).querySelector('app-confirm-dialog')?.textContent).not.toContain(
      'move from',
    );
  });

  it('keeps the list and explains itself when a delete is refused', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(throwError(() => apiError(409, 'conflict')));

    await openEdit(fixture, 'Tesco');
    buttonNamed(root(fixture).querySelector('app-transaction-dialog')!, /^\s*Delete\s*$/).click();
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('app-confirm-dialog')!, /^\s*Delete\s*$/).click();
    await settle(fixture);

    expect(service.remove).toHaveBeenCalledWith('t1');
    // A refused write must not empty a screen full of money.
    expect(rowNamed(fixture, 'Tesco')).toBeTruthy();
    expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
  });

  describe("the panel's own Edit and Delete", () => {
    it('opens the edit form on the row from Edit', async () => {
      const fixture = await render();
      const panel = await openRow(fixture, 'Tesco');

      buttonNamed(panel, /^\s*Edit\s*$/).click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('app-transaction-dialog');
      expect(dialog).not.toBeNull();
      expect(dialog?.querySelector<HTMLInputElement>('#transaction-payee')?.value).toBe('Tesco');
    });

    it('asks first from Delete, in the same words, and sends the same request', async () => {
      const fixture = await render();
      service.remove.mockReturnValue(of(undefined));
      const panel = await openRow(fixture, 'Tesco');

      buttonNamed(panel, /^\s*Delete\s*$/).click();
      await settle(fixture);

      const confirm = root(fixture).querySelector('app-confirm-dialog');
      expect(confirm?.textContent).toContain('Delete this transaction?');
      expect(confirm?.textContent).toContain('Your account balance goes back to what it was.');
      expect(service.remove).not.toHaveBeenCalled();
      expect(root(fixture).querySelector('app-transaction-dialog')).toBeNull();

      buttonNamed(confirm as HTMLElement, /^\s*Delete\s*$/).click();
      await settle(fixture);

      expect(service.remove).toHaveBeenCalledWith('t1');
    });

    it('offers a viewer neither', async () => {
      const fixture = await render({ role: 'VIEWER' });
      const panel = await openRow(fixture, 'Tesco');

      expect(() => buttonNamed(panel, /^\s*Edit\s*$/)).toThrow();
      expect(() => buttonNamed(panel, /^\s*Delete\s*$/)).toThrow();
    });
  });

  it('keeps the list when a delete from the panel is refused', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(throwError(() => apiError(409, 'conflict')));

    buttonNamed(await openRow(fixture, 'Tesco'), /^\s*Delete\s*$/).click();
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('app-confirm-dialog')!, /^\s*Delete\s*$/).click();
    await settle(fixture);

    expect(service.remove).toHaveBeenCalledWith('t1');
    expect(rowNamed(fixture, 'Tesco')).toBeTruthy();
    expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
  });

  it('says which envelope has no copy in the month a date was moved to, and keeps the old date', async () => {
    const fixture = await render({ transactions: [SHOP] });
    service.update.mockReturnValue(
      throwError(() =>
        apiError(409, 'envelope-missing-in-month', { envelope: 'Groceries', period: '2026-10' }),
      ),
    );

    await openEdit(fixture, 'Tesco');
    const date = root(fixture).querySelector<HTMLInputElement>('#transaction-date')!;
    date.value = '2026-10-28';
    date.dispatchEvent(new Event('input'));
    await settle(fixture);
    buttonNamed(root(fixture), /Save/).click();
    await settle(fixture);

    expect(root(fixture).querySelector('dialog [role="alert"]')?.textContent).toContain(
      'Groceries has no envelope in October 2026. Take this out of it first, or add one.',
    );
    expect(text(fixture)).toContain('Tesco');
  });

  it('says nothing matches when a filter is set, and nothing is recorded when none is', async () => {
    const empty = await render({ transactions: [], ledgerOverrides: { totalElements: 0 } });
    await answerNeedsYou(empty);
    // The month's rows were none, and so was everything ever: the ledger asked both.
    expect(service.list).toHaveBeenCalledWith({ page: 0 });
    expect(text(empty)).toContain('Nothing here yet');
    expect(buttonNamed(root(empty), /Add spending/)).toBeTruthy();

    // Rows exist, only none this month: the filters stay, and a search can come up empty.
    TestBed.resetTestingModule();
    const thisMonth = await render({
      list: (query) => ledger(query.from === undefined && !query.search ? [SHOP] : []),
    });
    await answerNeedsYou(thisMonth);
    expect(text(thisMonth)).not.toContain('Nothing here yet');
    const search = root(thisMonth).querySelector<HTMLInputElement>('#filter-search')!;
    search.value = 'nothing like this';
    search.dispatchEvent(new Event('change'));
    await settle(thisMonth);
    await answerNeedsYou(thisMonth);

    expect(text(thisMonth)).toContain('Nothing matches');
    expect(text(thisMonth)).not.toContain('Nothing here yet');
  });

  it('records a transaction with the sign taken from the direction, not from typing', async () => {
    const fixture = await render();
    service.create.mockReturnValue(of(SHOP));

    buttonNamed(root(fixture), /Add spending/).click();
    await settle(fixture);

    const host = root(fixture);
    const amount = host.querySelector<HTMLInputElement>('#transaction-amount')!;
    amount.value = '42.50';
    amount.dispatchEvent(new Event('input'));
    const date = host.querySelector<HTMLInputElement>('#transaction-date')!;
    date.value = '2026-11-11';
    date.dispatchEvent(new Event('input'));
    await settle(fixture);

    buttonNamed(host, /Save/).click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith(
      expect.objectContaining({ accountId: 'a1', amount: '-42.50' }),
    );
  });

  it('closes the transaction dialog when it is dismissed, not only when it is saved', async () => {
    const fixture = await render();
    buttonNamed(root(fixture), /Add spending/).click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')).not.toBeNull();

    // The native event is `close` and the directive emits `dismissed`; the template listened for
    // `closed`, which nothing emits — so pressing Escape left the page holding a dialog it
    // believed was open, and the next Add spending opened nothing.
    root(fixture).querySelector('dialog')!.dispatchEvent(new Event('close'));
    await settle(fixture);

    expect(root(fixture).querySelector('dialog')).toBeNull();
  });
  describe('the redesigned ledger (transactions.md, Redesign (A))', () => {
    const OLDER: Transaction = {
      ...SHOP,
      id: 't8',
      date: '2026-11-02',
      payeeName: 'Boots',
      version: 1,
    };

    it('asks for the whole current month by default, first day to last', async () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 10, 20, 12));

      await render();

      expect(service.list.mock.calls[0][0]).toEqual(
        expect.objectContaining({ from: '2026-11-01', to: '2026-11-30', page: 0 }),
      );
    });

    it('adds the month before on Show October, and keeps offering the one before that', async () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 10, 20, 12));
      const fixture = await render();
      service.list.mockClear();

      buttonNamed(root(fixture), /^\s*Show October\s*$/).click();
      await settle(fixture);

      expect(service.list).toHaveBeenCalledWith(
        expect.objectContaining({ from: '2026-10-01', to: '2026-11-30', page: 0 }),
      );
      // Two whole months are still whole months: the end line goes on to September.
      expect(buttonNamed(root(fixture), /^\s*Show September\s*$/)).toBeTruthy();
    });

    it('asks for every date when the link that opened it names an account', async () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 10, 20, 12));

      await render({ query: { accountId: 'a1' } });

      const first = service.list.mock.calls[0][0];
      expect(first.accountId).toBe('a1');
      expect(first.from).toBeUndefined();
      expect(first.to).toBeUndefined();
    });

    it('asks for the uncategorised count on its own, with no other filter', async () => {
      await render({ query: { accountId: 'a1' } });

      expect(service.list).toHaveBeenCalledWith({ uncategorised: true, page: 0 });
    });

    it('opens the panel on the row a ?transaction= link names, on its account and day', async () => {
      const fixture = await render({
        query: { transaction: 't1' },
        transactions: [SHOP],
        get: SHOP,
      });

      expect(service.get).toHaveBeenCalledWith('t1');
      expect(service.list).toHaveBeenCalledWith(
        expect.objectContaining({ accountId: 'a1', from: '2026-11-11', to: '2026-11-11' }),
      );
      expect(panelOf(fixture)?.querySelector('h2')?.textContent?.trim()).toBe('Tesco');
    });

    it('says how many need a category, and applies that filter when the note is pressed', async () => {
      const fixture = await render({
        list: (query) =>
          query.uncategorised ? ledger([UNFILED], { totalElements: 3 }) : ledger([UNFILED, SHOP]),
      });
      await answerNeedsYou(fixture);
      expect(text(fixture)).toContain('3 transactions need a category');
      service.list.mockClear();

      buttonNamed(root(fixture), /^\s*Show them\s*$/).click();
      await settle(fixture);

      expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ uncategorised: true }));
      expect(buttonNamed(root(fixture), /Needs a category/).getAttribute('aria-pressed')).toBe(
        'true',
      );
      // The queue is now on screen: the note that leads to it has done its job.
      expect(text(fixture)).not.toContain('need a category');
    });

    it('shows no mascot note when nothing needs a category', async () => {
      const fixture = await render({
        list: (query) => (query.uncategorised ? ledger([]) : ledger([SHOP])),
      });
      await answerNeedsYou(fixture);

      expect(text(fixture)).not.toContain('need a category');
    });

    it('appends the next page on Show more, keeping the rows already shown', async () => {
      const fixture = await render({
        list: (query) =>
          query.page === 1
            ? ledger([OLDER], { page: 1, totalPages: 2, totalElements: 2 })
            : ledger([SHOP], { totalPages: 2, totalElements: 2 }),
      });

      buttonNamed(root(fixture), /Show more/).click();
      await settle(fixture);

      expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ page: 1 }));
      expect(rowNamed(fixture, 'Tesco')).toBeTruthy();
      expect(rowNamed(fixture, 'Boots')).toBeTruthy();
      expect(() => buttonNamed(root(fixture), /Show more/)).toThrow();
    });

    it("joins the Needs you reads to the rows: a bill-match ask becomes the row's chip", async () => {
      const fixture = await render({ transactions: [SHOP] });

      await answerNeedsYou(fixture, {
        inbox: {
          marked: [],
          asks: [
            {
              id: 'k1',
              reason: 'OUT_OF_RANGE',
              transactionId: 't1',
              date: SHOP.date,
              amount: SHOP.amount,
              payeeName: 'Tesco',
              accountName: 'Current',
              choices: [
                {
                  billId: 'b1',
                  billName: 'Water',
                  dueDate: '2026-11-10',
                  low: '40.0000',
                  high: '40.0000',
                  amountVaries: false,
                },
              ],
            },
          ],
          asksTotal: 1,
          currency: 'GBP',
        },
      });

      expect(rowNamed(fixture, 'Tesco').getAttribute('aria-label')).toContain(
        'Is it the Water bill?',
      );
    });

    it('still lists the rows when every Needs you read fails', async () => {
      const fixture = await render({ transactions: [SHOP] });

      await answerNeedsYou(fixture);

      expect(rowNamed(fixture, 'Tesco').getAttribute('aria-label')).toBe(
        'Tesco, minus £42.50, Wednesday 11 Nov',
      );
    });

    it('closes the panel on Close, and on Escape', async () => {
      const fixture = await render();
      const panel = await openRow(fixture, 'Tesco');

      // Escape on the modal sheet is the browser's: it closes the dialog, which says so.
      const sheet = panel.closest('dialog')!;
      sheet.removeAttribute('open');
      sheet.dispatchEvent(new Event('close'));
      await settle(fixture);
      expect(panelOf(fixture)).toBeNull();

      await openRow(fixture, 'Tesco');
      // The shared sheet's own close button, beside the panel it holds.
      root(fixture)
        .querySelector<HTMLButtonElement>('app-sheet button[aria-label="Close"]')!
        .click();
      await settle(fixture);
      expect(panelOf(fixture)).toBeNull();
    });

    it('asks what the opened row might pay, for the match line', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.candidates.mockReturnValue(of(BILLS));

      const panel = await openRow(fixture, 'Tesco');

      expect(planLinks.candidates).toHaveBeenCalledWith('t1');
      expect(buttonNamed(panel, /Match to a bill or debt/).textContent).toContain(
        'Looks like Groceries club',
      );
    });

    it('deletes from the Edit footer only after the confirmation, and closes the panel', async () => {
      const fixture = await render();
      service.remove.mockReturnValue(of(undefined));

      await openEdit(fixture, 'Tesco');
      buttonNamed(root(fixture).querySelector('app-transaction-dialog')!, /^\s*Delete\s*$/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('app-transaction-dialog')).toBeNull();
      expect(service.remove).not.toHaveBeenCalled();

      buttonNamed(root(fixture).querySelector('app-confirm-dialog')!, /^\s*Delete\s*$/).click();
      await settle(fixture);

      expect(service.remove).toHaveBeenCalledWith('t1');
      expect(text(fixture)).toContain('Transaction deleted.');
      expect(panelOf(fixture)).toBeNull();
    });

    it('opens Edit from "What was it?", where Add a category went', async () => {
      const fixture = await render();

      buttonNamed(await openRow(fixture, 'No payee'), /What was it\?/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('app-transaction-dialog h2')?.textContent).toContain(
        'Edit transaction',
      );
      expect(root(fixture).querySelector<HTMLSelectElement>('#transaction-category')!.value).toBe(
        '',
      );
    });

    describe('a bank-synced row', () => {
      const SYNCED: Transaction = { ...SHOP, synced: true };

      it('sends the amount changed after Change it anyway, signed, with the version read', async () => {
        const fixture = await render({ transactions: [SYNCED] });
        service.update.mockReturnValue(of({ ...SYNCED, amount: '-50.0000', version: 3 }));

        await openEdit(fixture, 'Tesco');
        expect(root(fixture).querySelector('#transaction-amount')).toBeNull();
        buttonNamed(root(fixture), /Change it anyway/).click();
        await settle(fixture);
        await typeInto(fixture, '#transaction-amount', '50');
        buttonNamed(root(fixture), /^\s*Save\s*$/).click();
        await settle(fixture);

        expect(service.update).toHaveBeenCalledWith(
          't1',
          expect.objectContaining({ version: 2, amount: '-50' }),
        );
      });

      it("sends no amount, date or account when the bank's figures were left locked", async () => {
        const fixture = await render({ transactions: [SYNCED] });
        service.update.mockReturnValue(of(SYNCED));

        await openEdit(fixture, 'Tesco');
        await typeInto(fixture, '#transaction-note', 'for the hall');
        buttonNamed(root(fixture), /^\s*Save\s*$/).click();
        await settle(fixture);

        const patch = service.update.mock.lastCall?.[1];
        expect(patch).toEqual(expect.objectContaining({ version: 2, note: 'for the hall' }));
        expect(patch).not.toHaveProperty('amount');
        expect(patch).not.toHaveProperty('date');
      });
    });

    it('puts a row in an envelope from the panel, naming the transaction', async () => {
      const fixture = await render({ transactions: [SHOP] });
      const http = TestBed.inject(HttpTestingController);

      buttonNamed(await openRow(fixture, 'Tesco'), /Put in an envelope/).click();
      await settle(fixture);
      for (const request of http.match((one) => one.url === '/api/envelopes')) {
        request.flush({
          content: [
            {
              id: 'e1',
              name: 'Food',
              period: '2026-11',
              categoryId: 'c3',
              categoryName: 'Groceries',
              categoryParentName: null,
              amount: '200.0000',
              spent: '0.0000',
              remaining: '200.0000',
              currency: 'GBP',
              entryCount: 0,
              empty: true,
              archived: false,
              createdAt: '2026-11-01T09:00:00Z',
              updatedAt: '2026-11-01T09:00:00Z',
              version: 0,
            },
          ],
          page: 0,
          size: 200,
          totalElements: 1,
          totalPages: 1,
        });
      }
      await settle(fixture);
      const sheet = root(fixture).querySelector<HTMLElement>('app-put-in-envelope')!;
      const select = sheet.querySelector<HTMLSelectElement>('#put-in-envelope')!;
      select.value = 'e1';
      select.dispatchEvent(new Event('change'));
      await settle(fixture);
      buttonNamed(sheet, /Put in envelope/).click();
      await settle(fixture);

      const write = http.expectOne((one) => one.url === '/api/envelopes/e1/entries');
      expect(write.request.method).toBe('POST');
      expect(write.request.body).toEqual({ transactionId: 't1' });
    });
  });

  describe('Linking a recorded transaction to a bill or paycheck (#112)', () => {
    /** "Match to a bill or debt" in the panel: the plan-link question opens inside it. */
    async function openMatch(fixture: ComponentFixture<TransactionsPage>, payee: string) {
      buttonNamed(await openRow(fixture, payee), /Match to a (bill or debt|paycheck)/).click();
      await settle(fixture);
      expect(panelOf(fixture)?.querySelector('app-plan-link-panel')).not.toBeNull();
    }

    it('names the paycheck a deposit counts as', async () => {
      const paid: Transaction = {
        ...SHOP,
        amount: '1200.0000',
        income: { incomeSourceId: 'i1', name: 'Acme pay', payDate: '2026-11-11' },
      };
      const fixture = await render({ transactions: [paid] });
      planLinks.candidates.mockReturnValue(of({ ...NONE, reason: 'ALREADY_PLANNED' }));

      await openMatch(fixture, 'Tesco');

      expect(text(fixture)).toContain('Counted as the Acme pay paycheck');
      expect(rowNamed(fixture, 'Tesco').textContent).toContain('Acme pay received');
    });

    it('asks "Which paycheck is this?" for money in, from the row, and links it without a rule', async () => {
      const deposit: Transaction = { ...SHOP, id: 't9', amount: '1200.0000', payeeName: 'Acme' };
      const fixture = await render({ transactions: [deposit] });
      planLinks.candidates.mockReturnValue(
        of({
          ...NONE,
          transactionId: 't9',
          kind: 'INCOME',
          reason: null,
          income: [
            {
              incomeSourceId: 'i1',
              incomeSourceName: 'Acme pay',
              payDate: '2026-11-11',
              plannedAmount: '1200.0000',
              amountMatches: true,
              suggested: true,
              suggestedBy: 'NAME_MATCH',
            },
          ],
        }),
      );
      planLinks.attach.mockReturnValue(of({}));

      await openMatch(fixture, 'Acme');

      expect(text(fixture)).toContain('Which paycheck is this?');
      expect(root(fixture).querySelector('input[type=checkbox]')).toBeNull();
      buttonNamed(root(fixture), /Mark paycheck received/).click();
      await settle(fixture);

      expect(planLinks.attach).toHaveBeenCalledWith('t9', {
        incomeSourceId: 'i1',
        payDate: '2026-11-11',
      });
    });

    it('offers a paycheck received with no deposit, says so, and links it (#116)', async () => {
      const deposit: Transaction = { ...SHOP, id: 't9', amount: '1210.0000', payeeName: 'Acme' };
      const fixture = await render({ transactions: [deposit] });
      planLinks.candidates.mockReturnValue(
        of({
          ...NONE,
          transactionId: 't9',
          kind: 'INCOME',
          reason: null,
          income: [
            {
              incomeSourceId: 'i1',
              incomeSourceName: 'Acme pay',
              payDate: '2026-11-11',
              plannedAmount: '1200.0000',
              amountMatches: false,
              suggested: false,
              suggestedBy: null,
              receivedWithoutDeposit: true,
            },
          ],
        }),
      );
      planLinks.attach.mockReturnValue(of({}));

      await openMatch(fixture, 'Acme');

      expect(text(fixture)).toContain('Received, no deposit');
      root(fixture).querySelector<HTMLInputElement>('input[type=radio]')!.click();
      await settle(fixture);
      buttonNamed(root(fixture), /Mark paycheck received/).click();
      await settle(fixture);

      expect(planLinks.attach).toHaveBeenCalledWith('t9', {
        incomeSourceId: 'i1',
        payDate: '2026-11-11',
      });
    });

    describe('a deposit of another size, a paycheck already received, and every paycheck (0.10.2)', () => {
      const deposit: Transaction = {
        ...SHOP,
        id: 't9',
        amount: '2150.0000',
        payeeName: 'Northwind Pay',
      };
      const open = {
        incomeSourceId: 'i1',
        incomeSourceName: 'Paycheck',
        payDate: '2026-11-11',
        plannedAmount: '2000.0000',
        amountMatches: false,
        suggested: false,
        suggestedBy: null,
        amountDifference: '150.0000',
      };
      const received = {
        incomeSourceId: 'i2',
        incomeSourceName: 'Northwind Pay',
        payDate: '2026-11-11',
        receivedAmount: '2000.0000',
        depositId: 'd1',
        depositDate: '2026-11-11',
        depositAccountName: 'Riverbank Checking',
        replaceable: true,
        notReplaceable: null,
      };
      const question = (extra: Partial<PlanCandidates>): PlanCandidates => ({
        ...NONE,
        transactionId: 't9',
        kind: 'INCOME',
        reason: null,
        income: [],
        ...extra,
      });

      it('says how much more than planned, in one short tag', async () => {
        const fixture = await render({ transactions: [deposit] });
        planLinks.candidates.mockReturnValue(of(question({ income: [open] })));
        planLinks.attach.mockReturnValue(of({}));

        await openMatch(fixture, 'Northwind Pay');

        expect(text(fixture)).toContain('+£150.00');
        expect(text(fixture)).toContain('Paycheck · 11 Nov');
        expect(text(fixture)).toContain('£2,000.00 planned');
        expect(text(fixture)).not.toContain('Amount differs');
        root(fixture).querySelector<HTMLInputElement>('input[type=radio]')!.click();
        await settle(fixture);
        // One short line per item: no sentence explaining what linking counts.
        expect(text(fixture)).not.toContain('as received this month');
        buttonNamed(root(fixture), /Mark paycheck received/).click();
        await settle(fixture);
        expect(planLinks.attach).toHaveBeenCalledWith('t9', {
          incomeSourceId: 'i1',
          payDate: '2026-11-11',
        });
      });

      it('says how much less than planned', async () => {
        const fixture = await render({ transactions: [deposit] });
        planLinks.candidates.mockReturnValue(
          of(question({ income: [{ ...open, amountDifference: '-50.0000' }] })),
        );

        await openMatch(fixture, 'Northwind Pay');

        expect(text(fixture)).toContain('−£50.00');
      });

      it('offers a paycheck marked received by hand, and replaces its recorded deposit', async () => {
        const fixture = await render({ transactions: [deposit] });
        planLinks.candidates.mockReturnValue(of(question({ received: [received] })));
        planLinks.attach.mockReturnValue(of({}));

        await openMatch(fixture, 'Northwind Pay');

        expect(text(fixture)).toContain('Already received');
        expect(text(fixture)).toContain('Northwind Pay · 11 Nov · £2,000.00');
        expect(text(fixture)).toContain('Use this deposit instead');
        root(fixture).querySelector<HTMLInputElement>('input[type=radio]')!.click();
        await settle(fixture);
        buttonNamed(root(fixture), /Use this deposit instead/).click();
        await settle(fixture);

        expect(planLinks.attach).toHaveBeenCalledWith('t9', {
          incomeSourceId: 'i2',
          payDate: '2026-11-11',
          replaceRecordedDeposit: true,
        });
        expect(text(fixture)).toContain('Linked. The paycheck uses this deposit.');
      });

      it('says why a recorded deposit stays, and cannot choose it', async () => {
        const fixture = await render({ transactions: [deposit] });
        planLinks.candidates.mockReturnValue(
          of(
            question({
              received: [{ ...received, replaceable: false, notReplaceable: 'RECONCILED' }],
            }),
          ),
        );

        await openMatch(fixture, 'Northwind Pay');

        expect(text(fixture)).toContain('Reconciled, so it stays.');
        expect(root(fixture).querySelector<HTMLInputElement>('input[type=radio]')!.disabled).toBe(
          true,
        );
      });

      it('offers every paycheck when none is near, and reads the wider list', async () => {
        const fixture = await render({ transactions: [deposit] });
        planLinks.candidates.mockImplementation((_id: string, wider?: boolean) =>
          of(wider ? question({ income: [open], wider: true }) : question({})),
        );

        await openMatch(fixture, 'Northwind Pay');

        expect(text(fixture)).toContain('No paychecks near this date.');
        buttonNamed(root(fixture), /Show all paychecks/).click();
        await settle(fixture);

        expect(planLinks.candidates).toHaveBeenLastCalledWith('t9', true);
        expect(text(fixture)).toContain('Paycheck');
        expect(() => buttonNamed(root(fixture), /Show all paychecks/)).toThrow();
      });
    });

    it('says nothing extra about a paycheck not yet received', async () => {
      const deposit: Transaction = { ...SHOP, id: 't9', amount: '1200.0000', payeeName: 'Acme' };
      const fixture = await render({ transactions: [deposit] });
      planLinks.candidates.mockReturnValue(
        of({
          ...NONE,
          transactionId: 't9',
          kind: 'INCOME',
          reason: null,
          income: [
            {
              incomeSourceId: 'i1',
              incomeSourceName: 'Acme pay',
              payDate: '2026-11-11',
              plannedAmount: '1200.0000',
              amountMatches: true,
              suggested: false,
              suggestedBy: null,
            },
          ],
        }),
      );

      await openMatch(fixture, 'Acme');

      expect(text(fixture)).toContain('Which paycheck is this?');
      expect(text(fixture)).not.toContain('Received, no deposit');
    });

    it('shows what a linked row counts as and unlinks it', async () => {
      const linked: Transaction = {
        ...SHOP,
        bill: { billId: 'b1', name: 'Water', dueDate: '2026-11-10' },
      };
      const fixture = await render({ transactions: [linked] });
      planLinks.candidates.mockReturnValue(of({ ...NONE, reason: 'ALREADY_PLANNED' }));
      planLinks.detach.mockReturnValue(of(undefined));

      await openMatch(fixture, 'Tesco');
      expect(text(fixture)).toContain('Counted as the Water bill');

      buttonNamed(root(fixture), /Unlink/).click();
      await settle(fixture);

      expect(planLinks.detach).toHaveBeenCalledWith('t1');
      expect(text(fixture)).toContain('Unlinked');
    });

    it('explains that a bill recorded the transaction when unlinking is refused', async () => {
      const linked: Transaction = {
        ...SHOP,
        bill: { billId: 'b1', name: 'Water', dueDate: '2026-11-10' },
      };
      const fixture = await render({ transactions: [linked] });
      planLinks.candidates.mockReturnValue(of({ ...NONE, reason: 'ALREADY_PLANNED' }));
      planLinks.detach.mockReturnValue(
        throwError(() => apiError(409, 'transaction-recorded-by-bill')),
      );

      await openMatch(fixture, 'Tesco');
      buttonNamed(root(fixture), /Unlink/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('Un-pay the bill on Budget');
    });

    it('offers a viewer no link controls and never asks', async () => {
      const fixture = await render({ role: 'VIEWER' });

      const panel = await openRow(fixture, 'Tesco');

      expect(() => buttonNamed(panel, /Match to a bill or debt/)).toThrow();
      expect(planLinks.candidates).not.toHaveBeenCalled();
    });

    it('links a bill from the row, with the remember choice, and says why when refused', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.candidates.mockReturnValue(of({ ...BILLS, transactionId: 't1' }));
      planLinks.attach.mockReturnValueOnce(
        throwError(() => apiError(409, 'transaction-already-planned')),
      );

      await openMatch(fixture, 'Tesco');
      expect(text(fixture)).toContain('Is this a bill?');
      root(fixture).querySelector<HTMLInputElement>('input[type=checkbox]')!.click();
      await settle(fixture);
      buttonNamed(root(fixture), /Mark bill paid/).click();
      await settle(fixture);

      expect(planLinks.attach).toHaveBeenCalledWith('t1', {
        billId: 'b2',
        dueDate: '2026-11-12',
        rememberRule: true,
      });
      expect(text(fixture)).toContain('already counts this transaction');
    });

    it('offers each bill on its nearest date, ticks the loan, and says the amount differs (the AutoFin loan, 0.8.2)', async () => {
      const loanDate = (dueDate: string, overdue = false) => ({
        billId: 'autofin',
        billName: 'AutoFin Loan',
        dueDate,
        expectedAmount: '418.2000',
        tolerance: null,
        overdue,
        amountMatches: false,
        suggested: false,
        suggestedBy: null,
        debtId: 'd1',
        debtName: 'AutoFin Loan',
        debtPrompt: true,
        existingPayment: null,
      });
      const fixture = await render({ transactions: [SHOP] });
      planLinks.candidates.mockReturnValue(
        of({
          ...BILLS,
          transactionId: 't1',
          // The server's order: nearest the payment first.
          bills: [loanDate('2026-12-24', true), loanDate('2027-01-07'), loanDate('2027-01-21')],
        }),
      );
      planLinks.attach.mockReturnValue(of({ debtPaymentRecorded: true }));

      await openMatch(fixture, 'Tesco');
      const radios = () =>
        Array.from(
          root(fixture).querySelectorAll<HTMLInputElement>('app-plan-link-panel input[type=radio]'),
        );
      expect(radios()).toHaveLength(1);
      expect(text(fixture)).toContain('24 Dec 2026');
      expect(text(fixture)).not.toContain('7 Jan 2027');
      buttonNamed(root(fixture), /Another date/).click();
      await settle(fixture);
      expect(radios()).toHaveLength(3);
      buttonNamed(root(fixture), /Only the nearest dates/).click();
      await settle(fixture);

      radios()[0].click();
      await settle(fixture);
      const box = Array.from(
        root(fixture).querySelectorAll<HTMLInputElement>(
          'app-plan-link-panel input[type=checkbox]',
        ),
      ).find((one) => one.closest('label')?.textContent?.includes('Also record this against'))!;
      expect(box.checked).toBe(true);
      expect(text(fixture)).toContain('The bill stays as it is.');

      buttonNamed(root(fixture), /Mark bill paid/).click();
      await settle(fixture);
      expect(planLinks.attach).toHaveBeenCalledWith('t1', {
        billId: 'autofin',
        dueDate: '2026-12-24',
        recordDebtPayment: true,
      });
    });

    it('starts the loan box unticked with the note when a payment near the row is already on the loan', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.candidates.mockReturnValue(
        of({
          ...BILLS,
          transactionId: 't1',
          bills: [
            {
              ...BILLS.bills[0],
              billId: 'autofin',
              billName: 'AutoFin Loan',
              dueDate: '2027-01-07',
              debtId: 'd1',
              debtName: 'AutoFin Loan',
              debtPrompt: true,
              existingPayment: { amount: '852.4000', date: '2026-12-25' },
            },
          ],
        }),
      );
      planLinks.attach.mockReturnValue(of({ debtPaymentRecorded: true, debtPaymentSkipped: null }));

      await openMatch(fixture, 'Tesco');
      root(fixture)
        .querySelector<HTMLInputElement>('app-plan-link-panel input[type=radio]')!
        .click();
      await settle(fixture);
      const box = Array.from(
        root(fixture).querySelectorAll<HTMLInputElement>(
          'app-plan-link-panel input[type=checkbox]',
        ),
      ).find((one) => one.closest('label')?.textContent?.includes('Also record this against'))!;
      expect(box.checked).toBe(false);
      expect(text(fixture)).toContain('is already logged for this debt on');

      // Ticked anyway: the person says it is another payment.
      box.click();
      await settle(fixture);
      buttonNamed(root(fixture), /Mark bill paid/).click();
      await settle(fixture);
      expect(planLinks.attach).toHaveBeenCalledWith('t1', {
        billId: 'autofin',
        dueDate: '2027-01-07',
        recordDebtPayment: true,
        secondDebtPayment: true,
      });
    });

    it('says the loan already has the payment when the server skipped it', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.candidates.mockReturnValue(of({ ...BILLS, transactionId: 't1' }));
      planLinks.attach.mockReturnValue(
        of({ debtPaymentRecorded: false, debtPaymentSkipped: 'ALREADY_LOGGED' }),
      );

      await openMatch(fixture, 'Tesco');
      buttonNamed(root(fixture), /Mark bill paid/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('the loan already has this payment');
    });

    it('never asks after a save: the question is on the form instead', async () => {
      const fixture = await render();
      service.create.mockReturnValue(of(SHOP));

      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('Transaction recorded');
      expect(planLinks.candidates).not.toHaveBeenCalled();
      expect(root(fixture).querySelector('app-plan-link-panel')).toBeNull();
    });
  });

  // A pause longer than the page's own, so the debounced list has been asked for.
  const pause = () => new Promise<void>((resolve) => setTimeout(resolve, 380));

  async function openAdd(fixture: ComponentFixture<TransactionsPage>): Promise<void> {
    buttonNamed(root(fixture), /Add spending/).click();
    await settle(fixture);
    await pause();
    await settle(fixture);
  }

  async function typeInto(
    fixture: ComponentFixture<TransactionsPage>,
    selector: string,
    value: string,
  ): Promise<void> {
    const input = root(fixture).querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    await settle(fixture);
  }

  const planSelect = (fixture: ComponentFixture<TransactionsPage>) =>
    root(fixture).querySelector<HTMLSelectElement>('#transaction-plan');

  /**
   * Add spending's one line for a suggestion the server pre-filled ("Pays the Water bill ·
   * Suggested"), or `''` when there is none and the field sits in the disclosure instead.
   */
  const suggestedLine = (fixture: ComponentFixture<TransactionsPage>): string =>
    root(fixture).querySelector('.suggested-line')?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  /** "Change" on the suggested line: the field opens, with the suggestion still chosen. */
  async function changePlan(fixture: ComponentFixture<TransactionsPage>): Promise<void> {
    buttonNamed(root(fixture), /^\s*Change\s*$/).click();
    await settle(fixture);
  }

  describe('"Pays a bill" on the form (#115)', () => {
    const FORM_BILLS: PlanCandidates = { ...BILLS, transactionId: null };

    const UNSUGGESTED: PlanCandidates = {
      ...FORM_BILLS,
      bills: FORM_BILLS.bills.map((bill) => ({ ...bill, suggested: false, suggestedBy: null })),
    };
    const BY_RULE: PlanCandidates = {
      ...FORM_BILLS,
      bills: FORM_BILLS.bills.map((bill) =>
        bill.billId === 'b2' ? { ...bill, suggestedBy: 'RULE_MATCH' as const } : bill,
      ),
    };
    const hint = (fixture: ComponentFixture<TransactionsPage>) =>
      root(fixture).querySelector('#transaction-plan-hint')?.textContent?.trim() ?? '';

    it('asks for the list for the date, direction and account, and shows it unselected', async () => {
      const fixture = await render();
      // An amount that matches is not a reason: with nothing `suggested` the field stays empty.
      planLinks.formCandidates.mockReturnValue(of(UNSUGGESTED));

      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');

      expect(planLinks.formCandidates).toHaveBeenCalledWith(
        expect.objectContaining({ direction: 'OUT', accountId: 'a1', currency: 'GBP' }),
      );
      const select = planSelect(fixture)!;
      expect(root(fixture).querySelector('label[for=transaction-plan]')?.textContent).toContain(
        'Pays a bill',
      );
      expect(select.value).toBe('');
      expect(hint(fixture)).toBe('Optional. Marks that bill paid with this payment.');
      const options = Array.from(select.options).map((option) => option.textContent?.trim() ?? '');
      expect(options).toContain('Not linked');
      expect(options.some((label) => label.includes('Water'))).toBe(true);
    });

    it("pre-fills the bill the payee's name matches, says why, and sends it", async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(of(SHOP));

      await openAdd(fixture);
      expect(suggestedLine(fixture)).toContain('Pays the Groceries club bill · Suggested');
      expect(planSelect(fixture)).toBeNull();
      await changePlan(fixture);
      expect(planSelect(fixture)!.value).toContain('b2');
      expect(hint(fixture)).toBe('Suggested: the name matches');
      expect(text(fixture)).not.toContain('Looks like');
      // A bill chosen rules out an envelope.
      expect(text(fixture)).not.toContain('Which envelope?');
      await typeInto(fixture, '#transaction-amount', '42.50');
      await typeInto(fixture, '#transaction-payee', 'Tesco');
      await pause();
      await settle(fixture);
      expect(text(fixture)).toContain(
        'Remember: Tesco charges of about £42.50 to Current pay this bill',
      );
      root(fixture).querySelector<HTMLInputElement>('input[type=checkbox]')!.click();
      await settle(fixture);

      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.create).toHaveBeenCalledWith(
        expect.objectContaining({
          planLink: { billId: 'b2', dueDate: '2026-11-12', rememberRule: true },
        }),
      );
      expect(text(fixture)).toContain('recorded and linked');
    });

    it('says the loan already had the payment when the save’s link logged none (0.8.2)', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(
        of({
          ...SHOP,
          planLink: { debtPaymentRecorded: false, debtPaymentSkipped: 'ALREADY_LOGGED' as const },
        }),
      );
      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await pause();
      await settle(fixture);

      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('The loan already has this payment.');
    });

    it('forgets the bill list after a save, so the next form asks afresh', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(of(SHOP));
      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await pause();
      await settle(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);
      expect(text(fixture)).toContain('recorded and linked');

      // The bill was paid by that save: the next form must not show the old list while it asks.
      const reread = new Subject<PlanCandidates>();
      planLinks.formCandidates.mockReturnValue(reread);
      await openAdd(fixture);

      const options = Array.from(planSelect(fixture)?.options ?? []).map((o) => o.textContent);
      expect(options.some((label) => label?.includes('Water'))).toBe(false);
      expect(planSelect(fixture)?.value ?? '').toBe('');
      expect(suggestedLine(fixture)).toBe('');
    });

    it('pre-fills the bill a charge rule names, and says so', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(BY_RULE));
      await openAdd(fixture);
      expect(suggestedLine(fixture)).toContain('Pays the Groceries club bill');
      await changePlan(fixture);
      expect(planSelect(fixture)!.value).toContain('b2');
      expect(hint(fixture)).toBe('Suggested: you linked this payee before');
    });

    it('pre-fills a suggested paycheck for money in', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockImplementation((query: { direction: string }) =>
        of(
          query.direction === 'IN'
            ? {
                ...NONE,
                transactionId: null,
                kind: 'INCOME',
                reason: null,
                income: [
                  {
                    incomeSourceId: 'i1',
                    incomeSourceName: 'Acme pay',
                    payDate: '2026-11-11',
                    plannedAmount: '1200.0000',
                    amountMatches: true,
                    suggested: true,
                    suggestedBy: 'NAME_MATCH',
                  },
                ],
              }
            : UNSUGGESTED,
        ),
      );
      await openAdd(fixture);
      expect(planSelect(fixture)!.value).toBe('');
      root(fixture).querySelector<HTMLInputElement>('input[value=in]')!.click();
      await settle(fixture);
      await pause();
      await settle(fixture);
      expect(suggestedLine(fixture)).toContain('Acme pay paycheck · Suggested');
      await changePlan(fixture);
      expect(planSelect(fixture)!.value).toBe('income|i1|2026-11-11');
    });

    it('clears the pre-filled bill when a re-read no longer suggests it, and follows a new one', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      await openAdd(fixture);
      expect(suggestedLine(fixture)).toContain('Groceries club');

      planLinks.formCandidates.mockReturnValue(of(UNSUGGESTED));
      await typeInto(fixture, '#transaction-payee', 'Someone else');
      await pause();
      await settle(fixture);
      expect(suggestedLine(fixture)).toBe('');
      expect(planSelect(fixture)!.value).toBe('');
      expect(hint(fixture)).toBe('Optional. Marks that bill paid with this payment.');

      planLinks.formCandidates.mockReturnValue(
        of({
          ...UNSUGGESTED,
          bills: UNSUGGESTED.bills.map((bill) =>
            bill.billId === 'b1'
              ? { ...bill, suggested: true, suggestedBy: 'RULE_MATCH' as const }
              : bill,
          ),
        }),
      );
      await typeInto(fixture, '#transaction-payee', 'Thames Water');
      await pause();
      await settle(fixture);
      expect(suggestedLine(fixture)).toContain('Pays the Water bill · Suggested');
    });

    it("keeps the person's own choice across a re-read, even Not linked", async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(of(SHOP));
      await openAdd(fixture);
      await changePlan(fixture);
      const select = planSelect(fixture)!;
      select.value = '';
      select.dispatchEvent(new Event('change'));
      await settle(fixture);

      await typeInto(fixture, '#transaction-payee', 'Groceries club');
      await pause();
      await settle(fixture);
      expect(planSelect(fixture)!.value).toBe('');
      expect(hint(fixture)).toBe('Optional. Marks that bill paid with this payment.');

      planSelect(fixture)!.value = planSelect(fixture)!.options[1].value;
      planSelect(fixture)!.dispatchEvent(new Event('change'));
      await settle(fixture);
      await typeInto(fixture, '#transaction-payee', 'Groceries club ltd');
      await pause();
      await settle(fixture);
      expect(planSelect(fixture)!.value).toContain('b1');
      expect(hint(fixture)).toBe('Optional. Marks that bill paid with this payment.');

      await typeInto(fixture, '#transaction-amount', '42.50');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);
      expect(service.create).toHaveBeenCalledWith(
        expect.objectContaining({ planLink: { billId: 'b1', dueDate: '2026-11-10' } }),
      );
    });

    it('holds Save while a pre-filled bill waits on the list being read again', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(of(SHOP));
      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await pause();
      await settle(fixture);
      const save = buttonNamed(root(fixture), /^\s*Save\s*$/);
      expect(save.disabled).toBe(false);

      // A new payee: the pre-filled bill may not be the suggestion any more.
      planLinks.formCandidates.mockReturnValue(of(UNSUGGESTED));
      await typeInto(fixture, '#transaction-payee', 'Someone else');
      expect(save.disabled).toBe(true);
      save.click();
      await settle(fixture);
      expect(service.create).not.toHaveBeenCalled();

      await pause();
      await settle(fixture);
      expect(save.disabled).toBe(false);
      expect(planSelect(fixture)!.value).toBe('');
      save.click();
      await settle(fixture);
      expect(service.create.mock.calls[0][0]).not.toHaveProperty('planLink');
    });

    it('does not ask again when only the note changes', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      await openAdd(fixture);
      const asked = planLinks.formCandidates.mock.calls.length;
      await typeInto(fixture, '#transaction-note', 'for the hall');
      await pause();
      expect(planLinks.formCandidates.mock.calls.length).toBe(asked);
      expect(buttonNamed(root(fixture), /^\s*Save\s*$/).disabled).toBe(false);
    });

    it('does not pre-fill an edit', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      await openEdit(fixture, 'Tesco');
      await pause();
      await settle(fixture);
      expect(planSelect(fixture)!.value).toBe('');
    });

    it('sends no planLink when nothing is chosen, and shows the field disabled when nothing is listed', async () => {
      const fixture = await render();
      service.create.mockReturnValue(of(SHOP));

      await openAdd(fixture);
      // Said rather than hidden, so the field does not come and go as the date moves.
      const select = planSelect(fixture)!;
      expect(select.disabled).toBe(true);
      expect(select.options[0].textContent).toContain('No bills due within a week of this date');
      expect(text(fixture)).toContain('You can also link it later from the transaction.');
      await typeInto(fixture, '#transaction-amount', '42.50');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.create.mock.calls[0][0]).not.toHaveProperty('planLink');
    });

    it('offers "Paycheck" for money in and sends the pay date', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockImplementation((query: { direction: string }) =>
        of(
          query.direction === 'IN'
            ? {
                ...NONE,
                transactionId: null,
                kind: 'INCOME',
                reason: null,
                income: [
                  {
                    incomeSourceId: 'i1',
                    incomeSourceName: 'Acme pay',
                    payDate: '2026-11-11',
                    plannedAmount: '1200.0000',
                    amountMatches: true,
                    suggested: false,
                    suggestedBy: null,
                  },
                ],
              }
            : { ...NONE, transactionId: null },
        ),
      );
      service.create.mockReturnValue(of(SHOP));

      await openAdd(fixture);
      expect(planSelect(fixture)!.disabled).toBe(true);
      root(fixture).querySelector<HTMLInputElement>('input[value=in]')!.click();
      await settle(fixture);
      await pause();
      await settle(fixture);
      expect(root(fixture).querySelector('label[for=transaction-plan]')?.textContent).toContain(
        'Paycheck',
      );
      const select = planSelect(fixture)!;
      select.value = select.options[1].value;
      select.dispatchEvent(new Event('change'));
      await typeInto(fixture, '#transaction-amount', '1200');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.create).toHaveBeenCalledWith(
        expect.objectContaining({ planLink: { incomeSourceId: 'i1', payDate: '2026-11-11' } }),
      );
    });

    it('says no paychecks are near for money in, when none are listed', async () => {
      const fixture = await render();
      await openAdd(fixture);
      root(fixture).querySelector<HTMLInputElement>('input[value=in]')!.click();
      await settle(fixture);
      await pause();
      await settle(fixture);

      const select = planSelect(fixture)!;
      expect(select.disabled).toBe(true);
      expect(select.options[0].textContent).toContain(
        'No paychecks expected within a week of this date',
      );
    });

    it('hides the field on an older server, and asks no more', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(throwError(() => apiError(404, 'request-rejected')));
      await openAdd(fixture);
      expect(planSelect(fixture)).toBeNull();
      expect(planLinks.formCandidates).toHaveBeenCalledTimes(1);

      // Not again on every keystroke: the server has been found not to have the list.
      await typeInto(fixture, '#transaction-payee', 'Tesco');
      await pause();
      expect(planLinks.formCandidates).toHaveBeenCalledTimes(1);
    });

    it('keeps asking after a 404 that is a real error', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(throwError(() => apiError(404, 'not-found')));
      await openAdd(fixture);
      await typeInto(fixture, '#transaction-payee', 'Tesco');
      await pause();
      expect(planLinks.formCandidates.mock.calls.length).toBeGreaterThan(1);
    });

    it('keeps the form open and filled when the link is refused', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(throwError(() => apiError(409, 'conflict')));

      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await pause();
      await settle(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog [role="alert"]')).not.toBeNull();
      expect(root(fixture).querySelector<HTMLInputElement>('#transaction-amount')!.value).toBe(
        '42.50',
      );
      expect(suggestedLine(fixture)).toContain('Groceries club');
    });

    it('sends planLink on an edit', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.update.mockReturnValue(of(SHOP));

      await openEdit(fixture, 'Tesco');
      await pause();
      await settle(fixture);
      const select = planSelect(fixture)!;
      select.value = select.options[1].value;
      select.dispatchEvent(new Event('change'));
      await settle(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.update).toHaveBeenCalledWith(
        't1',
        expect.objectContaining({
          version: 2,
          planLink: expect.objectContaining({ billId: 'b1' }),
        }),
      );
    });

    it('hides the field when the server says the currency is foreign', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(
        of({ ...NONE, transactionId: null, reason: 'FOREIGN_CURRENCY' }),
      );
      await openAdd(fixture);
      expect(planSelect(fixture)).toBeNull();
    });
  });

  describe('"Already recorded?" (#115)', () => {
    const MATCH = {
      id: 't7',
      accountId: 'a1',
      accountName: 'Current',
      date: '2026-11-10',
      amount: '-42.5000',
      currency: 'GBP',
      payeeName: 'Tesco',
      status: 'CLEARED',
      transfer: false,
      daysApart: 1,
    };

    async function fill(fixture: ComponentFixture<TransactionsPage>): Promise<void> {
      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await typeInto(fixture, '#transaction-date', '2026-11-11');
      await typeInto(fixture, '#transaction-payee', 'Tesco');
    }

    it('asks before saving a new transaction that looks recorded, and saves on Save anyway', async () => {
      const fixture = await render();
      service.duplicates.mockReturnValue(
        of({ windowDays: 3, duplicates: [MATCH], truncated: false }),
      );
      service.create.mockReturnValue(of(SHOP));

      await fill(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.duplicates).toHaveBeenCalledWith({
        accountId: 'a1',
        amount: '-42.50',
        date: '2026-11-11',
        payeeName: 'Tesco',
      });
      expect(text(fixture)).toContain('Already recorded?');
      expect(root(fixture).querySelector('app-duplicate-warning')?.textContent).toContain('Tesco');
      expect(service.create).not.toHaveBeenCalled();

      buttonNamed(root(fixture).querySelector('app-duplicate-warning')!, /Save anyway/).click();
      await settle(fixture);

      expect(service.create).toHaveBeenCalledTimes(1);
      expect(text(fixture)).not.toContain('Already recorded?');
    });

    it('goes back to the form untouched on Cancel', async () => {
      const fixture = await render();
      service.duplicates.mockReturnValue(
        of({ windowDays: 3, duplicates: [MATCH], truncated: false }),
      );

      await fill(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('app-duplicate-warning')!, /Cancel/).click();
      await settle(fixture);

      expect(service.create).not.toHaveBeenCalled();
      expect(root(fixture).querySelector('app-duplicate-warning')).toBeNull();
      expect(root(fixture).querySelector<HTMLInputElement>('#transaction-amount')!.value).toBe(
        '42.50',
      );
    });

    it('just saves when nothing matches, when the check fails, or on an older server', async () => {
      const checks = [
        () => of({ windowDays: 3, duplicates: [], truncated: false }),
        () => throwError(() => apiError(500)),
        () => throwError(() => apiError(404, 'request-rejected')),
      ];
      for (const check of checks) {
        TestBed.resetTestingModule();
        const fixture = await render();
        service.duplicates.mockReturnValue(check());
        service.create.mockReturnValue(of(SHOP));

        await fill(fixture);
        buttonNamed(root(fixture), /^\s*Save\s*$/).click();
        await settle(fixture);

        expect(service.create).toHaveBeenCalledTimes(1);
        expect(root(fixture).querySelector('app-duplicate-warning')).toBeNull();
      }
    });

    it('does not ask on an edit', async () => {
      const fixture = await render({ transactions: [SHOP] });
      service.update.mockReturnValue(of(SHOP));

      await openEdit(fixture, 'Tesco');
      await typeInto(fixture, '#transaction-note', 'changed');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.duplicates).not.toHaveBeenCalled();
      expect(service.update).toHaveBeenCalled();
    });
  });
  describe('Splits and tags (#96)', () => {
    const VACATION: Tag = { id: 'g1', name: 'Vacation', transactionCount: 3 };
    const SPLIT_SHOP: Transaction = {
      ...SHOP,
      categoryId: null,
      categoryName: null,
      splits: [
        {
          id: 's1',
          categoryId: 'c3',
          categoryName: 'Groceries',
          categoryParentName: null,
          amount: '-30.0000',
        },
        {
          id: 's2',
          categoryId: 'c4',
          categoryName: 'Household',
          categoryParentName: null,
          amount: '-12.5000',
        },
      ],
      tags: [VACATION],
    };

    async function choose(
      fixture: ComponentFixture<TransactionsPage>,
      selector: string,
      value: string,
    ): Promise<void> {
      const select = root(fixture).querySelector<HTMLSelectElement>(selector)!;
      select.value = value;
      select.dispatchEvent(new Event('change'));
      await settle(fixture);
    }

    it('records a split with every line signed by the direction, and its tags', async () => {
      const fixture = await render();
      service.create.mockReturnValue(of(SPLIT_SHOP));

      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await typeInto(fixture, '#transaction-date', '2026-11-11');
      buttonNamed(root(fixture), /^\s*Split\s*$/).click();
      await settle(fixture);
      await typeInto(fixture, '#split-amount-0', '30');
      await typeInto(fixture, '#split-amount-1', '12.50');
      await typeInto(fixture, '#transaction-tags', 'Vacation,');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      const body = service.create.mock.lastCall?.[0];
      expect(body).toEqual(
        expect.objectContaining({
          amount: '-42.50',
          splits: [{ amount: '-30' }, { amount: '-12.50' }],
          tags: ['Vacation'],
        }),
      );
      expect(body).not.toHaveProperty('categoryId');
      // A name the household has no tag for has just become one, so the list is read again.
      expect(tagsService.listOrNone).toHaveBeenCalledTimes(2);
    });

    it('does not read the tags again when every name saved is one the household has', async () => {
      const fixture = await render({ tags: [VACATION] });
      service.create.mockReturnValue(of(SHOP));

      await openAdd(fixture);
      await typeInto(fixture, '#transaction-amount', '42.50');
      await typeInto(fixture, '#transaction-date', '2026-11-11');
      await typeInto(fixture, '#transaction-tags', 'vacation,');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.create).toHaveBeenCalledTimes(1);
      expect(tagsService.listOrNone).toHaveBeenCalledTimes(1);
    });

    it('keeps the form open and says why when the lines do not add up on the server', async () => {
      const fixture = await render({ transactions: [SPLIT_SHOP] });
      service.update.mockReturnValue(
        throwError(() => apiError(422, 'split-sum-mismatch', { remainder: '-0.0100' })),
      );

      await openEdit(fixture, 'Tesco');
      await typeInto(fixture, '#transaction-note', 'changed');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')).not.toBeNull();
      expect(text(fixture)).toContain("The lines don't add up to the amount.");
    });

    it("unsplits with Don't split: null lines and the category, in one patch", async () => {
      const fixture = await render({ transactions: [SPLIT_SHOP] });
      service.update.mockReturnValue(of(SHOP));

      await openEdit(fixture, 'Tesco');
      buttonNamed(root(fixture), /Don't split/).click();
      await settle(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(service.update).toHaveBeenCalledWith(
        't1',
        expect.objectContaining({ version: 2, splits: null, categoryId: 'c3' }),
      );
    });

    it('offers a Tag filter only when the household has tags, and sends tagId', async () => {
      const none = await render();
      expect(root(none).querySelector('#filter-tag')).toBeNull();

      TestBed.resetTestingModule();
      const fixture = await render({ tags: [VACATION] });
      await choose(fixture, '#filter-tag', 'g1');

      expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ tagId: 'g1', page: 0 }));
    });

    it('says the tag’s total across every page, or that it mixes currencies', async () => {
      const fixture = await render({
        tags: [VACATION],
        query: { tagId: 'g1' },
        ledgerOverrides: { tagTotal: '-1234.5600', tagTotalCurrency: 'GBP' },
      });

      expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ tagId: 'g1' }));
      expect(root(fixture).querySelector<HTMLSelectElement>('#filter-tag')!.value).toBe('g1');
      expect(text(fixture)).toContain('Tagged Vacation, all pages:');
      expect(text(fixture)).toContain('£1,234.56');

      TestBed.resetTestingModule();
      const mixed = await render({
        tags: [VACATION],
        query: { tagId: 'g1' },
        ledgerOverrides: { tagTotal: null, tagTotalCurrency: null },
      });
      expect(text(mixed)).toContain('No tag total — these mix currencies.');
    });

    it('clears the tag with the other filters', async () => {
      const fixture = await render({ tags: [VACATION], query: { tagId: 'g1' } });
      service.list.mockClear();

      buttonNamed(root(fixture), /Clear filters/).click();
      await settle(fixture);

      expect(service.list.mock.calls.length).toBeGreaterThan(0);
      expect(service.list.mock.calls.every(([query]) => query.tagId === undefined)).toBe(true);
      expect(text(fixture)).not.toContain('Tagged Vacation');
    });

    it('still works when the tag list cannot be read', async () => {
      const fixture = await render();
      // The service answers none for a failure, or a server older than tags (TagsService spec).
      tagsService.listOrNone.mockReturnValue(of([]));
      await fixture.componentInstance['load']();
      await settle(fixture);

      expect(root(fixture).querySelector('#filter-tag')).toBeNull();
      expect(text(fixture)).toContain('Tesco');
    });

    it('shows a viewer split rows and tags, and no write action on them', async () => {
      const fixture = await render({
        role: 'VIEWER',
        transactions: [SPLIT_SHOP],
        tags: [VACATION],
      });

      expect(rowNamed(fixture, 'Tesco').textContent).toContain('Split: Groceries, Household');
      expect(rowNamed(fixture, 'Tesco').textContent).toContain('Vacation');
      expect(root(fixture).querySelector('#filter-tag')).not.toBeNull();
      const panel = await openRow(fixture, 'Tesco');
      expect(() => buttonNamed(panel, /Split, tags or a note/)).toThrow();
      expect(panel.textContent).toContain('2 parts · 1 tag');
    });
  });
  describe('day totals, source chips and payee chips (0.9.0)', () => {
    const dayTotal = (fixture: ComponentFixture<TransactionsPage>, date: string) =>
      root(fixture).querySelector<HTMLElement>(`section[aria-labelledby="day-${date}"] .day-total`);

    it("draws the server's total on each day header, signed as a row is", async () => {
      const fixture = await render({
        ledgerOverrides: {
          dayTotals: [
            { date: '2026-11-12', total: '-9.9900', currency: 'GBP' },
            { date: '2026-11-11', total: '120.0000', currency: 'GBP' },
          ],
        },
      });

      expect(dayTotal(fixture, '2026-11-12')?.textContent).toContain('-£9.99');
      expect(dayTotal(fixture, '2026-11-11')?.textContent).toContain('+£120.00');
      // Read with its words: a figure after a heading is otherwise only a number.
      expect(dayTotal(fixture, '2026-11-11')?.textContent).toContain('Total for the day');
    });

    it('draws no total for a mixed-currency day, nor for a day the server says nothing of', async () => {
      const fixture = await render({
        ledgerOverrides: {
          dayTotals: [{ date: '2026-11-12', total: null, currency: null }],
        },
      });

      expect(dayTotal(fixture, '2026-11-12')).toBeNull();
      expect(dayTotal(fixture, '2026-11-11')).toBeNull();
    });

    it('draws no total and no source chips on an older server with no dayTotals', async () => {
      const fixture = await render();

      expect(root(fixture).querySelector('.day-total')).toBeNull();
      expect(() => buttonNamed(root(fixture), 'From your bank')).toThrow();
      expect(() => buttonNamed(root(fixture), 'Typed by hand')).toThrow();
    });

    it('asks for source=BANK, then HAND instead, and neither once cleared', async () => {
      const fixture = await render({ ledgerOverrides: { dayTotals: [] } });
      const bank = () => buttonNamed(root(fixture), 'From your bank');
      const hand = () => buttonNamed(root(fixture), 'Typed by hand');
      expect(bank().getAttribute('aria-pressed')).toBe('false');

      service.list.mockClear();
      bank().click();
      await settle(fixture);
      expect(service.list).toHaveBeenCalledWith(
        expect.objectContaining({ source: 'BANK', page: 0 }),
      );
      expect(bank().getAttribute('aria-pressed')).toBe('true');

      service.list.mockClear();
      hand().click();
      await settle(fixture);
      expect(service.list).toHaveBeenCalledWith(
        expect.objectContaining({ source: 'HAND', page: 0 }),
      );
      expect(bank().getAttribute('aria-pressed')).toBe('false');
      expect(hand().getAttribute('aria-pressed')).toBe('true');

      service.list.mockClear();
      buttonNamed(root(fixture), 'Clear filters').click();
      await settle(fixture);
      const ledgerReads = service.list.mock.calls
        .map(([query]) => query as LedgerQuery)
        .filter((query) => !query.uncategorised);
      expect(ledgerReads.length).toBeGreaterThan(0);
      for (const query of ledgerReads) {
        expect(query.source).toBeUndefined();
      }
      expect(hand().getAttribute('aria-pressed')).toBe('false');
    });

    it('turns a source chip off when it is pressed again', async () => {
      const fixture = await render({ ledgerOverrides: { dayTotals: [] } });
      buttonNamed(root(fixture), 'From your bank').click();
      await settle(fixture);
      service.list.mockClear();

      buttonNamed(root(fixture), 'From your bank').click();
      await settle(fixture);

      expect(service.list.mock.calls[0][0].source).toBeUndefined();
    });

    it('opens on the chip a ?source= link names', async () => {
      const fixture = await render({
        query: { source: 'HAND' },
        ledgerOverrides: { dayTotals: [] },
      });

      expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ source: 'HAND' }));
      expect(buttonNamed(root(fixture), 'Typed by hand').getAttribute('aria-pressed')).toBe('true');
    });

    describe("What was it? from the payee's earlier categories", () => {
      const category = (id: string, name: string): Category => ({ ...GROCERIES, id, name });
      const CATEGORIES = [
        GROCERIES,
        category('c4', 'Household'),
        category('c5', 'Eating out'),
        category('c6', 'Gifts'),
      ];
      const earlier = (id: string, categoryId: string | null): Transaction => ({
        ...SHOP,
        id,
        categoryId,
      });
      // Newest first, as the server sends them: the row itself, its current category, a split.
      const HISTORY = [
        SHOP,
        earlier('h1', 'c3'),
        earlier('h2', 'c4'),
        earlier('h3', null),
        earlier('h4', 'c4'),
        earlier('h5', 'c5'),
        earlier('h6', 'c6'),
      ];
      const picks = (panel: HTMLElement) =>
        Array.from(panel.querySelectorAll<HTMLButtonElement>('.pick-chip')).map((button) =>
          (button.textContent ?? '').trim(),
        );

      it('offers the newest two, not the current one, then Other…', async () => {
        const fixture = await render({ categories: CATEGORIES, payeeHistory: HISTORY });

        const panel = await openRow(fixture, 'Tesco');

        expect(service.payeeHistory).toHaveBeenCalledWith('p1');
        expect(picks(panel)).toEqual(['Household', 'Eating out', 'Other…']);
      });

      it('asks nothing and offers only Other… for a row with no payee', async () => {
        const fixture = await render({ categories: CATEGORIES, payeeHistory: HISTORY });

        const panel = await openRow(fixture, 'No payee');

        expect(service.payeeHistory).not.toHaveBeenCalled();
        expect(picks(panel)).toEqual([]);
        expect(buttonNamed(panel, /What was it\?/).textContent).toContain('Other…');
      });

      it('offers a viewer no chips and asks nothing', async () => {
        const fixture = await render({
          role: 'VIEWER',
          categories: CATEGORIES,
          payeeHistory: HISTORY,
        });

        const panel = await openRow(fixture, 'Tesco');

        expect(service.payeeHistory).not.toHaveBeenCalled();
        expect(panel.querySelectorAll('button.pick-chip, button.panel-row')).toHaveLength(0);
        expect(panel.textContent).toContain('Groceries');
      });

      it("files the row with the edit form's own write: the version and the category only", async () => {
        const SYNCED: Transaction = { ...SHOP, synced: true };
        const fixture = await render({
          transactions: [SYNCED],
          categories: CATEGORIES,
          payeeHistory: HISTORY,
        });
        service.update.mockReturnValue(of({ ...SYNCED, categoryId: 'c4', version: 3 }));

        buttonNamed(await openRow(fixture, 'Tesco'), 'Household').click();
        await settle(fixture);

        // A synced row's amount, date and account stay the bank's: nothing else is sent.
        expect(service.update).toHaveBeenCalledWith('t1', { version: 2, categoryId: 'c4' });
        expect(text(fixture)).toContain('Transaction saved.');
      });

      it('offers only Other… when the history cannot be read', async () => {
        const fixture = await render({ categories: CATEGORIES });

        const panel = await openRow(fixture, 'Tesco');

        expect(picks(panel)).toEqual([]);
        expect(buttonNamed(panel, /What was it\?/)).toBeTruthy();
      });
    });
  });

  describe('new rows from the bank (#184, rule 33d)', () => {
    const FRESH: Transaction = {
      ...SHOP,
      id: 't5',
      payeeName: 'Late Diner',
      synced: true,
      newFromBank: true,
      createdAt: '2026-11-12T08:00:00.123456Z',
    };
    const FRESHER: Transaction = {
      ...FRESH,
      id: 't6',
      payeeName: 'Later Cafe',
      createdAt: '2026-11-12T09:30:00Z',
    };
    // Synced, but seen before, or adopted by Same one: the server says not New.
    const OLD_SYNCED: Transaction = { ...SHOP, id: 't7', payeeName: 'Seen Shop', synced: true };

    const seenRequests = () =>
      TestBed.inject(HttpTestingController).match((r) => r.url === '/api/bank-rows/seen');
    const rowOf = (fixture: ComponentFixture<TransactionsPage>, payee: string) =>
      Array.from(root(fixture).querySelectorAll<HTMLButtonElement>('button.tl-row')).find((row) =>
        row.textContent?.includes(payee),
      );
    const chipOn = (fixture: ComponentFixture<TransactionsPage>, payee: string) =>
      rowOf(fixture, payee)?.querySelector('[data-testid="new-from-bank"]') ?? null;
    // The ledger's own reads, not the uncategorised count read beside them.
    const lastLedgerQuery = () =>
      service.list.mock.calls
        .map(([query]) => query)
        .filter((query) => !query.uncategorised)
        .at(-1);

    it('marks only the rows the server flags New, with words a screen reader reads', async () => {
      const fixture = await render({ transactions: [FRESH, OLD_SYNCED, SHOP] });
      expect(chipOn(fixture, 'Late Diner')?.textContent?.trim()).toBe('New');
      // The row's name says it in words; the marker itself is hidden from a screen reader.
      expect(rowOf(fixture, 'Late Diner')?.getAttribute('aria-label')).toContain(
        'New from your bank',
      );
      expect(chipOn(fixture, 'Seen Shop')).toBeNull();
      expect(chipOn(fixture, 'Tesco')).toBeNull();
    });

    it('says once that the newest New row was seen, and ignores a failure', async () => {
      const fixture = await render({ transactions: [FRESH, FRESHER, OLD_SYNCED] });
      await settle(fixture);
      const sent = seenRequests();
      expect(sent).toHaveLength(1);
      expect(sent[0].request.method).toBe('PUT');
      expect(sent[0].request.body).toEqual({ through: '2026-11-12T09:30:00Z' });
      sent[0].flush({ code: 'boom' }, { status: 500, statusText: 'Server Error' });
      await settle(fixture);
      expect(text(fixture)).toContain('Later Cafe');
      expect(chipOn(fixture, 'Later Cafe')).not.toBeNull();
    });

    it('a viewer marks their own place too', async () => {
      const fixture = await render({ role: 'VIEWER', transactions: [FRESH] });
      await settle(fixture);
      expect(seenRequests().map((r) => r.request.body)).toEqual([
        { through: '2026-11-12T08:00:00.123456Z' },
      ]);
    });

    it('sends nothing when no row is New', async () => {
      const fixture = await render({ transactions: [OLD_SYNCED, SHOP] });
      await settle(fixture);
      expect(seenRequests()).toHaveLength(0);
    });

    const LINKED: Account = {
      ...CURRENT,
      bank: { openQuestions: 0, lastSyncedAt: '2026-11-12T09:00:00Z', checkFailing: false },
    };
    const filterButton = (fixture: ComponentFixture<TransactionsPage>) =>
      root(fixture).querySelector<HTMLButtonElement>('[data-testid="new-from-bank-filter"]');

    it('opens filtered from ?newFromBank=1, with the account picked in its list', async () => {
      const fixture = await render({
        accounts: [LINKED, CITI],
        transactions: [FRESH],
        query: { accountId: 'a1', newFromBank: '1' },
      });
      expect(service.list).toHaveBeenCalledWith(
        expect.objectContaining({ accountId: 'a1', newFromBank: true }),
      );
      const select = root(fixture).querySelector<HTMLSelectElement>('#filter-account');
      expect(select?.selectedOptions[0]?.textContent?.trim()).toBe('Current');
      const button = filterButton(fixture);
      expect(button?.textContent).toContain('New from your bank');
      expect(button?.getAttribute('aria-pressed')).toBe('true');
      await settle(fixture);
      seenRequests();

      // The re-read no longer flags it (the mark moved): its marker stays for this visit.
      service.list.mockReturnValue(of(ledger([{ ...FRESH, newFromBank: undefined }, SHOP])));
      button!.click();
      await settle(fixture);
      expect(lastLedgerQuery()?.newFromBank).toBeUndefined();
      expect(lastLedgerQuery()?.accountId).toBe('a1');
      // Still offered, now off, so it can be turned back on (as on the phone).
      expect(filterButton(fixture)?.getAttribute('aria-pressed')).toBe('false');
      expect(chipOn(fixture, 'Late Diner')).not.toBeNull();
      // Already said seen: not again.
      expect(seenRequests()).toHaveLength(0);

      filterButton(fixture)!.click();
      await settle(fixture);
      expect(lastLedgerQuery()?.newFromBank).toBe(true);
    });

    const syncLine = (fixture: ComponentFixture<TransactionsPage>) =>
      root(fixture).querySelector<HTMLElement>('[data-testid="sync-line"]');

    it('says when the banks were last synced, and which, only once one is linked', async () => {
      const plain = await render({ accounts: [CURRENT, CITI] });
      expect(syncLine(plain)).toBeNull();
      TestBed.resetTestingModule();

      const linked = await render({
        accounts: [{ ...LINKED, bank: { ...LINKED.bank!, bankName: 'Riverbank' } }, CITI],
      });
      const line = syncLine(linked);
      expect(line?.textContent).toContain('Riverbank');
      expect(line?.textContent).toMatch(/^\s*Synced /);
      expect(line?.classList.contains('sync-stale')).toBe(false);
      expect(line?.querySelector('a')).toBeNull();
    });

    it('says which bank is behind, with the way to Bank connections', async () => {
      const fixture = await render({
        accounts: [
          { ...LINKED, bank: { ...LINKED.bank!, bankName: 'Riverbank', checkFailing: true } },
          CITI,
        ],
      });
      const line = syncLine(fixture);
      expect(line?.textContent).toContain("Couldn't reach Riverbank since");
      expect(line?.classList.contains('sync-stale')).toBe(true);
      expect(line?.querySelector('a')?.getAttribute('href')).toBe('/bank-connections');
    });

    it('is offered once an account is linked, and not before', async () => {
      const plain = await render({ accounts: [CURRENT, CITI] });
      expect(filterButton(plain)).toBeNull();
      TestBed.resetTestingModule();

      const linked = await render({ accounts: [LINKED, CITI] });
      expect(filterButton(linked)?.getAttribute('aria-pressed')).toBe('false');
    });

    it('clears with the other filters', async () => {
      const fixture = await render({ accounts: [LINKED], query: { newFromBank: '1' } });
      buttonNamed(root(fixture), /Clear filters/).click();
      await settle(fixture);
      expect(service.list.mock.lastCall?.[0].newFromBank).toBeUndefined();
    });
  });
});
