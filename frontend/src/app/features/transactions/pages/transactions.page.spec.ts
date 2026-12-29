import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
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
import { Ledger, Transaction } from '../data/transaction.models';
import { PlanCandidates } from '../data/plan-link.models';
import { PlanLinkService } from '../data/plan-link.service';
import { TransactionsService } from '../data/transactions.service';
import { TransactionsPage } from './transactions.page';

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
  let auth: FakeAuth;
  const service = {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    suggestPayees: vi.fn(),
    duplicates: vi.fn(),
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
    service.suggestPayees.mockReturnValue(of([]));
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
      of({ content: [GROCERIES], page: 0, size: 200, totalElements: 1, totalPages: 1 }),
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
                useValue: { snapshot: { queryParamMap: convertToParamMap(options.query) } },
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

  const AMEX: Account = {
    ...CURRENT,
    id: 'c1',
    name: 'Amex',
    type: 'CREDIT_CARD',
    balance: '-300.0000',
  };

  it('offers Pay a card to an owner when the household has an open card', async () => {
    const fixture = await render({ accounts: [CURRENT, AMEX] });
    expect(buttonNamed(root(fixture), 'Pay a card')).toBeTruthy();
  });

  it('offers no Pay a card without a card, or with only an archived one', async () => {
    const without = await render();
    expect(() => buttonNamed(root(without), 'Pay a card')).toThrow();
  });

  it('offers no Pay a card for an archived card alone', async () => {
    const archived = await render({ accounts: [CURRENT, { ...AMEX, archived: true }] });
    expect(() => buttonNamed(root(archived), 'Pay a card')).toThrow();
  });

  it('gives a viewer no Pay a card, with a card in the household', async () => {
    const fixture = await render({ role: 'VIEWER', accounts: [CURRENT, AMEX] });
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

    // The thing a person is meant to act on, not an absence to skim past.
    expect(root(fixture).querySelector('.needs-category')?.textContent).toContain(
      'Needs a category',
    );
  });

  it('shows the page total the server sent and never computes one', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('£52.49');
  });

  it('says a page mixes currencies instead of converting (ADR-0022)', async () => {
    const fixture = await render({
      ledgerOverrides: { pageTotal: null, pageTotalCurrency: null },
    });

    expect(text(fixture)).toContain('mixes currencies');
  });

  it('asks the server for only uncategorised transactions when that filter is pressed', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), /Needs a category/).click();
    await settle(fixture);

    expect(service.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ uncategorised: true, page: 0 }),
    );
  });

  it('opens on the "needs a category" queue when the link that brought it asked for it', async () => {
    // Insights' "Give them a category" is /transactions?filter=uncategorised.
    const fixture = await render({ query: { filter: 'uncategorised' } });

    expect(service.list).toHaveBeenCalledWith(expect.objectContaining({ uncategorised: true }));
    expect(buttonNamed(root(fixture), /Needs a category/).getAttribute('aria-pressed')).toBe(
      'true',
    );
  });

  it('clears a chosen category when "needs a category" is pressed, since both is a contradiction', async () => {
    const fixture = await render();
    const select = root(fixture).querySelector<HTMLSelectElement>('#filter-category')!;

    select.value = 'c3';
    select.dispatchEvent(new Event('change'));
    await settle(fixture);
    expect(service.list).toHaveBeenLastCalledWith(expect.objectContaining({ categoryId: 'c3' }));

    buttonNamed(root(fixture), /Needs a category/).click();
    await settle(fixture);

    const query = service.list.mock.lastCall?.[0];
    expect(query.uncategorised).toBe(true);
    expect(query.categoryId).toBeUndefined();
  });

  it('goes back to the first page whenever a filter changes', async () => {
    const fixture = await render({ ledgerOverrides: { totalPages: 3, totalElements: 120 } });

    buttonNamed(root(fixture), /Next/).click();
    await settle(fixture);
    expect(service.list).toHaveBeenLastCalledWith(expect.objectContaining({ page: 1 }));

    const search = root(fixture).querySelector<HTMLInputElement>('#filter-search')!;
    search.value = 'lidl';
    search.dispatchEvent(new Event('change'));
    await settle(fixture);

    // Page 3 of a different query is not a page at all.
    expect(service.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ search: 'lidl', page: 0 }),
    );
  });

  it('does not offer an archived account for a new transaction', async () => {
    const fixture = await render({ accounts: [CURRENT, RETIRED] });

    buttonNamed(root(fixture), /Record a transaction/).click();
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

  it('offers a viewer no write buttons', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).not.toContain('Record a transaction');
    expect(root(fixture).querySelectorAll('.row-actions').length).toBe(0);
  });

  describe('Mark cleared', () => {
    const PENDING: Transaction = { ...SHOP, id: 't3', status: 'PENDING', version: 5 };
    const markCleared = (fixture: ComponentFixture<TransactionsPage>): HTMLButtonElement =>
      buttonNamed(root(fixture), /Mark cleared/);

    it('is offered on a pending row only, and sends just the status and version', async () => {
      const fixture = await render({ transactions: [SHOP, PENDING] });
      service.update.mockReturnValue(of({ ...PENDING, status: 'CLEARED', version: 6 }));

      expect(
        Array.from(root(fixture).querySelectorAll('button')).filter((b) =>
          /Mark cleared/.test(b.textContent ?? ''),
        ).length,
      ).toBe(1);

      markCleared(fixture).click();
      await settle(fixture);

      expect(service.update).toHaveBeenCalledWith('t3', { version: 5, status: 'CLEARED' });
      expect(text(fixture)).toContain('Marked as cleared.');
    });

    it('is not offered to a viewer', async () => {
      const fixture = await render({ role: 'VIEWER', transactions: [PENDING] });

      expect(text(fixture)).not.toContain('Mark cleared');
    });

    it('says why and reloads the ledger when the version was stale', async () => {
      const fixture = await render({ transactions: [PENDING] });
      service.update.mockReturnValue(throwError(() => apiError(409, 'stale-version')));
      const loads = service.list.mock.calls.length;

      markCleared(fixture).click();
      await settle(fixture);

      expect(service.list.mock.calls.length).toBeGreaterThan(loads);
      expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
    });
  });

  it('keeps the list and explains itself when a delete is refused', async () => {
    const fixture = await render();
    service.remove.mockReturnValue(throwError(() => apiError(409, 'conflict')));

    buttonNamed(root(fixture), /Delete/).click();
    await settle(fixture);
    // The confirmation's own button, found by role in the dialog rather than by its label: the
    // row's button and the dialog's both say "Delete".
    root(fixture).querySelector<HTMLButtonElement>('dialog .btn-danger')!.click();
    await settle(fixture);

    // A refused write must not empty a screen full of money.
    expect(text(fixture)).toContain('Tesco');
  });

  it('says which envelope has no copy in the month a date was moved to, and keeps the old date', async () => {
    const fixture = await render({ transactions: [SHOP] });
    service.update.mockReturnValue(
      throwError(() =>
        apiError(409, 'envelope-missing-in-month', { envelope: 'Groceries', period: '2026-10' }),
      ),
    );

    buttonNamed(root(fixture), /Edit/).click();
    await settle(fixture);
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
    expect(text(empty)).toContain('Nothing recorded yet');

    const search = root(empty).querySelector<HTMLInputElement>('#filter-search')!;
    search.value = 'nothing like this';
    search.dispatchEvent(new Event('change'));
    await settle(empty);

    expect(text(empty)).toContain('Nothing matches');
  });

  it('records a transaction with the sign taken from the direction, not from typing', async () => {
    const fixture = await render();
    service.create.mockReturnValue(of(SHOP));

    buttonNamed(root(fixture), /Record a transaction/).click();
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
    buttonNamed(root(fixture), /Record a transaction/).click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')).not.toBeNull();

    // The native event is `close` and the directive emits `dismissed`; the template listened for
    // `closed`, which nothing emits — so pressing Escape left the page holding a dialog it
    // believed was open, and the next Record a transaction opened nothing.
    root(fixture).querySelector('dialog')!.dispatchEvent(new Event('close'));
    await settle(fixture);

    expect(root(fixture).querySelector('dialog')).toBeNull();
  });
  describe('Linking a recorded transaction to a bill or paycheck (#112)', () => {
    it('names the paycheck a deposit counts as', async () => {
      const paid: Transaction = {
        ...SHOP,
        amount: '1200.0000',
        income: { incomeSourceId: 'i1', name: 'Acme pay', payDate: '2026-11-11' },
      };
      const fixture = await render({ transactions: [paid] });
      planLinks.candidates.mockReturnValue(of({ ...NONE, reason: 'ALREADY_PLANNED' }));

      buttonNamed(root(fixture), /See paycheck link/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('Counted as the Acme pay paycheck');
      expect(text(fixture)).toContain('Paycheck: Acme pay');
    });

    it('asks "Is this a paycheck you expected?" for money in, from the row, and links it without a rule', async () => {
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

      buttonNamed(root(fixture), /Link to a paycheck/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('Is this a paycheck you expected?');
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

      buttonNamed(root(fixture), /Link to a paycheck/).click();
      await settle(fixture);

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

      buttonNamed(root(fixture), /Link to a paycheck/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('Is this a paycheck you expected?');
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

      buttonNamed(root(fixture), /See bill link/).click();
      await settle(fixture);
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

      buttonNamed(root(fixture), /See bill link/).click();
      await settle(fixture);
      buttonNamed(root(fixture), /Unlink/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('Un-pay the bill on Budget');
    });

    it('offers a viewer no link controls and never asks', async () => {
      const fixture = await render({ role: 'VIEWER' });

      expect(text(fixture)).not.toContain('Link to a bill');
      expect(planLinks.candidates).not.toHaveBeenCalled();
    });

    it('links a bill from the row, with the remember choice, and says why when refused', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.candidates.mockReturnValue(of({ ...BILLS, transactionId: 't1' }));
      planLinks.attach.mockReturnValueOnce(
        throwError(() => apiError(409, 'transaction-already-planned')),
      );

      buttonNamed(root(fixture), /Link to a bill/).click();
      await settle(fixture);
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

    it('offers each bill on its nearest date, ticks the loan, and says the amount differs (the Tesla loan, 0.8.2)', async () => {
      const loanDate = (dueDate: string, overdue = false) => ({
        billId: 'tesla',
        billName: 'Tesla Loan',
        dueDate,
        expectedAmount: '441.9000',
        tolerance: null,
        overdue,
        amountMatches: false,
        suggested: false,
        suggestedBy: null,
        debtId: 'd1',
        debtName: 'Tesla Loan',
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

      buttonNamed(root(fixture), /Link to a bill/).click();
      await settle(fixture);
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
        billId: 'tesla',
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
              billId: 'tesla',
              billName: 'Tesla Loan',
              dueDate: '2027-01-07',
              debtId: 'd1',
              debtName: 'Tesla Loan',
              debtPrompt: true,
              existingPayment: { amount: '886.7900', date: '2026-12-25' },
            },
          ],
        }),
      );
      planLinks.attach.mockReturnValue(of({ debtPaymentRecorded: true, debtPaymentSkipped: null }));

      buttonNamed(root(fixture), /Link to a bill/).click();
      await settle(fixture);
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
        billId: 'tesla',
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

      buttonNamed(root(fixture), /Link to a bill/).click();
      await settle(fixture);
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
    buttonNamed(root(fixture), /Record a transaction/).click();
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
      expect(planSelect(fixture)!.value).toContain('b2');
      expect(hint(fixture)).toBe('Suggested: the name matches');
      expect(text(fixture)).not.toContain('Looks like');
      // A bill chosen rules out an envelope.
      expect(root(fixture).querySelector('#transaction-envelope')).toBeNull();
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
    });

    it('pre-fills the bill a charge rule names, and says so', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(BY_RULE));
      await openAdd(fixture);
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
      expect(planSelect(fixture)!.value).toBe('income|i1|2026-11-11');
    });

    it('clears the pre-filled bill when a re-read no longer suggests it, and follows a new one', async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      await openAdd(fixture);
      expect(planSelect(fixture)!.value).toContain('b2');

      planLinks.formCandidates.mockReturnValue(of(UNSUGGESTED));
      await typeInto(fixture, '#transaction-payee', 'Someone else');
      await pause();
      await settle(fixture);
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
      expect(planSelect(fixture)!.value).toContain('b1');
    });

    it("keeps the person's own choice across a re-read, even Not linked", async () => {
      const fixture = await render();
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.create.mockReturnValue(of(SHOP));
      await openAdd(fixture);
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
      buttonNamed(root(fixture), /Edit/).click();
      await settle(fixture);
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
      expect(planSelect(fixture)!.value).toContain('b2');
    });

    it('sends planLink on an edit', async () => {
      const fixture = await render({ transactions: [SHOP] });
      planLinks.formCandidates.mockReturnValue(of(FORM_BILLS));
      service.update.mockReturnValue(of(SHOP));

      buttonNamed(root(fixture), /Edit/).click();
      await settle(fixture);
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

      buttonNamed(root(fixture), /Edit/).click();
      await settle(fixture);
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

      buttonNamed(root(fixture), /Edit/).click();
      await settle(fixture);
      await typeInto(fixture, '#transaction-note', 'changed');
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')).not.toBeNull();
      expect(text(fixture)).toContain("The lines don't add up to the amount.");
    });

    it("unsplits with Don't split: null lines and the category, in one patch", async () => {
      const fixture = await render({ transactions: [SPLIT_SHOP] });
      service.update.mockReturnValue(of(SHOP));

      buttonNamed(root(fixture), /Edit/).click();
      await settle(fixture);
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

      expect(service.list).toHaveBeenLastCalledWith(
        expect.objectContaining({ tagId: 'g1', page: 0 }),
      );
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

      buttonNamed(root(fixture), /Clear filters/).click();
      await settle(fixture);

      expect(service.list.mock.lastCall?.[0].tagId).toBeUndefined();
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

      expect(text(fixture)).toContain('Groceries, Household');
      expect(text(fixture)).toContain('Vacation');
      expect(root(fixture).querySelector('#filter-tag')).not.toBeNull();
      expect(() => buttonNamed(root(fixture), /Edit/)).toThrow();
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
    const chipOn = (fixture: ComponentFixture<TransactionsPage>, payee: string) =>
      Array.from(root(fixture).querySelectorAll('li.ledger-row'))
        .find((row) => row.textContent?.includes(payee))
        ?.querySelector('[data-testid="new-from-bank"]') ?? null;

    it('marks only the rows the server flags New, with words a screen reader reads', async () => {
      const fixture = await render({ transactions: [FRESH, OLD_SYNCED, SHOP] });
      expect(chipOn(fixture, 'Late Diner')?.textContent).toContain('New from your bank');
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
        accounts: [LINKED, AMEX],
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
      expect(service.list.mock.lastCall?.[0].newFromBank).toBeUndefined();
      expect(service.list.mock.lastCall?.[0].accountId).toBe('a1');
      // Still offered, now off, so it can be turned back on (as on the phone).
      expect(filterButton(fixture)?.getAttribute('aria-pressed')).toBe('false');
      expect(chipOn(fixture, 'Late Diner')).not.toBeNull();
      // Already said seen: not again.
      expect(seenRequests()).toHaveLength(0);

      filterButton(fixture)!.click();
      await settle(fixture);
      expect(service.list.mock.lastCall?.[0].newFromBank).toBe(true);
    });

    it('is offered once an account is linked, and not before', async () => {
      const plain = await render({ accounts: [CURRENT, AMEX] });
      expect(filterButton(plain)).toBeNull();
      TestBed.resetTestingModule();

      const linked = await render({ accounts: [LINKED, AMEX] });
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
