import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, Type } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth.service';
import { apiErrorInterceptor } from '../../core/http.interceptors';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../testing/helpers';
import { BankBalanceNoteComponent } from './components/balance-note.component';
import { BankConnection, BankGap, BankStatus, ProviderList } from './data/bank.models';
import { choiceFor, enableFor, linkForm, plainAmount } from './data/link-form';
import { syncBlockedBy } from './data/bank-text';
import { Account } from '../accounts/data/account.models';
import { CONNECTION, LINK, PROVIDER_LIST, page, pendingRows } from './bank-testing';
import { BankConnectionsPage } from './pages/connections.page';
import { LinkAccountsPage } from './pages/link-accounts.page';

@Component({ template: '' })
class Blank {}

const STATUS: BankStatus = {
  configured: true,
  acknowledged: true,
  acknowledgementVersion: 1,
  needsYou: 0,
};

const as = (role: 'OWNER' | 'MEMBER' | 'VIEWER') => ({
  ...OWNER,
  instanceAdmin: role === 'OWNER',
  household: { ...OWNER_MEMBERSHIP, role },
});

function setup<T>(
  component: Type<T>,
  role: 'OWNER' | 'MEMBER' | 'VIEWER' = 'OWNER',
  params: Record<string, string> = {},
  user = as(role),
) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([apiErrorInterceptor])),
      provideHttpClientTesting(),
      provideRouter([{ path: '**', component: Blank }]),
      { provide: AuthService, useValue: fakeAuth(user) },
      {
        provide: ActivatedRoute,
        useValue: {
          snapshot: { paramMap: convertToParamMap(params), queryParamMap: convertToParamMap({}) },
        },
      },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(component);
  return { fixture, http, root: fixture.nativeElement as HTMLElement };
}

async function connections(
  role: 'OWNER' | 'MEMBER' | 'VIEWER' = 'OWNER',
  status: Partial<BankStatus> = {},
  list: BankConnection[] = [CONNECTION],
  user = as(role),
  accounts: readonly Account[] = [],
) {
  const made = setup(BankConnectionsPage, role, {}, user);
  await settle(made.fixture);
  made.http.expectOne('/api/bank-connections/status').flush({ ...STATUS, ...status });
  made.http.expectOne((r) => r.url === '/api/bank-connections').flush(page(list));
  await settle(made.fixture);
  made.http.match((r) => r.url === '/api/accounts').forEach((r) => r.flush(page(accounts)));
  await settle(made.fixture);
  return made;
}

function account(overrides: Partial<Account>): Account {
  return {
    id: 'h1',
    name: 'Travel Card',
    lastFour: null,
    type: 'CREDIT_CARD',
    currency: 'USD',
    openingBalance: '0.0000',
    balance: '-120.0000',
    archived: false,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    version: 0,
    ...overrides,
  };
}

const names = (root: HTMLElement) =>
  Array.from(root.querySelectorAll('button, a.btn')).map((b) =>
    b.textContent?.replace(/\s+/g, ' ').trim(),
  );

