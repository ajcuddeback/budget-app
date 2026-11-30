import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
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
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { CategoriesService } from '../../categories/data/categories.service';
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

  async function render(
    options: { role?: HouseholdRole; envelopes?: readonly Envelope[] } = {},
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

    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: EnvelopesService, useValue: service },
        { provide: CategoriesService, useValue: categoriesService },
        { provide: AccountsService, useValue: accountsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(EnvelopesPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<EnvelopesPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const root = (fixture: ComponentFixture<EnvelopesPage>): HTMLElement => fixture.nativeElement;

  it('leads with what is left, not with what was spent', async () => {
    const fixture = await render();

    const headline = root(fixture).querySelector('.envelope-remaining');
    expect(headline?.textContent).toContain('£208.85');
    expect(headline?.textContent).toContain('left');
  });

  it('shows an overspent envelope as negative rather than clamping it to zero', async () => {
    const fixture = await render({ envelopes: [OVERSPENT] });

    // "You are £11.20 over" is the information. Clamping would hide exactly what somebody needs.
    const headline = root(fixture).querySelector('.envelope-remaining');
    expect(headline?.textContent).toContain('-£11.20');
    expect(headline?.textContent).toContain('over');
    expect(headline?.classList.contains('overspent')).toBe(true);
  });

  it('fills the meter but never past full, and marks it overspent', async () => {
    const fixture = await render({ envelopes: [OVERSPENT] });

    const fill = root(fixture).querySelector<HTMLElement>('.meter-fill');
    expect(fill?.style.width).toBe('100%');
    expect(root(fixture).querySelector('.meter')?.classList.contains('overspent')).toBe(true);
  });

  it('totals the period, which is safe because one household has one currency', async () => {
    const fixture = await render();

    const totals = root(fixture).querySelector('.totals');
    expect(totals?.textContent).toContain('£430.00');
    expect(totals?.textContent).toContain('£232.35');
    expect(totals?.textContent).toContain('£197.65');
  });

  it('moves between months and asks the server for the one it moved to', async () => {
    const fixture = await render();
    const asked = service.list.mock.lastCall?.[0] as string;

    buttonNamed(root(fixture), /Previous month/).click();
    await settle(fixture);

    const now = service.list.mock.lastCall?.[0] as string;
    expect(now).not.toBe(asked);
    expect(now).toMatch(/^\d{4}-\d{2}$/);
  });

  it('opens the log and says where every row came from', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });

    buttonNamed(root(fixture), /Show 2 entries/).click();
    await settle(fixture);

    const log = root(fixture).querySelector('.log');
    expect(log?.textContent).toContain('£86.40');
    // A figure typed and one taken from a transaction are different kinds of claim.
    expect(log?.textContent).toContain('Typed');
    expect(log?.textContent).toContain('From a transaction');
  });

  it('adds an envelope to this month amount first, repeating unless told not to', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.create.mockReturnValue(of(GROCERIES));

    buttonNamed(root(fixture), 'Add envelope to this month').click();
    await settle(fixture);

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

  it('says a repeat repeats, and stops it from the month chosen', async () => {
    const repeating = { ...GROCERIES, period: currentPeriod(), repeats: true, repeatsUntil: null };
    const fixture = await render({ envelopes: [repeating] });
    service.stopRepeating.mockReturnValue(of(undefined));

    expect(text(fixture)).toContain('Repeats every month');
    buttonNamed(root(fixture), 'Stop repeating').click();
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('dialog')!, 'Stop repeating').click();
    await settle(fixture);

    expect(service.stopRepeating).toHaveBeenCalledWith('e1', shiftPeriod(currentPeriod(), 1));
  });

  it("offers last month's single envelopes on this month, and repeats the one chosen", async () => {
    const fixture = await render({ envelopes: [] });
    service.list.mockReturnValue(
      of({ ...page([]), couldRepeat: [{ ...GROCERIES, id: 'e9', name: 'Fuel' }] }),
    );
    service.repeat.mockReturnValue(of(GROCERIES));
    buttonNamed(root(fixture), 'This month').click();
    await settle(fixture);

    expect(text(fixture)).toContain('Repeat this every month?');
    buttonNamed(root(fixture), 'Repeat Fuel every month').click();
    await settle(fixture);

    expect(service.repeat).toHaveBeenCalledWith('e9');
  });

  it('logs spend from an amount and nothing else', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.logEntry.mockReturnValue(of(ENTRY));

    buttonNamed(root(fixture), /Log spend/).click();
    await settle(fixture);

    const amount = root(fixture).querySelector<HTMLInputElement>('#entry-amount')!;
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
    localStorage.clear();
    const fixture = await render({ envelopes: [GROCERIES] });
    service.logEntry.mockReturnValue(of(PAID_WITH));

    buttonNamed(root(fixture), /Log spend/).click();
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
    buttonNamed(root(fixture), /Log spend/).click();
    await settle(fixture);
    expect(root(fixture).querySelector<HTMLSelectElement>('#entry-paid-with')!.value).toBe('a1');
  });

  it('says which account paid, and that deleting the entry deletes its transaction', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.log.mockReturnValue(
      of({ content: [PAID_WITH], page: 0, size: 50, totalElements: 1, totalPages: 1 }),
    );

    buttonNamed(root(fixture), /Show 2 entries/).click();
    await settle(fixture);
    const link = root(fixture).querySelector<HTMLAnchorElement>('.log a');
    expect(link?.textContent).toContain('Paid from Current');
    expect(link?.getAttribute('href')).toBe('/transactions?transaction=t3');

    buttonNamed(root(fixture).querySelector('.log')!, /Delete/).click();
    await settle(fixture);
    expect(root(fixture).querySelector('dialog')?.textContent).toContain(
      'the transaction it recorded in Current is deleted with it',
    );
  });

  it('opens the keypad on a phone and still hands the server a string', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });

    buttonNamed(root(fixture), /Log spend/).click();
    await settle(fixture);

    const amount = root(fixture).querySelector<HTMLInputElement>('#entry-amount')!;
    expect(amount.getAttribute('inputmode')).toBe('decimal');
    // Deliberately not type="number": that hands back a double (ADR-0006).
    expect(amount.getAttribute('type')).toBe('text');
  });

  it('says what a delete takes and what it keeps', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });

    buttonNamed(root(fixture), /Delete/).click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog');
    expect(dialog?.textContent).toContain('2 logged entries');
    // The thing somebody is actually afraid of, answered before they commit.
    expect(dialog?.textContent).toContain('Your transactions are kept');
  });

  it('offers a viewer nothing to click but still shows the figures', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('£208.85');
    expect(root(fixture).querySelectorAll('.envelope-actions button').length).toBeGreaterThan(0); // the log toggle is a read action and stays
    expect(buttonNamedOrNull(root(fixture), /Log spend/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Add an envelope/)).toBeNull();
  });

  it('keeps the list and explains itself when a write is refused', async () => {
    const fixture = await render({ envelopes: [GROCERIES] });
    service.archive.mockReturnValue(throwError(() => apiError(409, 'conflict')));

    buttonNamed(root(fixture), /Archive/).click();
    await settle(fixture);
    root(fixture)
      .querySelector<HTMLButtonElement>('dialog .btn-danger, dialog .btn-primary')!
      .click();
    await settle(fixture);

    // A refused write must not empty a screen full of money.
    expect(text(fixture)).toContain('Groceries');
    expect(text(fixture)).toContain('£208.85');
  });

  it('explains what an envelope is when there are none', async () => {
    const fixture = await render({ envelopes: [] });

    expect(text(fixture)).toContain('an amount you decide on');
    expect(buttonNamedOrNull(root(fixture), /Add your first envelope/)).not.toBeNull();
  });

  function buttonNamedOrNull(host: HTMLElement, name: RegExp): HTMLButtonElement | null {
    return (
      Array.from(host.querySelectorAll('button')).find((button) =>
        name.test(button.textContent ?? ''),
      ) ?? null
    );
  }
});
