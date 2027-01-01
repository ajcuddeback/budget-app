import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  FakeAuth,
  settle,
  type as typeInto,
} from '../../../testing/helpers';
import { Account } from '../data/account.models';
import { AccountsService } from '../data/accounts.service';
import { CardsService } from '../data/cards.service';
import { CreditUsage, HouseholdCardUsage } from '../../../shared/credit-usage';
import { AccountsPage } from './accounts.page';

const NORTHBANK: Account = {
  id: 'a1',
  name: 'Northbank',
  lastFour: '4412',
  type: 'CREDIT_CARD',
  currency: 'GBP',
  openingBalance: '-400.0000',
  balance: '-425.5000',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-11T09:00:00Z',
  version: 3,
};

const SAVINGS: Account = {
  ...NORTHBANK,
  id: 'a2',
  name: 'Savings',
  lastFour: null,
  type: 'SAVINGS',
  openingBalance: '1000.0000',
  balance: '1000.0000',
  version: 0,
};

const BERLIN: Account = {
  ...SAVINGS,
  id: 'a3',
  name: 'Berlin account',
  currency: 'EUR',
  openingBalance: '250.5000',
  balance: '250.5000',
};

const CLOSED: Account = {
  ...SAVINGS,
  id: 'a4',
  name: 'Old current account',
  type: 'CHECKING',
  balance: '0.0000',
  openingBalance: '0.0000',
  archived: true,
};

function page(accounts: readonly Account[], totalElements = accounts.length) {
  return of({
    content: [...accounts],
    page: 0,
    size: 200,
    totalElements,
    totalPages: 1,
  });
}