describe('Bank connections page', () => {
  it('without a usable key tells the administrator why and offers only Disconnect', async () => {
    const { root } = await connections('OWNER', { configured: false });
    expect(root.querySelector('[data-testid="bank-no-key"]')?.textContent?.trim()).toBe(
      'Bank connections can’t be used until this server can make its key; its log says why.',
    );
    expect(root.textContent).not.toContain('BUDGETOWL_CONNECTIONS_KEY');
    expect(root.textContent).not.toContain('.env');
    expect(names(root)).toEqual(['Disconnect']);
    expect(root.querySelector('input[type="password"]')).toBeNull();
  });

  it.each(['MEMBER', 'VIEWER'] as const)('tells a %s to ask, with no command', async (role) => {
    const { root } = await connections(role, { configured: false }, []);
    expect(root.textContent).toContain(
      'Bank connections are off until whoever runs your server turns them on.',
    );
    expect(root.textContent).not.toContain('upgrade.sh');
  });

  describe('switched off in Admin (#158)', () => {
    it('says so in one sentence, naming Admin, and offers only Disconnect', async () => {
      const { root } = await connections('OWNER', { enabled: false });
      const off = root.querySelector('[data-testid="bank-switched-off"]');
      expect(off?.textContent?.trim()).toBe(
        'Bank connections are off until you turn them on in Admin.',
      );
      expect(off?.querySelectorAll('a, button')).toHaveLength(0);
      expect(names(root)).toEqual(['Disconnect']);
      expect(root.querySelector('input[type="password"]')).toBeNull();
      expect(root.textContent).not.toContain('Everyone in your household sees everything');
    });

    it('still lists what is already connected', async () => {
      const { root } = await connections('OWNER', { enabled: false });
      expect(root.querySelectorAll('app-bank-connection-card')).toHaveLength(1);
    });

    it('tells an owner who does not run the server to ask', async () => {
      const { root } = await connections('OWNER', { enabled: false }, [], {
        ...as('OWNER'),
        instanceAdmin: false,
      });
      expect(root.querySelector('[data-testid="bank-switched-off"]')?.textContent?.trim()).toBe(
        'Bank connections are off until whoever runs your server turns them on.',
      );
      expect(root.querySelector('input[type="password"]')).toBeNull();
    });

    it.each(['MEMBER', 'VIEWER'] as const)('gives a %s nothing to press', async (role) => {
      const { root } = await connections(role, { enabled: false });
      expect(root.textContent).toContain('until whoever runs your server turns them on');
      expect(names(root)).toEqual([]);
    });

    it('asks for the acknowledgement once it is back on', async () => {
      const { root } = await connections('OWNER', { enabled: true, acknowledged: false }, []);
      expect(root.querySelector('[data-testid="bank-switched-off"]')).toBeNull();
      expect(root.textContent).toContain('Everyone in your household sees everything');
    });
  });

  it('reads a server older than the switch, which sends none, as on', async () => {
    const { root } = await connections('OWNER', { enabled: undefined }, []);
    expect(root.querySelector('[data-testid="bank-switched-off"]')).toBeNull();
    expect(root.querySelector('input[type="password"]')).not.toBeNull();
  });

  describe('a bank gone quiet (#184, rule 33f)', () => {
    const quietLine = (root: HTMLElement) =>
      root
        .querySelector('[data-testid="bank-link-status"]')
        ?.textContent?.replace(/\s+/g, ' ')
        .trim();

    it.each(['OWNER', 'VIEWER'] as const)('tells a %s, on the quiet link', async (role) => {
      const quiet = { ...LINK, quietSince: '2026-08-18T12:00:00Z', leftOutRows: 2, pendingRows: 1 };
      const { root } = await connections(role, {}, [{ ...CONNECTION, links: [quiet] }]);
      expect(quietLine(root)).toBe(
        "Demo Bank hasn't sent anything new since Aug 18, 2026. " +
          'You may need to sign in again at SimpleFIN Bridge.',
      );
      // Nothing else new on this page.
      expect(root.textContent).not.toContain('left out');
      expect(root.textContent).not.toContain('pending');
    });

    it('says nothing when the link is not quiet, or the server is a release behind', async () => {
      const { root } = await connections('OWNER', {}, [
        {
          ...CONNECTION,
          links: [
            { ...LINK, quietSince: null },
            { ...LINK, id: 'l2' },
          ],
        },
      ]);
      expect(root.querySelector('[data-testid="bank-link-status"]')).toBeNull();
    });
  });

  it('asks an owner to accept the notice before the first connect', async () => {
    const { fixture, http, root } = await connections('OWNER', { acknowledged: false }, []);
    expect(root.textContent).toContain('Everyone in your household sees everything');
    expect(root.querySelector('input[type="password"]')).toBeNull();

    root.querySelector<HTMLInputElement>('input[type="checkbox"]')?.click();
    await settle(fixture);
    buttonNamed(root, 'Continue').click();
    const request = http.expectOne('/api/bank-connections/acknowledgement');
    expect(request.request.body).toEqual({ textVersion: 1 });
    request.flush(STATUS);
    await settle(fixture);
    expect(root.querySelector('input[type="password"]')).not.toBeNull();
  });

  it('clears the setup token once it is sent, even when it is refused', async () => {
    const { fixture, http, root } = await connections('OWNER', {}, []);
    type(root, 'input[type="password"]', 'dG9rZW4=');
    buttonNamed(root, 'Connect').click();
    const request = http.expectOne('/api/bank-connections');
    expect(request.request.body).toEqual({ setupToken: 'dG9rZW4=' });
    expect(request.request.headers.has('Idempotency-Key')).toBe(false);
    request.flush({ code: 'setup-token-rejected' }, { status: 422, statusText: 'Unprocessable' });
    await settle(fixture);
    expect(root.querySelector<HTMLInputElement>('input[type="password"]')?.value).toBe('');
    expect(root.textContent).toContain('That setup token was not accepted');
  });

  it('warns before replacing a connection somebody else made', async () => {
    const { fixture, root } = await connections('OWNER', {}, [{ ...CONNECTION, mine: false }]);
    buttonNamed(root, 'Reconnect').click();
    await settle(fixture);
    expect(root.textContent).toContain('replaces their SimpleFIN connection with yours');
    expect(root.querySelector('input[type="password"]')).toBeNull();
    buttonNamed(root.querySelector('dialog') as HTMLElement, 'Reconnect').click();
    await settle(fixture);
    expect(root.querySelector('input[type="password"]')).not.toBeNull();
  });

  it('gives a member Check now and a viewer nothing to press', async () => {
    const member = await connections('MEMBER');
    expect(names(member.root)).toEqual(['Check now']);
    TestBed.resetTestingModule();
    const viewer = await connections('VIEWER');
    expect(names(viewer.root)).toEqual([]);
  });

  it('gives an owner Link another bank, Check now, Disconnect and Link more accounts', async () => {
    const { root } = await connections('OWNER');
    expect(names(root)).toEqual([
      'Link another bank',
      'Check now',
      'Reconnect',
      'Disconnect',
      'Link more accounts',
    ]);
    expect(root.textContent).toContain('Bank links are optional. Everything works by hand too.');
  });

  it('never asks SimpleFIN for its account list on load: that spends the request budget', async () => {
    const { http } = await connections('OWNER');
    expect(http.match((r) => r.url.includes('provider-accounts'))).toHaveLength(0);
  });

  it('names the bridge, and says it is your own and read-only', async () => {
    const { root } = await connections('VIEWER');
    expect(root.querySelector('h2')?.textContent?.trim()).toBe('SimpleFIN Bridge');
    expect(root.textContent).toContain('Your own SimpleFIN account · read-only');
  });

  it.each([
    ['OK', 'working', 'positive', 'Working'],
    ['SUSPENDED', 'paused', 'warning', 'Paused'],
    ['PROVIDER_DOWN', 'failing', 'negative', "Can't reach the bank"],
    ['NEEDS_RECONNECT', 'failing', 'negative', "Can't reach the bank"],
    ['PARTIAL', 'failing', 'negative', "Can't reach the bank"],
  ] as const)('shows a %s connection as %s', async (status, chip, tone, words) => {
    const { root } = await connections('VIEWER', {}, [{ ...CONNECTION, status }]);
    const tag = root.querySelector('[data-testid="bank-status"]');
    expect(tag?.getAttribute('data-chip')).toBe(chip);
    expect(tag?.getAttribute('data-tone')).toBe(tone);
    expect(tag?.textContent?.trim()).toBe(words);
  });

  it('says why it is paused, and why the bank cannot be reached', async () => {
    const paused = await connections('VIEWER', {}, [
      { ...CONNECTION, status: 'SUSPENDED', suspendReason: 'RESTORED' },
    ]);
    expect(paused.root.textContent).toContain('Paused after a restore.');
    TestBed.resetTestingModule();
    const failing = await connections('VIEWER', {}, [
      {
        ...CONNECTION,
        status: 'PROVIDER_DOWN',
        lastFailure: { reason: 'UNREACHABLE', httpStatus: null },
      },
    ]);
    expect(failing.root.textContent).toContain(
      'Last attempt failed: SimpleFIN could not be reached.',
    );
  });

  it('holds Check now before any refusal, with the server’s reason and time', async () => {
    const { root } = await connections('OWNER', {}, [
      {
        ...CONNECTION,
        syncNowBlockedReason: 'rate-limited',
        syncNowAllowedAt: '2099-08-20T12:00:00Z',
      },
    ]);
    expect(buttonNamed(root, 'Check now').disabled).toBe(true);
    expect(root.textContent).toContain('15 minutes apart. Next: Aug');
  });

  it('confirms before Disconnect, and sends nothing until it is confirmed', async () => {
    const { fixture, http, root } = await connections('OWNER');
    buttonNamed(root, 'Disconnect').click();
    await settle(fixture);
    expect(root.querySelector('dialog')).not.toBeNull();
    expect(http.match((r) => r.method === 'DELETE')).toHaveLength(0);
  });

  it('says when the bank was last checked, when next, and how fresh its own data is', async () => {
    const { root } = await connections('VIEWER', {}, [
      {
        ...CONNECTION,
        lastSyncAt: '2026-08-20T15:12:00Z',
        nextCheckAt: '2026-08-20T21:15:00Z',
      },
    ]);
    const facts = Array.from(root.querySelectorAll('.fact')).map((fact) =>
      Array.from(fact.children)
        .map((part) => part.textContent?.trim())
        .join(' '),
    );
    expect(facts[0]).toMatch(/^Last checked Aug 20, 2026, /);
    expect(facts[1]).toMatch(/^Next check Aug 20, 2026, around /);
    expect(facts[2]).toBe("Your bank's own data As of Aug 20, 2026 Banks often lag a day.");
  });

  it('reads nextSyncAt first, says the schedule in words when neither is sent, and none when none', async () => {
    const both = await connections('VIEWER', {}, [
      { ...CONNECTION, nextSyncAt: null, nextCheckAt: '2026-08-20T21:15:00Z' },
    ]);
    expect(both.root.querySelector('[data-testid="bank-next-check"]')).toBeNull();
    TestBed.resetTestingModule();
    const older = await connections('VIEWER', {}, [{ ...CONNECTION }]);
    expect(older.root.querySelector('[data-testid="bank-next-check"]')?.textContent).toContain(
      'About every 6 hours',
    );
    TestBed.resetTestingModule();
    const none = await connections('VIEWER', {}, [{ ...CONNECTION, nextCheckAt: null }]);
    expect(none.root.querySelector('[data-testid="bank-next-check"]')).toBeNull();
  });

  it('lists the accounts from this bank, each linked, with a flag as a warning', async () => {
    const { root } = await connections('VIEWER', {}, [
      {
        ...CONNECTION,
        links: [{ ...LINK, flag: 'MISSING' }],
        investments: [
          {
            id: 'i1',
            assetId: 's1',
            assetName: 'Brokerage',
            bankName: 'Demo Bank',
            bankAccountName: 'Brokerage (9)',
            createdAsset: false,
            flag: null,
            bankValue: '10.0000',
            currency: 'USD',
            valueAsOf: null,
            holdingsRead: 0,
            holdingsSkipped: 0,
          },
        ],
      },
    ]);
    const rows = Array.from(root.querySelectorAll('.rows .row')).map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toEqual([
      'Checking Linked · new transactions come in SimpleFIN no longer returns this account. Linked',
      'Brokerage Linked · value only Linked',
    ]);
    expect(root.querySelector('app-chip[data-tone="warning"]')?.textContent).toContain(
      'no longer returns',
    );
  });

  describe('Kept by hand', () => {
    const ACCOUNTS = [
      account({ id: 'h1', name: 'Travel Card', type: 'CREDIT_CARD', lastActivityOn: '2026-08-09' }),
      account({ id: 'h2', name: 'Berlin Savings', type: 'SAVINGS' }),
      account({ id: 'h3', name: 'Linked one', type: 'CHECKING', bank: { openQuestions: 0 } }),
      account({ id: 'h4', name: 'Old one', type: 'CASH', archived: true }),
    ];

    it('lists the open accounts no bank keeps, with Import for a card and Update for savings', async () => {
      const { root } = await connections('MEMBER', {}, [CONNECTION], as('MEMBER'), ACCOUNTS);
      const section = root.querySelector('app-kept-by-hand')!;
      expect(section.querySelector('h2')?.textContent).toContain('Kept by hand');
      const rows = Array.from(section.querySelectorAll('.row')).map((row) =>
        row.textContent?.replace(/\s+/g, ' ').trim(),
      );
      expect(rows).toEqual([
        'Travel Card Last updated Aug 9, 2026 Import Travel Card',
        'Berlin Savings Update the balance Berlin Savings',
      ]);
      expect(section.querySelector('a')?.getAttribute('href')).toBe('/import?accountId=h1');
    });

    it('opens Correct balance for Update the balance', async () => {
      const { fixture, root } = await connections('OWNER', {}, [CONNECTION], as('OWNER'), ACCOUNTS);
      buttonNamed(root, 'Update the balance Berlin Savings').click();
      await settle(fixture);
      expect(root.querySelector('app-correct-balance')).not.toBeNull();
    });

    it('gives a VIEWER the list and nothing to press', async () => {
      const { root } = await connections('VIEWER', {}, [CONNECTION], as('VIEWER'), ACCOUNTS);
      expect(root.querySelector('app-kept-by-hand')?.textContent).toContain('Berlin Savings');
      expect(names(root)).toEqual([]);
    });
  });

  it('says to update a server that has no bank connections', async () => {
    const { fixture, http, root } = setup(BankConnectionsPage);
    await settle(fixture);
    const gone = { code: 'request-rejected' };
    http
      .expectOne('/api/bank-connections/status')
      .flush(gone, { status: 404, statusText: 'Not Found' });
    http.expectOne((r) => r.url === '/api/bank-connections');
    await settle(fixture);
    expect(root.textContent).toContain('Update your Nightjar Budget server');
  });
});

describe('sync blocked', () => {
  it.each([
    ['SUSPENDED', 'bank.syncBlocked.suspended'],
    ['KEY_UNAVAILABLE', 'bank.syncBlocked.key'],
    ['NEEDS_RECONNECT', 'bank.syncBlocked.reconnect'],
    ['RATE_LIMITED', 'bank.syncBlocked.limited'],
    ['PROVIDER_DOWN', null],
  ] as const)('%s', (status, reason) => {
    expect(syncBlockedBy({ ...CONNECTION, status })).toBe(reason);
  });

  it.each([
    ['sync-in-progress', 'bank.syncBlocked.inProgress'],
    ['connection-suspended', 'bank.syncBlocked.suspended'],
    ['connections-not-configured', 'bank.syncBlocked.key'],
    ['bank-connections-off', 'bank.syncBlocked.off'],
    ['rate-limited', 'bank.syncBlocked.limited'],
  ] as const)('takes the server’s %s', (syncNowBlockedReason, reason) => {
    expect(syncBlockedBy({ ...CONNECTION, syncNowBlockedReason })).toBe(reason);
  });

  it('needs a link', () => {
    expect(syncBlockedBy({ ...CONNECTION, links: [] })).toBe('bank.syncBlocked.noLinks');
  });
});

describe('link choices', () => {
  const account = PROVIDER_LIST.accounts[0];
  const linked = {
    ...account,
    linkId: 'l1',
    linkedAccountId: 'a1',
    syncFrom: '2026-08-01',
  };

  it('starts at Don’t sync and sends nothing for an account left alone', () => {
    const form = linkForm(account);
    enableFor(form);
    expect(form.controls.action.value).toBe('SKIP');
    expect(choiceFor(account, form, false)).toBeNull();
  });

  it('sends a new account with its opening balance as a string', () => {
    const form = linkForm(account);
    form.patchValue({ action: 'CREATE', type: 'SAVINGS' });
    enableFor(form);
    expect(choiceFor(account, form, false)).toEqual({
      accountKey: 'k1',
      action: 'CREATE',
      name: 'Checking',
      type: 'SAVINGS',
      openingBalance: '250.50',
    });
  });

  it('prefills a card the bank shows below zero as the app’s signed value, owed', () => {
    const card = { ...account, balance: '-523.1000' };
    const form = linkForm(card);
    form.patchValue({ action: 'CREATE', type: 'CREDIT_CARD' });
    enableFor(form);
    expect(choiceFor(card, form, false)).toMatchObject({ openingBalance: '-523.10' });
  });

  it('sends nothing for an unchanged link, the date when moved, and SKIP to unlink', () => {
    const form = linkForm(linked);
    enableFor(form);
    expect(choiceFor(linked, form, false)).toBeNull();
    form.controls.syncFrom.setValue('2026-07-01');
    expect(choiceFor(linked, form, false)).toMatchObject({ syncFrom: '2026-07-01' });
    expect(choiceFor(linked, form, true)).toBeNull();
    form.controls.action.setValue('SKIP');
    expect(choiceFor(linked, form, false)).toEqual({ accountKey: 'k1', action: 'SKIP' });
  });

  it('asks to move rows only when relinking', () => {
    const form = linkForm(linked);
    form.patchValue({ accountId: 'a2', move: true });
    enableFor(form);
    expect(choiceFor(linked, form, false)).toMatchObject({ accountId: 'a2', moveSyncedRows: true });
  });

  it('trims trailing zeros past two places', () => {
    expect(plainAmount('1234.5000')).toBe('1234.50');
    expect(plainAmount('1.2345')).toBe('1.2345');
    expect(plainAmount('-7.0000')).toBe('-7.00');
  });
});