describe('AccountsPage', () => {
  let auth: FakeAuth;
  const cards = { usage: vi.fn() };
  const service = {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    archive: vi.fn(),
    unarchive: vi.fn(),
    remove: vi.fn(),
    previewCorrection: vi.fn(),
    correctBalance: vi.fn(),
  };

  async function render(
    options: {
      role?: HouseholdRole;
      accounts?: readonly Account[];
      totalElements?: number;
      usage?: HouseholdCardUsage;
    } = {},
  ): Promise<ComponentFixture<AccountsPage>> {
    const accounts = options.accounts ?? [NORTHBANK, SAVINGS];
    cards.usage.mockReset();
    // A server a release behind answers 404, and the list is what it was.
    cards.usage.mockReturnValue(
      options.usage ? of(options.usage) : throwError(() => apiError(404, 'not-found')),
    );
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
    });
    for (const fn of Object.values(service)) fn.mockReset();
    service.list.mockReturnValue(page(accounts, options.totalElements ?? accounts.length));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: AccountsService, useValue: service },
        { provide: CardsService, useValue: cards },
      ],
    });
    // A fixed locale, so an assertion about "£574.50" is about the formatting and not about
    // whatever locale the test machine happens to have.
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(AccountsPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<AccountsPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const root = (fixture: ComponentFixture<AccountsPage>): HTMLElement => fixture.nativeElement;
  const dialog = (fixture: ComponentFixture<AccountsPage>): HTMLElement => {
    const found = root(fixture).querySelector<HTMLElement>('dialog');
    if (!found) {
      throw new Error('no dialog is open');
    }
    return found;
  };
  const http = () => TestBed.inject(HttpTestingController);
  const rows = (fixture: ComponentFixture<AccountsPage>): HTMLElement[] =>
    Array.from(root(fixture).querySelectorAll('.row'));

  /** The side choice in the open dialog whose label reads [name]. */
  function side(fixture: ComponentFixture<AccountsPage>, name: string): HTMLInputElement {
    const found = [
      ...dialog(fixture).querySelectorAll<HTMLLabelElement>('label.two-way-option'),
    ].find((label) => label.textContent?.trim() === name);
    const radio = found?.querySelector<HTMLInputElement>('input[type=radio]');
    if (!radio) {
      throw new Error(`no side named ${name}`);
    }
    return radio;
  }

  function sideChosen(fixture: ComponentFixture<AccountsPage>): string | undefined {
    return [...dialog(fixture).querySelectorAll<HTMLLabelElement>('label.two-way-option')]
      .find((label) => label.querySelector<HTMLInputElement>('input')?.checked)
      ?.textContent?.trim();
  }

  function select(host: HTMLElement, selector: string, value: string): void {
    const element = host.querySelector<HTMLSelectElement>(selector);
    if (!element) {
      throw new Error(`nothing matches ${selector}`);
    }
    element.value = value;
    element.dispatchEvent(new Event('change', { bubbles: true }));
  }

  const section = (fixture: ComponentFixture<AccountsPage>, heading: string): HTMLElement | null =>
    Array.from(root(fixture).querySelectorAll<HTMLElement>('section.group')).find((one) =>
      one.querySelector('h2')?.textContent?.includes(heading),
    ) ?? null;
  const titles = (host: HTMLElement | null): string[] =>
    Array.from(host?.querySelectorAll('.row-title') ?? []).map((t) => t.textContent?.trim() ?? '');

  it('puts each account in the tab for its type, linked or kept by hand said on its row', async () => {
    const linked: Account = {
      ...NORTHBANK,
      bank: { openQuestions: 0, lastSyncedAt: '2026-10-11T09:00:00Z', difference: '0.0000' },
    };
    const fixture = await render({ accounts: [linked, SAVINGS], role: 'VIEWER' });

    expect(titles(section(fixture, 'Credit cards'))).toEqual(['Northbank •4412']);
    expect(titles(section(fixture, 'Cash & savings'))).toEqual(['Savings']);
    expect(section(fixture, 'Credit cards')?.textContent).toContain('Matches your bank');
    // Each source is the shared chip, in words and with its icon: never colour alone.
    const linkedChips = Array.from(
      section(fixture, 'Credit cards')?.querySelectorAll('app-chip') ?? [],
    ).map((chip) => [chip.getAttribute('data-tone'), chip.textContent?.trim()]);
    expect(linkedChips).toContainEqual(['positive', 'Matches your bank']);
    expect(linkedChips.map(([tone]) => tone)).toContain('bank');
    const byHand = section(fixture, 'Cash & savings')?.querySelector('app-chip');
    expect(byHand?.getAttribute('data-tone')).toBe('by-hand');
    expect(byHand?.textContent?.trim()).toBe('By hand');
    expect(byHand?.querySelector('app-icon')).not.toBeNull();
  });

  it("draws each row's type as a decorative icon, the type said in words beside it", async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
    const rows = Array.from(root(fixture).querySelectorAll<HTMLElement>('li.row'));

    expect(rows).toHaveLength(2);
    for (const row of rows) {
      const icon = row.querySelector('.row-icon app-icon');
      expect(icon?.getAttribute('aria-hidden')).toBe('true');
      expect(icon?.querySelector('svg')?.childElementCount).toBeGreaterThan(0);
    }
  });

  it('says the mascot note in words, as a note, with both of its lines', async () => {
    const fixture = await render({ accounts: [SAVINGS] });
    const note = root(fixture).querySelector<HTMLElement>('app-mascot-note[role="note"]');

    expect(note?.textContent).toContain('Linked or by hand?');
    expect(note?.textContent).toContain('Linked accounts fill in for you.');
    expect(note?.textContent).toContain(
      "By hand works for anything, like a mortgage your bank can't share.",
    );
  });

  describe('the type tabs', () => {
    const tabs = (fixture: ComponentFixture<AccountsPage>): HTMLButtonElement[] =>
      Array.from(root(fixture).querySelectorAll<HTMLButtonElement>('[role="tab"]'));
    const shown = (fixture: ComponentFixture<AccountsPage>): string[] =>
      Array.from(root(fixture).querySelectorAll<HTMLElement>('[role="tabpanel"]'))
        .filter((panel) => !panel.hidden)
        .map((panel) => panel.querySelector('h2')?.textContent?.trim() ?? '');

    beforeEach(() => sessionStorage.removeItem('budget-owl.accounts.tab'));

    it('draws only the tabs that hold accounts, in order, and opens on the first', async () => {
      const investment: Account = { ...SAVINGS, id: 'a9', name: 'Brokerage', type: 'INVESTMENT' };
      const fixture = await render({ accounts: [investment, NORTHBANK, SAVINGS] });

      expect(tabs(fixture).map((tab) => tab.textContent?.trim())).toEqual([
        'Cash & savings',
        'Credit cards',
        'Investments',
      ]);
      expect(tabs(fixture).map((tab) => tab.getAttribute('aria-selected'))).toEqual([
        'true',
        'false',
        'false',
      ]);
      expect(shown(fixture)).toEqual(['Cash & savings']);
      expect(titles(section(fixture, 'Investments'))).toEqual(['Brokerage']);
    });

    it('opens on cards when a household has only cards', async () => {
      const fixture = await render({ accounts: [NORTHBANK] });
      expect(tabs(fixture).map((tab) => tab.textContent?.trim())).toEqual(['Credit cards']);
      expect(shown(fixture)).toEqual(['Credit cards']);
    });

    it('switches on a click or an arrow key, and remembers the choice for the session', async () => {
      const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
      tabs(fixture)[1].click();
      await settle(fixture);
      expect(shown(fixture)).toEqual(['Credit cards']);
      expect(sessionStorage.getItem('budget-owl.accounts.tab')).toBe('cards');

      tabs(fixture)[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
      await settle(fixture);
      expect(shown(fixture)).toEqual(['Cash & savings']);
      expect(tabs(fixture)[0].getAttribute('tabindex')).toBe('0');
      expect(tabs(fixture)[1].getAttribute('tabindex')).toBe('-1');

      tabs(fixture)[0].click();
      tabs(fixture)[1].click();
      await settle(fixture);
      TestBed.resetTestingModule();
      const again = await render({ accounts: [NORTHBANK, SAVINGS] });
      expect(shown(again)).toEqual(['Credit cards']);
    });

    it('falls back to the first tab when the remembered one is empty now', async () => {
      sessionStorage.setItem('budget-owl.accounts.tab', 'loans');
      const fixture = await render({ accounts: [SAVINGS] });
      expect(shown(fixture)).toEqual(['Cash & savings']);
    });
  });

  it('composes the name and the digits, and says what each account is', async () => {
    const fixture = await render();

    expect(rows(fixture)).toHaveLength(2);
    const [savings, northbank] = rows(fixture);
    expect(northbank.textContent).toContain('Northbank •4412');
    // A card says what is owed on it, as a positive figure in words.
    expect(northbank.textContent).toContain('Credit card · you owe £425.50');
    expect(northbank.textContent).toContain('-£425.50');
    // No digits, no bullet — and nothing from the server was pre-joined (ADR-0023).
    expect(savings.textContent).toContain('Savings');
    expect(savings.textContent).not.toContain('•');
  });

  it('says an account in another currency is kept apart from the base currency', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS, BERLIN] });

    const berlin = rows(fixture).find((row) => row.textContent?.includes('Berlin account'));
    expect(berlin?.textContent).toContain('Savings · in EUR, kept apart from GBP totals');
    expect(berlin?.textContent).toContain('€250.50');
  });

  describe('What you owe and the bank check', () => {
    const LOAN = {
      id: 'd1',
      name: 'Car loan',
      type: 'CAR_LOAN',
      servicer: 'Ally',
      currency: 'GBP',
      balance: '8200.0000',
      balanceSource: 'ESTIMATED',
      balanceAsOf: '2025-08-20',
      apr: '6.4',
      minimumPayment: '185.0000',
      payment: '342.0000',
      originalBalance: '14000.0000',
      paidOffSoFar: '5740.0000',
      progressPercent: '41',
      payoffMonth: '2029-03',
      accountId: null,
      archived: false,
    };
    const CARD_DEBT = {
      ...LOAN,
      id: 'd2',
      name: 'Northbank',
      type: 'CREDIT_CARD',
      balanceSource: 'CONFIRMED',
      accountId: 'a1',
      balanceFromAccount: true,
    };
    const LINKED: Account = {
      ...SAVINGS,
      id: 'a5',
      name: 'Everyday',
      type: 'CHECKING',
      bank: {
        openQuestions: 0,
        lastSyncedAt: '2026-10-11T06:00:00Z',
        balance: '1030.0000',
        ledgerBalance: '1000.0000',
        difference: '30.0000',
      },
    };
    const connection = (blocked: string | null = null) => ({
      id: 'c1',
      status: 'OK',
      suspendReason: null,
      mine: true,
      lastSyncAt: null,
      lastSuccessAt: null,
      messages: [],
      openQuestions: 0,
      syncNowBlockedReason: blocked,
      links: [{ id: 'k1', accountId: 'a5', bankName: 'SimpleFIN' }],
      loans: [],
    });
    const connections = (blocked: string | null = null) => ({
      content: [connection(blocked)],
      page: 0,
      size: 200,
      totalElements: 1,
      totalPages: 1,
    });

    async function answer(
      fixture: ComponentFixture<AccountsPage>,
      debts: object[] | 'fail',
      bank: object = connections(),
    ): Promise<void> {
      const debtsRead = http().expectOne((req) => req.url === '/api/debts');
      if (debts === 'fail') {
        debtsRead.flush(null, { status: 500, statusText: 'Server Error' });
      } else {
        debtsRead.flush({
          debts,
          strategy: 'AVALANCHE',
          currency: 'GBP',
          owed: '0',
          debtMinimums: '0',
          debtCount: debts.length,
        });
      }
      http()
        .expectOne((req) => req.url === '/api/bank-connections')
        .flush(bank);
      await settle(fixture);
    }

    it('lists a loan once with its terms and keeps its Estimate chip, and a card debt not twice', async () => {
      const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
      await answer(fixture, [LOAN, CARD_DEBT]);
      const owed = section(fixture, 'Loans');

      expect(titles(owed)).toEqual(['Car loan']);
      expect(owed?.textContent).toContain('Ally · 6.4% · £342.00 a month');
      expect(owed?.textContent).toContain('£8,200.00');
      expect(owed?.textContent).toContain('By hand · 20 Aug 2025');
      expect(owed?.querySelector('app-chip[data-tone="warning"]')?.textContent?.trim()).toBe(
        'Estimate',
      );
      expect(owed?.querySelector('app-chip[data-tone="by-hand"]')?.textContent).toContain(
        'By hand · 20 Aug 2025',
      );
      expect(owed?.querySelector('a[href="/debt-plan/d1"]')).toBeTruthy();
      // The card is shown once, with its account, in Credit cards; the loan's progress and payoff.
      expect(titles(section(fixture, 'Credit cards'))).toEqual(['Northbank •4412']);
      expect(owed?.textContent).toContain('41% paid · Gone March 2029');
      expect(owed?.querySelector<HTMLElement>('.bar-fill')?.style.inlineSize).toBe('41%');
    });

    it('offers Follow this card on a card a hand-kept debt looks like, and not to a viewer', async () => {
      const handKept = {
        ...LOAN,
        id: 'd7',
        name: 'Northbank Credit Card',
        kind: 'CREDIT_CARD',
        type: 'CREDIT_CARD',
        accountId: null,
        balanceFromAccount: false,
      };
      const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
      await answer(fixture, [handKept]);
      const cards = section(fixture, 'Credit cards');

      expect(cards?.textContent).toContain(
        'Northbank Credit Card in your debt plan is kept by hand.',
      );
      const follow = Array.from(cards?.querySelectorAll<HTMLAnchorElement>('a') ?? []).find(
        (link) => link.textContent?.includes('Follow this card'),
      );
      expect(follow?.getAttribute('href')).toBe('/debt-plan/d7?follow=a1');

      TestBed.resetTestingModule();
      const viewer = await render({ role: 'VIEWER', accounts: [NORTHBANK, SAVINGS] });
      await answer(viewer, [handKept]);
      expect(section(viewer, 'Credit cards')?.textContent).not.toContain('Follow this card');
    });

    it('says the minimum when a debt has no payment of its own, and Bank for a bank loan', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      const banked = { ...connection(), loans: [{ id: 'l1', debtId: 'd1' }] };
      await answer(fixture, [{ ...LOAN, payment: null, apr: null, servicer: null }], {
        ...connections(),
        content: [banked],
      });
      const owed = section(fixture, 'Loans');

      expect(owed?.querySelector('.row-sub')?.textContent?.trim()).toBe('£185.00 minimum');
      expect(owed?.querySelector('app-chip[data-tone="bank"]')?.textContent?.trim()).toBe('Bank');
    });

    it('dates a balance from this year without the year', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      await answer(fixture, [{ ...LOAN, balanceAsOf: `${new Date().getFullYear()}-03-05` }]);

      expect(section(fixture, 'Loans')?.textContent).toContain('By hand · 5 March');
    });

    it('keeps every hand-kept account usable by hand: Add spending, and the date it last moved', async () => {
      const year = new Date().getFullYear();
      const fixture = await render({
        accounts: [
          { ...SAVINGS, lastActivityOn: `${year}-08-09` },
          { ...NORTHBANK, lastActivityOn: null },
        ],
      });
      await answer(fixture, [LOAN]);
      const hand = root(fixture);
      const chips = Array.from(
        hand?.querySelectorAll('app-account-list app-chip[data-tone="by-hand"]') ?? [],
      ).map((chip) => chip.textContent?.trim());

      expect(chips.sort()).toEqual(['By hand', 'By hand · 9 August']);
      const adds = Array.from(hand?.querySelectorAll<HTMLAnchorElement>('a') ?? []).filter((link) =>
        link.textContent?.includes('Add spending'),
      );
      expect(adds.map((link) => link.getAttribute('href')).sort()).toEqual([
        '/transactions?accountId=a1&do=add',
        '/transactions?accountId=a2&do=add',
      ]);
      // A debt no bank sends is kept up from its own page, said in the open.
      const owed = section(fixture, 'Loans');
      const update = Array.from(owed?.querySelectorAll<HTMLAnchorElement>('a.btn') ?? []);
      expect(update.map((link) => link.textContent?.trim())).toEqual([
        'Update the balance Car loan',
      ]);
      expect(update[0].getAttribute('href')).toBe('/debt-plan/d1');
    });

    it('offers a viewer no Add spending and no Update the balance', async () => {
      const viewer = await render({ role: 'VIEWER', accounts: [SAVINGS] });
      await answer(viewer, [LOAN]);
      expect(root(viewer).querySelector('a[href*="do=add"]')).toBeNull();
      expect(section(viewer, 'Loans')?.querySelector('a.btn')).toBeNull();
    });

    it('offers no Update the balance on a loan the bank sends', async () => {
      const owner = await render({ accounts: [SAVINGS] });
      const banked = { ...connection(), loans: [{ id: 'l1', debtId: 'd1' }] };
      await answer(owner, [LOAN], { ...connections(), content: [banked] });
      expect(section(owner, 'Loans')?.querySelector('a.btn')).toBeNull();
    });

    it('puts a linked account’s bank facts in the one status slot 0.8.2 fills', async () => {
      const fixture = await render({ accounts: [LINKED] });
      await answer(fixture, []);
      const linked = section(fixture, 'Cash & savings');

      expect(linked?.querySelectorAll('.row-status')).toHaveLength(1);
      expect(linked?.querySelector('.row-status app-bank-balance-note')).toBeTruthy();
      expect(linked?.textContent).not.toContain('Add spending');
    });

    it('fails only its own group when the debts cannot be read', async () => {
      const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
      await answer(fixture, 'fail');

      expect(section(fixture, 'Loans')?.textContent).toContain(
        "Couldn't load this part. Try again.",
      );
      expect(rows(fixture)).toHaveLength(2);
    });

    it('names the bank, says the gap, and checks each linked connection on Check now', async () => {
      const fixture = await render({ accounts: [LINKED, SAVINGS] });
      await answer(fixture, []);
      const linked = section(fixture, 'Cash & savings');

      expect(linked?.textContent).toContain('Current account · SimpleFIN');
      expect(linked?.textContent).toContain('Updated about every 6 hours.');
      expect(linked?.textContent).toContain('Your bank says £1,030.00, which is £30.00 more.');
      expect(linked?.textContent).not.toContain('Matches your bank');

      buttonNamed(linked!, 'Check now').click();
      await settle(fixture);
      http()
        .expectOne({ method: 'POST', url: '/api/bank-connections/c1/sync' })
        .flush(connection());
      await settle(fixture);
      http()
        .expectOne((req) => req.url === '/api/bank-connections')
        .flush(connections());
      await settle(fixture);
      expect(text(fixture)).toContain('Checked with your bank.');
    });

    it('holds Check now with its reason, and offers a viewer no check at all', async () => {
      const held = await render({ accounts: [LINKED] });
      await answer(held, [], connections('sync-in-progress'));
      const button = buttonNamed(section(held, 'Cash & savings')!, 'Check now');
      expect(button.disabled).toBe(true);
      expect(text(held)).toContain(held.componentInstance['i18n'].t('bank.syncBlocked.inProgress'));

      TestBed.resetTestingModule();
      const viewer = await render({ accounts: [LINKED], role: 'VIEWER' });
      await answer(viewer, []);
      expect(() => buttonNamed(root(viewer), 'Check now')).toThrow();
      expect(() => buttonNamed(root(viewer), 'Update the balance')).toThrow();
    });
  });

  it('shows the balance the server computed, not the opening balance it was given', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });

    // They are different fields and will stop being equal the moment transactions land.
    expect(text(fixture)).toContain('-£425.50');
    expect(text(fixture)).not.toContain('-£400.00');
  });

  it('shows the base currency as the server totals it, names the others and never adds them', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS, BERLIN] });
    http().expectOne('/api/net-worth').flush({
      currency: 'GBP',
      netWorth: '9000.0000',
      assets: '8425.5000',
      accounts: '574.5000',
      debts: '0.0000',
      assetsByKind: [],
      notInTotal: [],
      trend: [],
      assetCount: 0,
    });
    await settle(fixture);
    const card = root(fixture).querySelector<HTMLElement>('app-currency-card');

    expect(card?.textContent).toContain('Accounts in GBP');
    expect(card?.textContent).toContain('£574.50');
    expect(card?.textContent).toContain('Across 2 accounts.');
    expect(card?.textContent).toContain(
      "Berlin account is in another currency, so it's kept apart.",
    );
    expect(card?.textContent).toContain('£9,000.00');
    // The sum across currencies is 825.00 in no currency at all, and appears nowhere.
    expect(text(fixture)).not.toContain('825');
  });

  it('hides the currency card when the net worth cannot be read', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
    http().expectOne('/api/net-worth').flush(null, { status: 404, statusText: 'Not Found' });
    await settle(fixture);

    expect(root(fixture).querySelector('app-currency-card')).toBeNull();
    expect(rows(fixture)).toHaveLength(2);
  });

  it('keeps every digit of an amount a double would have rounded', async () => {
    const huge: Account = {
      ...SAVINGS,
      openingBalance: '12345678901234.5678',
      balance: '12345678901234.5678',
    };
    const fixture = await render({ accounts: [huge] });

    expect(text(fixture)).toContain('£12,345,678,901,234.57');
    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);

    // The form holds the string the server sent, unparsed and unrounded.
    expect(dialog(fixture).querySelector<HTMLInputElement>('#account-opening-balance')?.value).toBe(
      '12345678901234.5678',
    );
  });

  it('greets a first run with one line and one thing to do', async () => {
    const fixture = await render({ accounts: [] });

    expect(text(fixture)).toContain('No accounts yet');
    expect(text(fixture)).toContain('Add one by hand, or link your bank to fill it in.');
    expect(root(fixture).querySelector('[role=alert]')).toBeNull();
    expect(buttonNamed(root(fixture), 'Add an account')).toBeTruthy();
    // One primary action, not two.
    expect(root(fixture).querySelectorAll('.btn-primary')).toHaveLength(1);
  });

  it('offers a viewer nothing to press on an empty instance', async () => {
    const empty = await render({ role: 'VIEWER', accounts: [] });

    expect(text(empty)).toContain('read-only');
    expect(root(empty).querySelectorAll('button')).toHaveLength(0);
  });

  it('shows a viewer the figures and no way to change them', async () => {
    const full = await render({ role: 'VIEWER', accounts: [NORTHBANK, SAVINGS, CLOSED] });
    expect(rows(full)).toHaveLength(2);
    expect(text(full)).toContain('-£425.50');
    for (const label of ['Add an account', 'Edit', 'Archive', 'Delete', 'Bring back']) {
      expect(() => buttonNamed(root(full), label)).toThrow();
    }
    // The buttons a viewer does get are the tabs and the archived toggle, which only reveal rows.
    expect(root(full).querySelectorAll('button:not([role="tab"])')).toHaveLength(1);
  });

  it('puts each account’s actions behind one More actions menu, Delete marked apart', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
    const rowNamed = (name: string) =>
      rows(fixture).find((row) => row.querySelector('.row-title')?.textContent?.includes(name))!;
    const northbank = rowNamed('Northbank');
    const savings = rowNamed('Savings');
    for (const row of [northbank, savings]) {
      const menus = row.querySelectorAll('details');
      expect(menus).toHaveLength(1);
      expect(menus[0].querySelector('summary')?.textContent).toContain('More actions');
      expect(menus[0].open).toBe(false);
    }
    // Beside the menu, Add spending and the everyday action or two a kept-by-hand account has.
    const pills = (row: HTMLElement) =>
      Array.from(row.querySelectorAll('.row-actions > .btn')).map((pill) =>
        pill.textContent?.replace(/\s+/g, ' ').trim(),
      );
    expect(pills(northbank)).toEqual([
      'Add spending Northbank',
      'Pay this card Northbank',
      'Import a statement Northbank',
    ]);
    expect(pills(savings)).toEqual(['Add spending Savings', 'Update the balance Savings']);
    expect(northbank.querySelector('a[href="/accounts/a1/card?pay=a1"]')).toBeTruthy();
    expect(northbank.querySelector('a[href="/import?accountId=a1"]')).toBeTruthy();
    const labels = (row: HTMLElement) =>
      Array.from(row.querySelectorAll('.row-menu-item')).map((item) =>
        item.textContent?.replace(/\s+/g, ' ').trim(),
      );
    // Savings already shows Update the balance, so the menu does not offer the same form again.
    expect(labels(savings)).toEqual([
      'Import Savings',
      'Edit Savings',
      'Archive Savings',
      'Delete Savings',
    ]);
    expect(labels(northbank)).toContain('Correct balance Northbank');
    const danger = northbank.querySelector('.row-menu-item.is-danger');
    expect(danger?.textContent).toContain('Delete');

    // Picking an item shuts the menu and does what it says.
    const menu = savings.querySelector('details') as HTMLDetailsElement;
    menu.open = true;
    buttonNamed(savings, 'Edit').click();
    await settle(fixture);
    expect(menu.open).toBe(false);
    expect(dialog(fixture).textContent).toContain('Edit');
  });

  it('says so when the server is holding more accounts than it sent', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS], totalElements: 205 });

    expect(text(fixture)).toContain('203 more accounts are not shown');
  });

  it('counts the last one in words that read properly', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS], totalElements: 3 });

    expect(text(fixture)).toContain('1 more account is not shown');
  });

  it('puts Save first and Cancel after it in the account dialog, as every other dialog does', async () => {
    const fixture = await render({ accounts: [] });
    buttonNamed(root(fixture), 'Add an account').click();
    await settle(fixture);

    const order = Array.from(dialog(fixture).querySelectorAll('.dialog-actions button')).map(
      (button) => button.textContent?.trim(),
    );
    expect(order).toEqual(['Save account', 'Cancel']);
  });

  it('adds an account, sending every amount as a string', async () => {
    const fixture = await render({ accounts: [] });
    const created: Account = { ...SAVINGS, id: 'new', name: 'Tin on the shelf', type: 'CASH' };
    service.create.mockReturnValue(of(created));

    buttonNamed(root(fixture), 'Add an account').click();
    await settle(fixture);
    // The household's base currency is the default, never a conversion.
    expect(dialog(fixture).querySelector<HTMLSelectElement>('#account-currency')?.value).toBe(
      'GBP',
    );

    typeInto(dialog(fixture), '#account-name', 'Tin on the shelf');
    typeInto(dialog(fixture), '#account-opening-balance', '-0.5000');
    select(dialog(fixture), '#account-type', 'CASH');
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith({
      name: 'Tin on the shelf',
      type: 'CASH',
      currency: 'GBP',
      openingBalance: '-0.5000',
    });
    const [[request]] = service.create.mock.calls;
    expect(typeof request.openingBalance).toBe('string');
    expect(request).not.toHaveProperty('lastFour');
    expect(text(fixture)).toContain('Account added.');
    expect(root(fixture).querySelector('dialog')).toBeNull();
  });

  it('asks a new card what it owed, and sends it as the ledger’s negative (#147)', async () => {
    const fixture = await render({ accounts: [] });
    service.create.mockReturnValue(of(NORTHBANK));

    buttonNamed(root(fixture), 'Add an account').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'Northbank');
    // Typed before the type is chosen: the side follows the type until somebody picks one.
    typeInto(dialog(fixture), '#account-opening-balance', '400');
    select(dialog(fixture), '#account-type', 'CREDIT_CARD');
    await settle(fixture);

    expect(dialog(fixture).textContent).toContain('Owed when you started');
    expect(sideChosen(fixture)).toBe('I owe this');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith(
      expect.objectContaining({ type: 'CREDIT_CARD', openingBalance: '-400' }),
    );
  });

  it('opens a card on what it owed, and leaves it unsent when untouched', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(of({ ...NORTHBANK, name: 'Northbank Visa', version: 4 }));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    const box = dialog(fixture).querySelector<HTMLInputElement>('#account-opening-balance');
    expect(box?.value).toBe('400');
    expect(sideChosen(fixture)).toBe('I owe this');

    typeInto(dialog(fixture), '#account-name', 'Northbank Visa');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);
    const [[, request]] = service.update.mock.calls;
    expect(request).not.toHaveProperty('openingBalance');
  });

  it('records an overdrawn opening balance without a minus key', async () => {
    const fixture = await render({ accounts: [] });
    service.create.mockReturnValue(of(SAVINGS));

    buttonNamed(root(fixture), 'Add an account').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'Current');
    expect(sideChosen(fixture)).toBe('Money in it');
    side(fixture, 'Below zero (overdrawn)').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-opening-balance', '35.20');
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.create).toHaveBeenCalledWith(
      expect.objectContaining({ type: 'CHECKING', openingBalance: '-35.20' }),
    );
  });

  it('keeps the digits when only the name is corrected', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(of({ ...NORTHBANK, name: 'Northbank Visa', version: 4 }));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'Northbank Visa');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.update).toHaveBeenCalledWith('a1', { version: 3, name: 'Northbank Visa' });
    const [[, patch]] = service.update.mock.calls;
    expect('lastFour' in patch).toBe(false);
    expect(text(fixture)).toContain('Northbank Visa •4412');
  });

  it('clears the digits with an explicit null when the box is emptied', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(of({ ...NORTHBANK, lastFour: null, version: 4 }));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-last-four', '');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.update).toHaveBeenCalledWith('a1', { version: 3, lastFour: null });
    expect(text(fixture)).not.toContain('•4412');
  });

  it('re-reads and says what changed when somebody else saved first', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    const theirs: Account = { ...NORTHBANK, name: 'Northbank Visa', lastFour: '9999', version: 4 };
    service.update.mockReturnValue(throwError(() => apiError(409, 'stale-version')));
    service.get.mockReturnValue(of(theirs));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'My own name');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.get).toHaveBeenCalledWith('a1');
    const shown = dialog(fixture).textContent ?? '';
    expect(shown).toContain('Somebody else saved first');
    expect(shown).toContain('Name: Northbank Visa');
    expect(shown).toContain('Last four digits: 9999');
    expect(shown).not.toContain('Type:');
    // What they typed is still there, and nothing has been written.
    expect(dialog(fixture).querySelector<HTMLInputElement>('#account-name')?.value).toBe(
      'My own name',
    );
    expect(service.update).toHaveBeenCalledTimes(1);
    expect(dialog(fixture).querySelector<HTMLButtonElement>('button[type=submit]')?.disabled).toBe(
      true,
    );
    // The list behind the dialog already shows the new truth.
    expect(text(fixture)).toContain('Northbank Visa •9999');
  });

  it('lets the loser of a conflict take the latest copy instead', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(throwError(() => apiError(409, 'stale-version')));
    service.get.mockReturnValue(of({ ...NORTHBANK, name: 'Northbank Visa', version: 4 }));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'My own name');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Use theirs').click();
    await settle(fixture);

    expect(dialog(fixture).querySelector<HTMLInputElement>('#account-name')?.value).toBe(
      'Northbank Visa',
    );
    expect(dialog(fixture).textContent).not.toContain('Somebody else saved first');
  });

  it('only overwrites a conflict on the version it has shown the person', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValueOnce(throwError(() => apiError(409, 'stale-version')));
    service.get.mockReturnValue(of({ ...NORTHBANK, name: 'Northbank Visa', version: 4 }));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'My own name');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    service.update.mockReturnValue(of({ ...NORTHBANK, name: 'My own name', version: 5 }));
    buttonNamed(dialog(fixture), 'Keep mine and save').click();
    await settle(fixture);

    expect(service.update).toHaveBeenLastCalledWith('a1', { version: 4, name: 'My own name' });
    expect(text(fixture)).toContain('Account saved.');
  });

  it('explains a refused edit without throwing away what was typed', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(throwError(() => apiError(409, 'account-currency-immutable')));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    select(dialog(fixture), '#account-currency', 'EUR');
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(dialog(fixture).querySelector('[role=alert]')?.textContent).toContain(
      "Currency can't change",
    );
    expect(dialog(fixture).querySelector<HTMLSelectElement>('#account-currency')?.value).toBe(
      'EUR',
    );
  });

  it('says plainly that a card with cash back stays a card (#148)', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(throwError(() => apiError(409, 'account-has-cash-back')));

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(dialog(fixture).querySelector('[role=alert]')?.textContent).toContain(
      'This card has cash back recorded, so it stays a card.',
    );
  });

  it('marks the field the server named when it refuses one this form allowed', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.update.mockReturnValue(
      throwError(() => apiError(400, 'validation-failed', { field: 'currency' }, ['currency'])),
    );

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-name', 'Northbank Visa');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(dialog(fixture).querySelector('#account-currency-error')?.textContent).toContain(
      'This value was not accepted',
    );
  });

  it('disables a locked currency and leaves the reason beside it', async () => {
    const fixture = await render({ accounts: [{ ...NORTHBANK, empty: false }] });

    buttonNamed(root(fixture), 'Edit').click();
    await settle(fixture);
    const currency = dialog(fixture).querySelector<HTMLSelectElement>('#account-currency');

    expect(currency?.disabled).toBe(true);
    // Disabled, not vanished: the reason is in the flow and tied to the control.
    expect(dialog(fixture).textContent).toContain("Currency can't change once there are");
    expect(currency?.getAttribute('aria-describedby')).toContain('account-currency-hint');
  });

  it('asks before archiving, in words that say what archiving does', async () => {
    const fixture = await render({ accounts: [NORTHBANK, SAVINGS] });
    service.archive.mockReturnValue(of({ ...NORTHBANK, archived: true, version: 4 }));

    const northbank = rows(fixture).find((row) => row.textContent?.includes('Northbank'))!;
    buttonNamed(northbank, 'Archive').click();
    await settle(fixture);
    expect(dialog(fixture).textContent).toContain('Archive Northbank?');
    expect(dialog(fixture).textContent).toContain('History is kept, but it leaves lists');
    expect(service.archive).not.toHaveBeenCalled();

    buttonNamed(dialog(fixture), 'Archive').click();
    await settle(fixture);

    expect(service.archive).toHaveBeenCalledWith('a1');
    expect(text(fixture)).toContain('That account has been archived.');
    // Gone from the list it was in, and behind a toggle rather than lost.
    expect(rows(fixture)).toHaveLength(1);
    expect(text(fixture)).toContain('Show 1 archived');
  });

  it('reveals archived accounts with their balances, and brings one back', async () => {
    const fixture = await render({ accounts: [NORTHBANK, CLOSED] });
    service.unarchive.mockReturnValue(of({ ...CLOSED, archived: false, version: 1 }));

    expect(text(fixture)).not.toContain('Old current account');
    buttonNamed(root(fixture), 'Show 1 archived').click();
    await settle(fixture);

    expect(text(fixture)).toContain('Old current account');
    expect(text(fixture)).toContain('£0.00');

    buttonNamed(root(fixture), 'Bring back').click();
    await settle(fixture);

    expect(service.unarchive).toHaveBeenCalledWith('a4');
    expect(text(fixture)).toContain('That account is back in your lists.');
  });

  it('says "permanently" before deleting, and only offers it for an account with no history', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.remove.mockReturnValue(of(undefined));

    buttonNamed(root(fixture), 'Delete').click();
    await settle(fixture);
    expect(dialog(fixture).textContent).toContain('Delete Northbank?');
    expect(dialog(fixture).textContent).toContain('Permanently');

    buttonNamed(dialog(fixture), 'Delete').click();
    await settle(fixture);

    expect(service.remove).toHaveBeenCalledWith('a1');
    expect(text(fixture)).toContain('That account has been deleted.');
    expect(text(fixture)).toContain('No accounts yet');
  });

  it('does not offer to delete an account the server says has history', async () => {
    const fixture = await render({ accounts: [{ ...NORTHBANK, empty: false }] });

    expect(() => buttonNamed(root(fixture), 'Delete')).toThrow();
    expect(buttonNamed(root(fixture), 'Archive')).toBeTruthy();
  });

  it('points at archiving when the server refuses a delete', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.remove.mockReturnValue(throwError(() => apiError(409, 'account-not-empty')));

    buttonNamed(root(fixture), 'Delete').click();
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Delete').click();
    await settle(fixture);

    const alert = root(fixture).querySelector('[role=alert]')?.textContent ?? '';
    expect(alert).toContain("can't be deleted");
    expect(alert).toContain('Archive it instead');
    expect(rows(fixture)).toHaveLength(1);
  });

  it('tells a viewer who reached a write anyway what their role is', async () => {
    const fixture = await render({ accounts: [NORTHBANK] });
    service.archive.mockReturnValue(throwError(() => apiError(403, 'read-only-role')));

    buttonNamed(root(fixture), 'Archive').click();
    await settle(fixture);
    buttonNamed(dialog(fixture), 'Archive').click();
    await settle(fixture);

    expect(root(fixture).querySelector('[role=alert]')?.textContent).toContain('read-only');
    expect(rows(fixture)).toHaveLength(1);
  });

  it('shows the invitation prompt, and asks the server nothing, for a user with no household', async () => {
    auth = fakeAuth({ ...OWNER, household: null });
    for (const fn of Object.values(service)) fn.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: AccountsService, useValue: service },
      ],
    });
    const fixture = TestBed.createComponent(AccountsPage);
    await settle(fixture);

    expect(text(fixture)).toContain('You are not part of a household yet');
    expect(service.list).not.toHaveBeenCalled();
  });

  it('shows the same prompt when the server says 403, rather than an error', async () => {
    const fixture = await render();
    service.list.mockReturnValue(throwError(() => apiError(403, 'not-a-member')));
    await fixture.componentInstance['load']();
    await settle(fixture);

    expect(text(fixture)).toContain('You are not part of a household yet');
    expect(root(fixture).querySelector('[role=alert]')).toBeNull();
  });

  it('shows a failure to load, with a way to retry', async () => {
    const fixture = await render();
    service.list.mockReturnValue(throwError(() => apiError(500, 'internal-error')));
    await fixture.componentInstance['load']();
    await settle(fixture);
    expect(root(fixture).querySelector('[role=alert]')?.textContent).toContain('went wrong');

    service.list.mockReturnValue(page([NORTHBANK]));
    buttonNamed(root(fixture), 'Try again').click();
    await settle(fixture);

    expect(rows(fixture)).toHaveLength(1);
  });

  it('refuses to save a form the server would reject, and says which field', async () => {
    const fixture = await render({ accounts: [] });

    buttonNamed(root(fixture), 'Add an account').click();
    await settle(fixture);
    typeInto(dialog(fixture), '#account-last-four', '12');
    typeInto(dialog(fixture), '#account-opening-balance', '1,00');
    buttonNamed(dialog(fixture), 'Save account').click();
    await settle(fixture);

    expect(service.create).not.toHaveBeenCalled();
    expect(dialog(fixture).textContent).toContain('Enter exactly four digits');
    expect(dialog(fixture).textContent).toContain('Enter an amount using digits and a dot');
    expect(dialog(fixture).textContent).toContain('This field is required.');
  });

  describe('Correct balance', () => {
    const PREVIEW = {
      currency: 'GBP',
      asOf: '2026-12-10',
      balanceAsOf: '1000.0000',
      statedBalance: '1234.5600',
      difference: '234.5600',
      balance: '1234.5600',
      laterEntries: false,
    };

    const wait = async (fixture: ComponentFixture<AccountsPage>): Promise<void> => {
      await new Promise((resolve) => setTimeout(resolve, 450));
      await settle(fixture);
    };

    // A hand-kept savings or cash row shows Update the balance; any other keeps it in More actions.
    async function open(fixture: ComponentFixture<AccountsPage>): Promise<void> {
      buttonNamed(root(fixture), /Update the balance|Correct balance/).click();
      await settle(fixture);
    }

    async function fill(fixture: ComponentFixture<AccountsPage>, date = '2026-12-10') {
      typeInto(dialog(fixture), '#correct-balance-stated', '1234.56');
      typeInto(dialog(fixture), '#correct-balance-date', date);
      await wait(fixture);
    }

    it('is offered once on an active account, to a writer', async () => {
      const fixture = await render({ accounts: [SAVINGS, CLOSED] });

      const names = rows(fixture).map((row) => row.textContent);
      expect(names).toHaveLength(1);
      expect(names[0]).toContain('Update the balance');
      expect(names[0]).not.toContain('Correct balance');
      expect(buttonNamed(root(fixture), 'Update the balance').textContent).toContain('Savings');
    });

    it('stays in More actions on an account with no Update the balance', async () => {
      const fixture = await render({ accounts: [NORTHBANK] });
      expect(buttonNamed(root(fixture), 'Correct balance').textContent).toContain('Northbank');
    });

    it('is not offered to a viewer', async () => {
      const viewer = await render({ role: 'VIEWER', accounts: [SAVINGS] });
      expect(() => buttonNamed(root(viewer), 'Correct balance')).toThrow();
    });

    it('is not offered on an archived account', async () => {
      const owner = await render({ accounts: [CLOSED] });
      buttonNamed(root(owner), 'Show 1 archived').click();
      await settle(owner);
      expect(() => buttonNamed(root(owner), 'Correct balance')).toThrow();
    });

    it('caps the date at today and offers today', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      await open(fixture);

      const date = dialog(fixture).querySelector<HTMLInputElement>('#correct-balance-date');
      const today = fixture.componentInstance['today'];
      expect(date?.max).toBe(today);
      expect(date?.value).toBe(today);
      expect(dialog(fixture).textContent).toContain('Correct the balance of Savings');
    });

    it('shows the server’s figures, and the later-entries line only when it says so', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(of(PREVIEW));
      await open(fixture);
      await fill(fixture);

      expect(service.previewCorrection).toHaveBeenCalledWith('a2', {
        statedBalance: '1234.56',
        asOf: '2026-12-10',
      });
      const shown = dialog(fixture).textContent ?? '';
      expect(shown).toContain('Nightjar Budget has £1,000.00');
      expect(shown).toContain('Correction: £234.56');
      expect(shown).not.toContain('still count');

      service.previewCorrection.mockReturnValue(of({ ...PREVIEW, laterEntries: true }));
      typeInto(dialog(fixture), '#correct-balance-stated', '1234.57');
      service.previewCorrection.mockReturnValue(
        of({ ...PREVIEW, statedBalance: '1234.5700', laterEntries: true }),
      );
      await wait(fixture);
      expect(dialog(fixture).textContent).toContain(
        "Entries after 10 Dec 2026 still count. Today's balance will be £1,234.56.",
      );
    });

    it('says it already matches and keeps Save off when the difference is zero', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(of({ ...PREVIEW, difference: '0.0000' }));
      await open(fixture);
      await fill(fixture);

      expect(dialog(fixture).textContent).toContain('Already matches. Nothing to correct.');
      expect(buttonNamed(dialog(fixture), 'Correct balance').disabled).toBe(true);
    });

    it('sends the typed values and refreshes the list on save', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(of(PREVIEW));
      service.correctBalance.mockReturnValue(of({ ...PREVIEW, transaction: {} }));
      await open(fixture);
      await fill(fixture);
      typeInto(dialog(fixture), '#correct-balance-note', ' Statement ');
      await wait(fixture);
      service.list.mockReturnValue(page([{ ...SAVINGS, balance: '1234.5600' }]));

      const form = dialog(fixture).querySelector('form');
      form?.dispatchEvent(new Event('submit'));
      await settle(fixture);

      expect(service.correctBalance).toHaveBeenCalledWith('a2', {
        statedBalance: '1234.56',
        asOf: '2026-12-10',
        note: 'Statement',
      });
      expect(root(fixture).querySelector('dialog')).toBeNull();
      expect(text(fixture)).toContain('Balance corrected.');
      expect(text(fixture)).toContain('£1,234.56');
    });

    it('turns balance-already-matches into the friendly state', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(of(PREVIEW));
      service.correctBalance.mockReturnValue(
        throwError(() => apiError(422, 'balance-already-matches')),
      );
      await open(fixture);
      await fill(fixture);

      dialog(fixture).querySelector('form')?.dispatchEvent(new Event('submit'));
      await settle(fixture);

      expect(dialog(fixture).textContent).toContain('Already matches. Nothing to correct.');
      expect(dialog(fixture).querySelector('[role=alert]')).toBeNull();
      expect(buttonNamed(dialog(fixture), 'Correct balance').disabled).toBe(true);
    });

    it('shows any other failure through the usual error text', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(of(PREVIEW));
      service.correctBalance.mockReturnValue(
        throwError(() => apiError(422, 'balance-out-of-range')),
      );
      await open(fixture);
      await fill(fixture);

      dialog(fixture).querySelector('form')?.dispatchEvent(new Event('submit'));
      await settle(fixture);

      expect(dialog(fixture).textContent).toContain('too large to record');
    });

    it('shows the server’s error when the preview route is missing', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(throwError(() => apiError(404, 'not-found')));
      await open(fixture);
      await fill(fixture);

      expect(dialog(fixture).querySelector('[role=alert]')).not.toBeNull();
      expect(buttonNamed(dialog(fixture), 'Correct balance').disabled).toBe(true);
    });

    describe('a card is asked what is owed (#147)', () => {
      const CARD_PREVIEW = {
        ...PREVIEW,
        balanceAsOf: '-500.0000',
        statedBalance: '-523.1000',
        difference: '-23.1000',
        balance: '-523.1000',
      };

      it('sends owing 523.10 as the ledger’s -523.10, and reads the figures as owed', async () => {
        const fixture = await render({ accounts: [NORTHBANK] });
        service.previewCorrection.mockReturnValue(of(CARD_PREVIEW));
        service.correctBalance.mockReturnValue(of({ ...CARD_PREVIEW, transaction: {} }));
        await open(fixture);

        expect(dialog(fixture).textContent).toContain('Owed at the bank');
        expect(sideChosen(fixture)).toBe('I owe this');
        typeInto(dialog(fixture), '#correct-balance-stated', '523.10');
        typeInto(dialog(fixture), '#correct-balance-date', '2026-12-10');
        await wait(fixture);

        expect(service.previewCorrection).toHaveBeenCalledWith('a1', {
          statedBalance: '-523.10',
          asOf: '2026-12-10',
        });
        const shown = dialog(fixture).textContent ?? '';
        expect(shown).toContain('Nightjar Budget has £500.00 owed');
        expect(shown).toContain('Correction: £23.10 more owed');

        dialog(fixture).querySelector('form')?.dispatchEvent(new Event('submit'));
        await settle(fixture);
        expect(service.correctBalance).toHaveBeenCalledWith('a1', {
          statedBalance: '-523.10',
          asOf: '2026-12-10',
        });
      });

      it('sends a card in credit as positive', async () => {
        const fixture = await render({ accounts: [NORTHBANK] });
        service.previewCorrection.mockReturnValue(
          of({
            ...CARD_PREVIEW,
            statedBalance: '12.5000',
            difference: '512.5000',
            balance: '20.0000',
            laterEntries: true,
          }),
        );
        await open(fixture);
        side(fixture, 'Card owes me').click();
        await settle(fixture);
        typeInto(dialog(fixture), '#correct-balance-stated', '12.50');
        typeInto(dialog(fixture), '#correct-balance-date', '2026-12-10');
        await wait(fixture);

        expect(service.previewCorrection).toHaveBeenLastCalledWith('a1', {
          statedBalance: '12.50',
          asOf: '2026-12-10',
        });
        const shown = dialog(fixture).textContent ?? '';
        expect(shown).toContain('Correction: £512.50 less owed');
        expect(shown).toContain('Today it will be £20.00 in credit.');
      });

      it('reads a typed minus as the app’s own sign: -400 on a card is 400 owed', async () => {
        const fixture = await render({ accounts: [NORTHBANK] });
        service.previewCorrection.mockReturnValue(of(CARD_PREVIEW));
        await open(fixture);
        side(fixture, 'Card owes me').click();
        await settle(fixture);
        typeInto(dialog(fixture), '#correct-balance-stated', '-400');
        typeInto(dialog(fixture), '#correct-balance-date', '2026-12-10');
        await wait(fixture);

        const box = dialog(fixture).querySelector<HTMLInputElement>('#correct-balance-stated');
        expect(box?.value).toBe('400');
        expect(sideChosen(fixture)).toBe('I owe this');
        expect(service.previewCorrection).toHaveBeenLastCalledWith('a1', {
          statedBalance: '-400',
          asOf: '2026-12-10',
        });
      });
    });

    it('records an overdrawn account as negative, chosen or typed', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      service.previewCorrection.mockReturnValue(of(PREVIEW));
      await open(fixture);

      expect(dialog(fixture).textContent).toContain('Balance at the bank');
      expect(sideChosen(fixture)).toBe('Money in it');
      side(fixture, 'Below zero (overdrawn)').click();
      await settle(fixture);
      typeInto(dialog(fixture), '#correct-balance-stated', '80');
      typeInto(dialog(fixture), '#correct-balance-date', '2026-12-10');
      await wait(fixture);
      expect(service.previewCorrection).toHaveBeenLastCalledWith('a2', {
        statedBalance: '-80',
        asOf: '2026-12-10',
      });

      side(fixture, 'Money in it').click();

      await settle(fixture);
      typeInto(dialog(fixture), '#correct-balance-stated', '-75');
      await wait(fixture);
      expect(sideChosen(fixture)).toBe('Below zero (overdrawn)');
      expect(service.previewCorrection).toHaveBeenLastCalledWith('a2', {
        statedBalance: '-75',
        asOf: '2026-12-10',
      });
    });

    it('does not ask the server about a date after today', async () => {
      const fixture = await render({ accounts: [SAVINGS] });
      await open(fixture);
      typeInto(dialog(fixture), '#correct-balance-stated', '10');
      typeInto(dialog(fixture), '#correct-balance-date', '2999-01-01');
      await wait(fixture);

      expect(service.previewCorrection).not.toHaveBeenCalled();
    });
  });
  describe('card usage (#64)', () => {
    const CITI: Account = {
      ...NORTHBANK,
      id: 'a3',
      name: 'Citi',
      lastFour: null,
      balance: '-100.0000',
    };
    const used = (owed: string, limit: string, available: string, ratio: string): CreditUsage => ({
      currency: 'GBP',
      owed,
      creditLimit: limit,
      available,
      utilization: ratio,
      level: 'NONE',
      levelPercent: null,
    });
    const CHASE_USED = used('425.5000', '2000.0000', '1574.5000', '0.2128');
    const CITI_USED = used('100.0000', '1000.0000', '900.0000', '0.1000');
    const thresholds = { warningsOn: true, notePercent: 30, warningPercent: 50, highPercent: 90 };

    it('shows each card’s usage and, with two cards, the household’s figure', async () => {
      const fixture = await render({
        accounts: [CITI, NORTHBANK, SAVINGS],
        usage: {
          thresholds,
          cards: [
            { accountId: 'a1', archived: false, usage: CHASE_USED },
            { accountId: 'a3', archived: false, usage: CITI_USED },
          ],
          totals: [
            {
              usage: used('525.5000', '3000.0000', '2474.5000', '0.1752'),
              cardCount: 2,
            },
          ],
        },
      });

      expect(text(fixture)).toContain('21% used');
      expect(text(fixture)).toContain('£1,574.50 available');
      expect(text(fixture)).toContain(
        'Cards with a limit: 18% used of £3,000.00, £2,474.50 available',
      );
      expect(root(fixture).querySelectorAll('[role="meter"]')).toHaveLength(2);
      expect(root(fixture).querySelector('[role="meter"]')?.getAttribute('aria-label')).toContain(
        'credit used',
      );
    });

    it('shows nothing new for a server that has no usage', async () => {
      const behind = await render();
      expect(root(behind).querySelector('[role="meter"]')).toBeNull();
    });

    it('shows nothing new when no card has a limit', async () => {
      const noLimit = await render({ usage: { thresholds, cards: [], totals: [] } });
      expect(root(noLimit).querySelector('[role="meter"]')).toBeNull();
      expect(text(noLimit)).not.toContain('Cards with a limit');
    });

    it('gives one card its usage and no household figure, which would only repeat it', async () => {
      const fixture = await render({
        usage: {
          thresholds,
          cards: [{ accountId: 'a1', archived: false, usage: CHASE_USED }],
          totals: [{ usage: CHASE_USED, cardCount: 1 }],
        },
      });

      expect(text(fixture)).toContain('21% used');
      expect(text(fixture)).not.toContain('Cards with a limit');
    });
  });
});