describe('Link accounts page', () => {
  async function open(role: 'OWNER' | 'MEMBER' = 'OWNER', list: ProviderList = PROVIDER_LIST) {
    const made = setup(LinkAccountsPage, role, { id: 'c1' });
    await settle(made.fixture);
    if (role === 'OWNER') {
      made.http
        .expectOne((r) => r.url === '/api/bank-connections')
        .flush(page([{ ...CONNECTION, links: [] }]));
      await settle(made.fixture);
      made.http.expectOne('/api/bank-connections/c1/provider-accounts').flush(list);
      await settle(made.fixture);
    }
    return made;
  }

  /** Picks [value] in the card's one "Use it as" dropdown (0.8.0). */
  const choose = async (fixture: ComponentFixture<unknown>, card: Element, value: string) => {
    const select = card.querySelector<HTMLSelectElement>('select[id$="-action"]');
    if (!select) {
      throw new Error('no Use it as');
    }
    select.value = value;
    select.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(fixture);
  };

  it('does not offer one account to two bank accounts, or another currency', async () => {
    const { fixture, root } = await open();
    const cards = root.querySelectorAll('app-bank-link-card');
    await choose(fixture, cards[0], 'LINK');
    await choose(fixture, cards[1], 'LINK');
    const options = (index: number) =>
      Array.from(cards[index].querySelectorAll('select[id$="-account"] option')).map((o) =>
        o.textContent?.trim(),
      );
    expect(options(0)).toContain('Checking');
    expect(options(1)).toEqual(['Choose an account', 'Rainy day']);
    // A currency Nightjar Budget does not hold: only the sentence, no choice at all.
    expect(cards[2].querySelector('select')).toBeNull();
    expect(cards[2].querySelector('input[type="radio"]')).toBeNull();
    expect(cards[2].textContent).toContain("Nightjar Budget doesn't hold this currency.");
  });

  it('saves only what changed, with the default sync-from date', async () => {
    const { fixture, http, root } = await open();
    const card = root.querySelectorAll('app-bank-link-card')[0];
    expect(buttonNamed(root, 'Save links').disabled).toBe(true);
    await choose(fixture, card, 'LINK');
    buttonNamed(root, 'Save links').click();
    const request = http.expectOne('/api/bank-connections/c1/links');
    expect(request.request.body).toEqual({
      links: [{ accountKey: 'k1', action: 'LINK', accountId: 'a1', syncFrom: '2026-08-11' }],
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    request.flush({ connection: CONNECTION, moved: 0, notMoved: [], notMovedRows: [] });
    await settle(fixture);
    expect(navigate).toHaveBeenCalledWith(['/bank-connections'], { queryParams: { saved: 1 } });
  });

  it('stays and lists the rows a move left behind, with why', async () => {
    const { fixture, http, root } = await open();
    await choose(fixture, root.querySelectorAll('app-bank-link-card')[0], 'LINK');
    buttonNamed(root, 'Save links').click();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const row = {
      id: 't1',
      date: '2026-08-02',
      payee: 'Hardware Store',
      amount: '-9.5000',
      currency: 'USD',
      reason: 'RECONCILED',
    };
    http
      .expectOne('/api/bank-connections/c1/links')
      .flush({ connection: CONNECTION, moved: 1, notMoved: ['t1'], notMovedRows: [row] });
    await settle(fixture);
    expect(root.textContent).toContain('Hardware Store');
    expect(root.textContent).toContain('Already reconciled');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('puts a refused Sync from under its own field, with the earliest date', async () => {
    const { fixture, http, root } = await open();
    await choose(fixture, root.querySelectorAll('app-bank-link-card')[0], 'LINK');
    buttonNamed(root, 'Save links').click();
    http.expectOne('/api/bank-connections/c1/links').flush(
      {
        code: 'sync-from-before-opening',
        params: { field: 'syncFrom', openedFromBankOn: '2026-08-25' },
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle(fixture);
    const card = root.querySelectorAll('app-bank-link-card')[0];
    expect(card.querySelector('[role="alert"]')?.textContent).toContain('Choose Aug 25, 2026');
    expect(card.querySelector('input[type="date"]')?.getAttribute('aria-invalid')).toBe('true');
  });

  describe('a new account’s opening balance, as a figure and a side (#147)', () => {
    /** One bank account, with the balance the bank gives for it. */
    const listWith = (balance: string | null): ProviderList => ({
      ...PROVIDER_LIST,
      accounts: [{ ...PROVIDER_LIST.accounts[1], balance }],
    });

    async function creating(balance: string | null, accountType: string) {
      const made = await open('OWNER', listWith(balance));
      const card = made.root.querySelector('app-bank-link-card') as HTMLElement;
      await choose(made.fixture, card, 'CREATE');
      const select = card.querySelector<HTMLSelectElement>('#bank-link-0-type');
      if (!select) {
        throw new Error('no type');
      }
      select.value = accountType;
      select.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(made.fixture);
      return { ...made, card };
    }

    const box = (card: HTMLElement) =>
      card.querySelector<HTMLInputElement>('#bank-link-0-opening') as HTMLInputElement;
    const sideChosen = (card: HTMLElement) =>
      [...card.querySelectorAll<HTMLLabelElement>('label.two-way-option')]
        .find((label) => label.querySelector<HTMLInputElement>('input')?.checked)
        ?.textContent?.trim();
    const side = async (fixture: ComponentFixture<unknown>, card: HTMLElement, name: string) => {
      const label = [...card.querySelectorAll<HTMLLabelElement>('label.two-way-option')].find(
        (one) => one.textContent?.trim() === name,
      );
      label?.querySelector<HTMLInputElement>('input')?.click();
      await settle(fixture);
    };
    const sent = (http: HttpTestingController) =>
      (http.expectOne('/api/bank-connections/c1/links').request.body as { links: unknown[] })
        .links[0];

    it('reads a card the bank shows below zero as owed, and sends it negative', async () => {
      const { fixture, http, root, card } = await creating('-523.1000', 'CREDIT_CARD');
      expect(card.textContent).toContain('Owed when you started');
      expect(box(card).value).toBe('523.10');
      expect(sideChosen(card)).toBe('I owe this');
      buttonNamed(root, 'Save links').click();
      await settle(fixture);
      expect(sent(http)).toMatchObject({ type: 'CREDIT_CARD', openingBalance: '-523.10' });
    });

    it('sends a card in credit as positive', async () => {
      const { fixture, http, root, card } = await creating('-523.1000', 'CREDIT_CARD');
      await side(fixture, card, 'Card owes me');
      buttonNamed(root, 'Save links').click();
      await settle(fixture);
      expect(sent(http)).toMatchObject({ type: 'CREDIT_CARD', openingBalance: '523.10' });
    });

    it('records an overdrawn checking account as negative, without a minus key', async () => {
      const { fixture, http, root, card } = await creating('250.5000', 'CHECKING');
      expect(card.textContent).toContain('Opening balance');
      expect(sideChosen(card)).toBe('Money in it');
      await side(fixture, card, 'Below zero (overdrawn)');
      buttonNamed(root, 'Save links').click();
      await settle(fixture);
      expect(sent(http)).toMatchObject({ type: 'CHECKING', openingBalance: '-250.50' });
    });

    it('lets the side follow the type when the bank gave no balance', async () => {
      const { fixture, http, root, card } = await creating(null, 'CHECKING');
      type(card, '#bank-link-0-opening', '400');
      await settle(fixture);
      expect(sideChosen(card)).toBe('Money in it');
      const select = card.querySelector<HTMLSelectElement>(
        '#bank-link-0-type',
      ) as HTMLSelectElement;
      select.value = 'CREDIT_CARD';
      select.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      expect(sideChosen(card)).toBe('I owe this');
      buttonNamed(root, 'Save links').click();
      await settle(fixture);
      expect(sent(http)).toMatchObject({ type: 'CREDIT_CARD', openingBalance: '-400' });
    });

    it('reads a typed minus as overdrawn and takes it out of the box', async () => {
      const { fixture, http, root, card } = await creating(null, 'CHECKING');
      type(card, '#bank-link-0-opening', '-80');
      await settle(fixture);
      expect(box(card).value).toBe('80');
      expect(sideChosen(card)).toBe('Below zero (overdrawn)');
      buttonNamed(root, 'Save links').click();
      await settle(fixture);
      expect(sent(http)).toMatchObject({ openingBalance: '-80' });
    });
  });

  it('asks a member’s SimpleFIN nothing', async () => {
    const { http, root } = await open('MEMBER');
    http.expectNone('/api/bank-connections/c1/provider-accounts');
    expect(root.textContent).toContain('Only an owner can link accounts');
  });
});

describe('bank balance note', () => {
  function render(bank: Record<string, unknown>, canWrite = true) {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const fixture = TestBed.createComponent(BankBalanceNoteComponent);
    fixture.componentRef.setInput('bank', { openQuestions: 0, ...bank });
    fixture.componentRef.setInput('accountId', 'a1');
    fixture.componentRef.setInput('currency', 'USD');
    fixture.componentRef.setInput('name', 'Checking');
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.detectChanges();
    return {
      fixture,
      http: TestBed.inject(HttpTestingController),
      root: fixture.nativeElement as HTMLElement,
    };
  }

  const differing = {
    balance: LINK.bankBalance,
    asOfDate: '2026-08-20',
    ledgerBalance: '90.0000',
    difference: '10.0000',
  };

  const GAP: BankGap = {
    currency: 'USD',
    bankBalance: '100.0000',
    asOf: '2026-08-20T06:00:00Z',
    asOfDate: '2026-08-20',
    ledgerBalance: '90.0000',
    difference: '10.0000',
    openQuestions: 0,
    notAtBank: {
      count: 1,
      total: '-10.0000',
      entries: [
        { transactionId: 't9', date: '2026-08-19', amount: '-10.0000', payeeName: 'Diner' },
      ],
    },
    later: { count: 0, total: '0.0000', entries: [] },
    unexplained: '0.0000',
  };

  const text = (root: HTMLElement) => root.textContent?.replace(/\s+/g, ' ') ?? '';
  const correct = (root: HTMLElement) =>
    Array.from(root.querySelectorAll('button')).find((b) =>
      b.textContent?.includes("Use the bank's balance"),
    );

  it('says both figures on one line, and offers the correction under the reasons', async () => {
    const { fixture, http, root } = render(differing);
    expect(text(root)).toContain('Your bank says $100.00, which is $10.00 more.');
    expect(text(root)).not.toContain('Bank balance');
    // Not one more button on the row: it sits in the opened list (0.8.0).
    const region = root.querySelector<HTMLElement>('.gap');
    expect(region?.hidden).toBe(true);
    expect(correct(root)).toBeUndefined();

    buttonNamed(root, 'Your bank says $100.00, which is $10.00 more.').click();
    await settle(fixture);
    http.expectOne('/api/accounts/a1/bank-gap').flush(GAP);
    await settle(fixture);
    expect(region?.hidden).toBe(false);
    const whole = Array.from(region?.querySelectorAll('p') ?? []).find((p) =>
      p.textContent?.includes("That's the whole difference."),
    );
    const button = correct(root);
    expect(button).toBeDefined();
    expect(region?.contains(button!)).toBe(true);
    expect(whole!.compareDocumentPosition(button!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('lists what the bank has not matched yet when the line is opened', async () => {
    const { fixture, http, root } = render(differing, false);
    const line = buttonNamed(root, 'Your bank says $100.00, which is $10.00 more.');
    expect(line.getAttribute('aria-expanded')).toBe('false');

    line.click();
    await settle(fixture);
    http.expectOne('/api/accounts/a1/bank-gap').flush(GAP);
    await settle(fixture);

    expect(line.getAttribute('aria-expanded')).toBe('true');
    expect(text(root)).toContain("1 charge you have isn't at the bank yet.");
    expect(text(root)).toContain('Diner');
    expect(text(root)).toContain('-$10.00');
    expect(text(root)).toContain("That's the whole difference.");
    const link = root.querySelector<HTMLAnchorElement>('a.entry');
    expect(link?.getAttribute('href')).toBe('/transactions?transaction=t9');
    // A viewer reads it all and is offered no correction.
    expect(correct(root)).toBeUndefined();
  });

  it('says what the entries do not explain, and what came after the bank date', async () => {
    const { fixture, http, root } = render(differing);
    buttonNamed(root, 'Your bank says $100.00, which is $10.00 more.').click();
    await settle(fixture);
    http.expectOne('/api/accounts/a1/bank-gap').flush({
      ...GAP,
      unexplained: '4.0000',
      later: {
        count: 3,
        total: '-6.0000',
        entries: [{ transactionId: 't8', date: '2026-08-21', amount: '-6.0000', payeeName: null }],
      },
    });
    await settle(fixture);

    expect(text(root)).toContain("These don't explain $4.00 of it.");
    expect(text(root)).toContain('Entered after');
    expect(text(root)).toContain('And 2 more in Transactions.');
  });

  it('hides the line when they agree or the bank has sent no balance', () => {
    const agree = render({
      ...differing,
      difference: '0.0000',
      lastSyncedAt: '2026-08-20T06:00:00Z',
    }).root;
    expect(text(agree)).not.toContain('Your bank says');
    // They agree: when the bank was last reached says all there is to say (0.8.0, #174).
    expect(text(agree)).not.toContain('Bank balance');
    expect(text(agree)).toContain('Checked with your bank on Aug 20, 2026');
    expect(correct(agree)).toBeUndefined();
    TestBed.resetTestingModule();
    // A server a release behind sends no figure of ours to compare: the bank's is still said.
    const older = render({ balance: LINK.bankBalance, asOfDate: '2026-08-20' }).root;
    expect(text(older)).toContain('Bank balance');
    TestBed.resetTestingModule();
    expect(text(render({ openQuestions: 0 }).root)).not.toContain('Your bank says');
  });

  it('says the day of the bank balance apart from when the bank was last reached (#174)', () => {
    const older = render({
      ...differing,
      asOfDate: '2026-08-18',
      lastSyncedAt: '2026-08-20T06:00:00Z',
      checkFailing: false,
    }).root;
    expect(text(older)).toContain("Your bank's latest figure is from Aug 18, 2026");
    expect(text(older)).toContain('Checked with your bank on Aug 20, 2026');
    TestBed.resetTestingModule();
    // Checked the same day as the figure: one line, not two.
    const same = render({
      ...differing,
      asOfDate: '2026-08-20',
      lastSyncedAt: '2026-08-20T12:00:00',
      checkFailing: false,
    }).root;
    expect(text(same)).not.toContain('latest figure');
    expect(text(same)).toContain('Checked with your bank');
  });

  it('says plainly when the bank cannot be reached (#174)', () => {
    const failing = render({
      ...differing,
      lastSyncedAt: '2026-08-18T06:00:00Z',
      checkFailing: true,
    }).root;
    expect(text(failing)).toContain("Couldn't reach your bank since Aug 18, 2026");
    expect(text(failing)).not.toContain('Checked with your bank');
  });

  it('asks for the questions first and offers no correction before them', () => {
    const asked = render({ ...differing, openQuestions: 2 }).root;
    expect(correct(asked)).toBeUndefined();
    expect(asked.textContent).toContain('Answer the bank questions first');
  });

  describe('the status line and pending at the bank (#184, rules 33g and 32c)', () => {
    const status = (root: HTMLElement) =>
      root.querySelector('[data-testid="bank-status"]')?.textContent?.replace(/\s+/g, ' ').trim();
    const quiet = { quietSince: '2026-08-18T12:00:00Z', bankName: 'Demo Bank' };
    const fresh = {
      newRows: { count: 2, earliest: '2026-08-15', latest: '2026-08-15', buried: false },
    };
    const leftOut = { leftOutRows: 4, syncFrom: '2026-08-01' };

    /** Renders, answering the pending read when the bank holds some. */
    async function shown(bank: Record<string, unknown>, canWrite = true, pending = 0) {
      const made = render(bank, canWrite);
      await settle(made.fixture);
      if (pending > 0) {
        made.http
          .expectOne((r) => r.url === '/api/bank-pending' && r.params.get('accountId') === 'a1')
          .flush(pendingRows(pending));
        await settle(made.fixture);
      }
      return made;
    }

    it('says the first that applies: quiet, then new, then left out, then pending', async () => {
      const all = { pendingCount: 3, ...leftOut, ...fresh };
      let made = await shown({ ...all, ...quiet }, true, 3);
      expect(status(made.root)).toBe(
        "Demo Bank hasn't sent anything new since Aug 18, 2026. " +
          'You may need to sign in again at SimpleFIN Bridge.',
      );
      expect(made.root.querySelectorAll('[data-testid="bank-status"]')).toHaveLength(1);
      TestBed.resetTestingModule();

      made = await shown(all, true, 3);
      expect(status(made.root)).toBe('2 new transactions from your bank');
      const link = made.root.querySelector<HTMLAnchorElement>('[data-testid="bank-status"] a');
      expect(link?.getAttribute('href')).toBe('/transactions?accountId=a1&newFromBank=1');
      expect(text(made.root)).not.toContain('left out');
      TestBed.resetTestingModule();

      made = await shown({ pendingCount: 3, ...leftOut }, true, 3);
      expect(status(made.root)).toBe(
        "4 bank rows from before Aug 1, 2026 were left out because you'd recorded up to then.",
      );
      const change = Array.from(made.root.querySelectorAll('a')).find(
        (a) => a.textContent?.trim() === 'Change Sync from',
      );
      expect(change?.getAttribute('href')).toBe('/bank-connections');
      TestBed.resetTestingModule();

      made = await shown({ pendingCount: 3 }, true, 3);
      expect(status(made.root)).toBe(
        "3 charges pending at the bank. They'll show up here once they post.",
      );
      TestBed.resetTestingModule();

      made = await shown({ pendingCount: 0, leftOutRows: 0, syncFrom: '2026-08-01' });
      expect(status(made.root)).toBeUndefined();
    });

    it('names no bank it was not told, and says one row in the singular', async () => {
      let made = await shown({ quietSince: '2026-08-18T12:00:00Z' });
      expect(status(made.root)).toContain("Your bank hasn't sent anything new since");
      TestBed.resetTestingModule();
      made = await shown({
        newRows: { count: 1, earliest: '2026-08-15', latest: '2026-08-15', buried: false },
      });
      expect(status(made.root)).toBe('1 new transaction from your bank');
      TestBed.resetTestingModule();
      made = await shown({ leftOutRows: 1, syncFrom: '2026-08-01' });
      expect(status(made.root)).toContain('1 bank row from before Aug 1, 2026 was left out');
      TestBed.resetTestingModule();
      made = await shown({ pendingCount: 1 }, true, 1);
      expect(status(made.root)).toBe(
        "1 charge pending at the bank. It'll show up here once it posts.",
      );
    });

    it('says where buried rows were filed, on one day or across several', async () => {
      let made = await shown({ newRows: { ...fresh.newRows, buried: true } });
      expect(text(made.root)).toContain('Filed under Aug 15, 2026, the date the bank gave it.');
      TestBed.resetTestingModule();
      made = await shown({
        newRows: { count: 2, earliest: '2026-08-12', latest: '2026-08-15', buried: true },
      });
      expect(text(made.root)).toContain(
        'Filed under Aug 12, 2026 to Aug 15, 2026, the dates the bank gave them.',
      );
      TestBed.resetTestingModule();
      made = await shown(fresh);
      expect(text(made.root)).not.toContain('Filed under');
    });

    it('shows nothing new for a server a release behind', async () => {
      const { root, http } = await shown(differing);
      expect(status(root)).toBeUndefined();
      expect(root.querySelector('.pending')).toBeNull();
      http.expectNone((r) => r.url === '/api/bank-pending');
    });

    it('lists at most 10 pending charges, muted and not links, and counts the rest', async () => {
      const { root } = await shown({ pendingCount: 12 }, true, 12);
      const section = root.querySelector<HTMLElement>('section.pending');
      expect(section?.textContent).toContain('Pending at the bank');
      expect(section?.querySelectorAll('li')).toHaveLength(10);
      expect(section?.querySelectorAll('a')).toHaveLength(0);
      // The first has no payee: the usual words say so.
      expect(section?.querySelector('li')?.textContent).toContain('No payee');
      expect(section?.textContent).toContain('-$5.00');
      expect(section?.textContent).toContain('And 2 more.');
      expect(section?.textContent).toContain('Not in your balance until they post.');
    });

    it('hides the pending section while the gap is open, and shows it again once closed', async () => {
      const { fixture, http, root } = await shown({ ...differing, pendingCount: 2 }, true, 2);
      expect(root.querySelector('section.pending')).not.toBeNull();
      const line = buttonNamed(root, 'Your bank says $100.00, which is $10.00 more.');
      line.click();
      await settle(fixture);
      http.expectOne('/api/accounts/a1/bank-gap').flush({
        ...GAP,
        pendingAtBank: {
          count: 2,
          total: '-10.0000',
          entries: [{ date: '2026-08-20', amount: '-5.0000', payeeName: 'Fuel' }],
        },
        unexplainedAfterPending: '0.0000',
      });
      await settle(fixture);
      expect(root.querySelector('section.pending')).toBeNull();
      expect(text(root)).not.toContain('Not in your balance until they post.');
      expect(text(root)).toContain('Pending charges explain');
      line.click();
      await settle(fixture);
      expect(root.querySelector('section.pending')).not.toBeNull();
    });

    it('says no "more" when every pending charge is listed', async () => {
      const { root } = await shown({ pendingCount: 3 }, true, 3);
      expect(root.querySelectorAll('section.pending li')).toHaveLength(3);
      expect(text(root)).not.toContain('more.');
    });

    it('gives a viewer every line and the pending list, and no correction', async () => {
      const { fixture, http, root } = await shown(
        { ...differing, pendingCount: 2, ...fresh },
        false,
        2,
      );
      expect(status(root)).toBe('2 new transactions from your bank');
      expect(root.querySelectorAll('section.pending li')).toHaveLength(2);
      buttonNamed(root, 'Your bank says $100.00, which is $10.00 more.').click();
      await settle(fixture);
      http.expectOne('/api/accounts/a1/bank-gap').flush(GAP);
      await settle(fixture);
      expect(correct(root)).toBeUndefined();
    });

    const PENDING_GAP: BankGap = {
      ...GAP,
      difference: '-35.0000',
      unexplained: '-45.0000',
      pendingAtBank: {
        count: 2,
        total: '-45.0000',
        entries: [
          { date: '2026-08-20', amount: '-40.0000', payeeName: 'Fuel' },
          { date: '2026-08-19', amount: '-5.0000', payeeName: null },
        ],
      },
      unexplainedAfterPending: '0.0000',
    };

    async function opened(gap: BankGap, bank: Record<string, unknown> = {}, pending = 0) {
      const made = await shown({ ...differing, ...bank }, true, pending);
      buttonNamed(made.root, 'Your bank says $100.00, which is $10.00 more.').click();
      await settle(made.fixture);
      made.http.expectOne('/api/accounts/a1/bank-gap').flush(gap);
      await settle(made.fixture);
      return made;
    }

    it('counts pending charges among the reasons, and says they are the whole difference', async () => {
      const { root } = await opened(PENDING_GAP);
      const region = root.querySelector<HTMLElement>('.gap')!;
      expect(text(region)).toContain("1 charge you have isn't at the bank yet.");
      expect(text(region)).toContain('Pending at the bank');
      expect(text(region)).toContain('Fuel');
      expect(text(region)).toContain('Pending charges explain -$45.00.');
      expect(text(region)).toContain('Together, these are the whole difference.');
      // One closing line: the older one is not said as well.
      expect(text(region)).not.toContain("That's the whole difference.");
      expect(text(region)).not.toContain("These don't explain");
      // Pending rows have no row to open: only the recorded one is a link.
      expect(region.querySelectorAll('.pending-entries a')).toHaveLength(0);
      expect(region.querySelectorAll('.pending-entries li')).toHaveLength(2);
    });

    it('says what is still unexplained once pending is counted', async () => {
      const { root } = await opened({ ...PENDING_GAP, unexplainedAfterPending: '7.5000' });
      expect(text(root)).toContain('$7.50 is still unexplained.');
      expect(text(root)).not.toContain('Together, these are the whole difference.');
    });

    it('with no recorded row and no pending one, says nothing entered explains it', async () => {
      const { root } = await opened({
        ...GAP,
        notAtBank: { count: 0, total: '0.0000', entries: [] },
        unexplained: '10.0000',
        pendingAtBank: { count: 0, total: '0.0000', entries: [] },
        unexplainedAfterPending: '10.0000',
      });
      expect(text(root)).toContain('Nothing you entered explains it.');
      expect(text(root)).not.toContain('still unexplained');
    });

    it('warns before correcting while charges are pending, and Correct anyway goes on', async () => {
      const { fixture, root } = await opened(PENDING_GAP, { pendingCount: 2 }, 2);
      const asked = vi.fn();
      fixture.componentInstance.correctRequested.subscribe(asked);
      correct(root)!.click();
      await settle(fixture);
      expect(asked).not.toHaveBeenCalled();
      const warning = root.querySelector<HTMLElement>('[data-testid="bank-pending-warning"]')!;
      expect(Array.from(warning.querySelectorAll('p')).map((p) => p.textContent?.trim())).toEqual([
        '2 charges are still pending at the bank.',
        "They'll arrive on their own once they post.",
        'Correcting now would count them twice.',
      ]);
      expect(document.activeElement).toBe(warning);
      buttonNamed(root, 'Correct anyway').click();
      await settle(fixture);
      expect(asked).toHaveBeenCalledTimes(1);
      expect(root.querySelector('[data-testid="bank-pending-warning"]')).toBeNull();
    });

    it('Cancel puts the button back and corrects nothing', async () => {
      const { fixture, root } = await opened(PENDING_GAP, { pendingCount: 2 }, 2);
      const asked = vi.fn();
      fixture.componentInstance.correctRequested.subscribe(asked);
      correct(root)!.click();
      await settle(fixture);
      buttonNamed(root, 'Cancel').click();
      await settle(fixture);
      expect(asked).not.toHaveBeenCalled();
      expect(root.querySelector('[data-testid="bank-pending-warning"]')).toBeNull();
      expect(document.activeElement).toBe(correct(root));
    });

    it('with nothing pending, the bank balance opens Correct balance at once', async () => {
      const { fixture, root } = await opened(GAP, { pendingCount: 0 });
      const asked = vi.fn();
      fixture.componentInstance.correctRequested.subscribe(asked);
      correct(root)!.click();
      await settle(fixture);
      expect(asked).toHaveBeenCalledTimes(1);
      expect(root.querySelector('[data-testid="bank-pending-warning"]')).toBeNull();
    });
  });
});

describe('why SimpleFIN failed (rule 33a)', () => {
  async function failedList(code: string, status = 502) {
    const made = setup(LinkAccountsPage, 'OWNER', { id: 'c1' });
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(page([{ ...CONNECTION, links: [] }]));
    await settle(made.fixture);
    made.http
      .expectOne('/api/bank-connections/c1/provider-accounts')
      .flush({ code }, { status, statusText: 'Bad Gateway' });
    await settle(made.fixture);
    return made;
  }

  it.each([
    [
      'provider-refused',
      'SimpleFIN refused this connection. Get a new setup token and connect again.',
    ],
    [
      'provider-payment-required',
      'SimpleFIN says your subscription needs attention. Check your SimpleFIN account.',
    ],
    ['provider-error', 'SimpleFIN answered with an error. Try again later.'],
    [
      'provider-unreadable',
      "Nightjar couldn't read SimpleFIN's answer. Connect a bank there first, or try later.",
    ],
    [
      'provider-redirected',
      'SimpleFIN sent Nightjar elsewhere. Get a new setup token at beta-bridge.simplefin.org.',
    ],
    ['provider-unavailable', 'SimpleFIN could not be reached. Try again later.'],
  ])('says %s in its own words on Link accounts', async (code, words) => {
    const { root } = await failedList(code);
    expect(root.textContent).toContain(words);
    expect(root.textContent).not.toContain(code);
    expect(buttonNamed(root, 'Try again')).toBeTruthy();
  });

  it('says whose limit stopped it, and when to try again', async () => {
    const ours = await failedList('bank-calls-limited', 429);
    expect(ours.root.textContent).toContain('Nightjar asks SimpleFIN only so often');
    expect(ours.root.textContent).not.toContain('SimpleFIN asked');
    TestBed.resetTestingModule();
    const theirs = await failedList('provider-rate-limited', 429);
    expect(theirs.root.textContent).toContain('SimpleFIN asked Nightjar Budget to slow down');
  });

  it('says a newer server’s code in generic words, never the code', async () => {
    const { root } = await failedList('provider-something-new');
    expect(root.textContent).not.toContain('provider-something-new');
    expect(root.textContent).toContain('Something went wrong');
  });

  it('says SimpleFIN sent nothing, how to fix it, and SimpleFIN’s own words', async () => {
    const made = setup(LinkAccountsPage, 'OWNER', { id: 'c1' });
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(page([{ ...CONNECTION, links: [] }]));
    await settle(made.fixture);
    made.http.expectOne('/api/bank-connections/c1/provider-accounts').flush({
      ...PROVIDER_LIST,
      accounts: [],
      messages: ['Connect a financial institution first'],
    });
    await settle(made.fixture);
    const text = made.root.textContent ?? '';
    expect(text).toContain(
      'No accounts from SimpleFIN yet. Connect a bank there under Financial Institutions.',
    );
    expect(text).toContain('SimpleFIN says: Connect a financial institution first');
    expect(made.root.querySelector('details')).toBeNull();
  });

  it('folds several of SimpleFIN’s messages under one line', async () => {
    const made = setup(LinkAccountsPage, 'OWNER', { id: 'c1' });
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(page([{ ...CONNECTION, links: [] }]));
    await settle(made.fixture);
    made.http
      .expectOne('/api/bank-connections/c1/provider-accounts')
      .flush({ ...PROVIDER_LIST, messages: ['First', 'Second'] });
    await settle(made.fixture);
    const folded = made.root.querySelector('details');
    expect(folded?.querySelector('summary')?.textContent).toContain('SimpleFIN says (2)');
    expect(folded?.hasAttribute('open')).toBe(false);
  });

  it('shows when the list came from SimpleFIN, and Refresh asks again', async () => {
    const made = setup(LinkAccountsPage, 'OWNER', { id: 'c1' });
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(page([{ ...CONNECTION, links: [] }]));
    await settle(made.fixture);
    made.http
      .expectOne('/api/bank-connections/c1/provider-accounts')
      .flush({ ...PROVIDER_LIST, listedAt: '2026-08-20T09:15:00Z' });
    await settle(made.fixture);
    expect(made.root.textContent).toContain('From SimpleFIN at');
    buttonNamed(made.root, 'Refresh').click();
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(page([{ ...CONNECTION, links: [] }]));
    await settle(made.fixture);
    made.http
      .expectOne('/api/bank-connections/c1/provider-accounts?refresh=true')
      .flush(PROVIDER_LIST);
    await settle(made.fixture);
  });

  it.each([
    [
      { reason: 'PAYMENT_REQUIRED', httpStatus: 402 },
      'SimpleFIN says your subscription needs attention.',
    ],
    [{ reason: 'PROVIDER_ERROR', httpStatus: 503 }, 'SimpleFIN answered with error 503.'],
    [{ reason: 'REFUSED', httpStatus: 403 }, 'SimpleFIN refused this connection.'],
    [
      { reason: 'UNREADABLE', httpStatus: null },
      "Nightjar Budget couldn't read SimpleFIN's answer.",
    ],
    [{ reason: 'SOMETHING_NEW', httpStatus: null }, 'Last attempt failed.'],
  ] as const)('shows the last failure on the Banks page: %o', async (lastFailure, words) => {
    const { root } = await connections('VIEWER', {}, [
      { ...CONNECTION, lastFailure } as unknown as BankConnection,
    ]);
    const line = root.querySelector('[data-testid="bank-last-failure"]')?.textContent ?? '';
    expect(line).toContain('Last attempt failed');
    expect(line).toContain(words);
  });

  it('shows no failure line after a success or from an older server', async () => {
    const { root } = await connections('OWNER', {}, [{ ...CONNECTION, lastFailure: null }]);
    expect(root.querySelector('[data-testid="bank-last-failure"]')).toBeNull();
  });
});

describe('a loan from the bank (#165, rule 32b)', () => {
  const loan = {
    ...PROVIDER_LIST.accounts[0],
    accountKey: 'k9',
    name: 'Auto Loan (5512)',
    balance: '-10650.0000',
  };

  it('keeps an existing debt by its id, and sends nothing when it already does', () => {
    const form = linkForm(loan);
    form.patchValue({ action: 'LOAN', debtId: 'd1' });
    enableFor(form);
    expect(form.valid).toBe(true);
    expect(choiceFor(loan, form, false)).toEqual({
      accountKey: 'k9',
      action: 'LOAN',
      debtId: 'd1',
    });

    const kept = { ...loan, loanLinkId: 'll1', linkedDebtId: 'd1' };
    const again = linkForm(kept);
    enableFor(again);
    expect(again.controls.action.value).toBe('LOAN');
    expect(choiceFor(kept, again, false)).toBeNull();
    again.patchValue({ action: 'SKIP' });
    expect(choiceFor(kept, again, false)).toEqual({ accountKey: 'k9', action: 'SKIP' });
  });

  it('asks a new debt for its rate and payment, and defaults to Personal loan', () => {
    const form = linkForm(loan);
    form.patchValue({ action: 'LOAN', debtId: '' });
    enableFor(form);
    expect(form.valid).toBe(false);
    form.patchValue({ apr: '6.4', minimumPayment: '342' });
    expect(form.valid).toBe(true);
    expect(choiceFor(loan, form, false)).toEqual({
      accountKey: 'k9',
      action: 'LOAN',
      name: 'Auto Loan (5512)',
      debtType: 'PERSONAL_LOAN',
      apr: '6.4',
      minimumPayment: '342',
    });
  });

  it('offers Track as a loan on the card, with the debts in its currency', async () => {
    const made = setup(LinkAccountsPage, 'OWNER', { id: 'c1' });
    await settle(made.fixture);
    made.http
      .expectOne((r) => r.url === '/api/bank-connections')
      .flush(page([{ ...CONNECTION, links: [] }]));
    await settle(made.fixture);
    made.http.expectOne('/api/bank-connections/c1/provider-accounts').flush({
      ...PROVIDER_LIST,
      accounts: [loan],
      linkableDebts: [
        { debtId: 'd1', name: 'Car loan', type: 'CAR_LOAN', currency: 'USD' },
        { debtId: 'd2', name: 'Euro loan', type: 'OTHER', currency: 'EUR' },
      ],
    });
    await settle(made.fixture);
    const card = made.root.querySelector('app-bank-link-card') as HTMLElement;
    const use = card.querySelector<HTMLSelectElement>('select[id$="-action"]') as HTMLSelectElement;
    use.value = 'LOAN';
    use.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(made.fixture);
    const options = Array.from(card.querySelectorAll('select[id$="-debt"] option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toContain('Car loan');
    expect(options).not.toContain('Euro loan');
    expect(card.textContent).toContain('Each sync updates the debt’s balance from the bank.');
  });

  it('lists a kept loan on the Banks page, with no new button', async () => {
    const { root } = await connections('VIEWER', {}, [
      {
        ...CONNECTION,
        loans: [
          {
            id: 'll1',
            debtId: 'd1',
            debtName: 'Car loan',
            bankName: 'Harbor',
            bankAccountName: 'Auto Loan (5512)',
            createdDebt: false,
            flag: null,
            bankBalance: '10650.0000',
            currency: 'USD',
            balanceAsOf: '2026-08-20T06:00:00Z',
          },
        ],
      },
    ]);
    expect(root.textContent).toContain('Car loan');
    expect(root.textContent).toContain('Linked · balance only');
    expect(names(root)).toEqual([]);
  });
});
