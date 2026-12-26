import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { currentDate } from '../../../core/period';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Asset, Sale } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { MetalEntry } from '../data/metal-history.models';
import { MetalHistoryService } from '../data/metal-history.service';
import { MetalEntriesPage } from './metal-entries.page';

const COINS = {
  id: 'ast-0002',
  name: 'Sovereigns',
  kind: 'PRECIOUS_METAL',
  currency: 'USD',
  valuation: 'LIVE_PRICE',
  value: '4292.1700',
  valueAsOf: null,
  metal: 'GOLD',
  quantity: '62.200000',
  unit: 'GRAM',
  purity: '0.9167',
  price: null,
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
  note: null,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-01T09:00:00Z',
  version: 1,
  sold: false,
  soldOn: null,
  soldAmount: null,
  soldTransactionId: null,
  soldAccountId: null,
} satisfies Asset;
const HOME: Asset = {
  ...COINS,
  id: 'ast-0001',
  name: 'Home',
  kind: 'PROPERTY',
  valuation: 'MANUAL',
  metal: null,
  quantity: null,
  unit: null,
  purity: null,
};

const account = (id: string, name: string, over: Partial<Account> = {}): Account =>
  ({
    id,
    name,
    lastFour: null,
    type: 'CHECKING',
    currency: 'USD',
    openingBalance: '0.0000',
    balance: '100.0000',
    archived: false,
    createdAt: '2026-10-01T09:00:00Z',
    updatedAt: '2026-10-01T09:00:00Z',
    version: 0,
    ...over,
  }) as Account;
const CHECKING = account('acc-1', 'Checking');
const SAVINGS_EUR = account('acc-2', 'Euro savings', { currency: 'EUR' });
const OLD = account('acc-3', 'Old account', { archived: true });

const entry = (over: Partial<MetalEntry>): MetalEntry => ({
  id: 'ent-x',
  kind: 'BOUGHT',
  date: '2026-10-01',
  quantity: '1.000000',
  createdAt: '2026-10-01T09:00:00Z',
  amount: null,
  transactionId: null,
  accountId: null,
  opening: false,
  costBasis: null,
  gain: null,
  ...over,
});
const OPENING = entry({ id: 'ent-1', quantity: '62.200000', opening: true });
const SOLD = entry({
  id: 'ent-2',
  kind: 'SOLD',
  date: '2026-11-15',
  quantity: '2.000000',
  amount: '150.0000',
  transactionId: 'txn-1',
  accountId: 'acc-1',
  costBasis: '100.0000',
  gain: '50.0000',
});

const sale = (over: Partial<Sale> = {}): Sale => ({
  assetId: 'ast-0002',
  kind: 'PRECIOUS_METAL',
  date: currentDate(),
  received: '150.0000',
  currency: 'USD',
  entryId: 'ent-9',
  quantity: '2.000000',
  holdingQuantity: '60.200000',
  soldOut: false,
  transactionId: 'txn-9',
  accountId: 'acc-1',
  costBasis: '100.0000',
  gain: '50.0000',
  version: 2,
  ...over,
});

describe('MetalEntriesPage', () => {
  const assetsService = { list: vi.fn(), sell: vi.fn() };
  const historyService = {
    entries: vi.fn(),
    add: vi.fn(),
    remove: vi.fn(),
    setOpeningPrice: vi.fn(),
  };
  const accountsService = { list: vi.fn() };

  async function render(
    options: {
      role?: HouseholdRole;
      id?: string;
      entries?: MetalEntry[];
      asset?: Asset;
    } = {},
  ): Promise<ComponentFixture<MetalEntriesPage>> {
    for (const fn of [
      ...Object.values(assetsService),
      ...Object.values(historyService),
      accountsService.list,
    ]) {
      fn.mockReset();
    }
    assetsService.list.mockReturnValue(
      of({
        content: [HOME, options.asset ?? COINS],
        page: 0,
        size: 200,
        totalElements: 2,
        totalPages: 1,
      }),
    );
    historyService.entries.mockReturnValue(
      of({
        content: options.entries ?? [SOLD, OPENING],
        page: 0,
        size: 200,
        totalElements: 2,
        totalPages: 1,
      }),
    );
    accountsService.list.mockReturnValue(
      of({
        content: [CHECKING, SAVINGS_EUR, OLD],
        page: 0,
        size: 200,
        totalElements: 3,
        totalPages: 1,
      }),
    );

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: fakeAuth({
            ...OWNER,
            household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD', role: options.role ?? 'OWNER' },
          }),
        },
        { provide: AssetsService, useValue: assetsService },
        { provide: MetalHistoryService, useValue: historyService },
        { provide: AccountsService, useValue: accountsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(MetalEntriesPage);
    fixture.componentRef.setInput('id', options.id ?? COINS.id);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<MetalEntriesPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<MetalEntriesPage>): string =>
    (root(fixture).textContent ?? '').replace(/\s+/g, ' ');
  const dialogText = (fixture: ComponentFixture<MetalEntriesPage>): string =>
    (root(fixture).querySelector('dialog')?.textContent ?? '').replace(/\s+/g, ' ');

  /** A button inside the open dialog, so the page's own Sell is not the one clicked. */
  function inDialog(fixture: ComponentFixture<MetalEntriesPage>, name: string): HTMLButtonElement {
    const found = [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')].find(
      (button) => button.textContent?.trim() === name,
    );
    if (!found) {
      throw new Error(`no dialog button named ${name}`);
    }
    return found;
  }

  function choose(fixture: ComponentFixture<MetalEntriesPage>, id: string): void {
    const select = root(fixture).querySelector<HTMLSelectElement>('#holding-account');
    select!.value = id;
    select!.dispatchEvent(new Event('change', { bubbles: true }));
  }

  async function pick(fixture: ComponentFixture<MetalEntriesPage>, id: string): Promise<void> {
    choose(fixture, id);
    await settle(fixture);
  }

  const notice = (fixture: ComponentFixture<MetalEntriesPage>): string =>
    root(fixture).querySelector('[data-testid="notice"]')?.textContent?.replace(/\s+/g, ' ') ?? '';

  it('shows the holding now and the history, newest first, with amount, account and gain', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('[data-testid="holding-now"]')?.textContent).toContain(
      '62.2 g',
    );
    const titles = [...root(fixture).querySelectorAll('.row-title')].map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(titles).toEqual(['Sold 2 g', 'Owned before Oct 1, 2026']);
    const sold = root(fixture).querySelectorAll('.row')[0].textContent?.replace(/\s+/g, ' ');
    expect(sold).toContain('Received $150.00');
    expect(sold).toContain('Into Checking');
    expect(root(fixture).querySelector('[data-testid="gain"]')?.textContent).toContain(
      'Gain $50.00.',
    );
    // The opening entry has no price and no account: it says so and claims no money moved.
    const opening = root(fixture).querySelectorAll('.row')[1].textContent?.replace(/\s+/g, ' ');
    expect(opening).toContain('No price recorded');
    expect(historyService.entries).toHaveBeenCalledWith('ast-0002');
  });

  it('words a loss as a loss, a purchase as paid From an account, and no account as none', async () => {
    const fixture = await render({
      entries: [
        entry({
          id: 'ent-5',
          kind: 'SOLD',
          date: '2026-11-20',
          quantity: '1.000000',
          amount: '40.0000',
          gain: '-10.0000',
        }),
        entry({
          id: 'ent-6',
          date: '2026-11-01',
          amount: '300.0000',
          accountId: 'acc-3',
          transactionId: 't',
        }),
        OPENING,
      ],
    });

    const rows = [...root(fixture).querySelectorAll('.row')].map((row) =>
      row.textContent?.replace(/\s+/g, ' '),
    );
    expect(rows[0]).toContain('Loss $10.00.');
    expect(rows[0]).not.toContain('-');
    expect(rows[0]).toContain('No account changed');
    expect(rows[1]).toContain('Paid $300.00');
    // An archived account is still named.
    expect(rows[1]).toContain('From Old account');
  });

  describe('Sell', () => {
    it('sells part into an account, sends the weight as typed, and says what happened', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(of(sale()));

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      type(root(fixture), '#holding-quantity', '2');
      type(root(fixture), '#holding-amount', '150.00');
      await pick(fixture, 'acc-1');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      expect(assetsService.sell).toHaveBeenCalledWith('ast-0002', {
        date: currentDate(),
        amount: '150.00',
        quantity: '2',
        intoAccountId: 'acc-1',
      });
      expect(notice(fixture)).toContain('Sold 2 g for $150.00 into Checking.');
      expect(notice(fixture)).toContain('Gain $50.00.');
      expect(notice(fixture)).not.toContain('No money moved');
      expect(root(fixture).querySelector('dialog')).toBeNull();
      // The holding and the history are read back.
      expect(historyService.entries).toHaveBeenCalledTimes(2);
    });

    it('sells all when the weight is left blank, and sends no weight', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(
        of(
          sale({
            received: '4000.0000',
            quantity: '62.200000',
            holdingQuantity: '0.000000',
            soldOut: true,
            gain: null,
          }),
        ),
      );

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('Leave blank to sell all 62.2 g.');
      type(root(fixture), '#holding-amount', '4000');
      await pick(fixture, 'acc-1');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      const body = assetsService.sell.mock.calls[0][1];
      expect(body).toEqual({ date: currentDate(), amount: '4000', intoAccountId: 'acc-1' });
      expect('quantity' in body).toBe(false);
      // No gain sentence when the cost is not known.
      expect(notice(fixture)).toContain('Sold 62.2 g for $4,000.00 into Checking.');
      expect(notice(fixture)).not.toContain('Gain');
      expect(notice(fixture)).not.toContain('Loss');
    });

    it('with no account, says in the dialog and afterwards that no money moved', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(of(sale({ accountId: null, transactionId: null })));

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      // Checking is the one matching account and is preselected; the person picks No account.
      await pick(fixture, '');
      expect(dialogText(fixture)).toContain('No money will move. This records the sale only.');
      type(root(fixture), '#holding-quantity', '2');
      type(root(fixture), '#holding-amount', '150');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      const body = assetsService.sell.mock.calls[0][1];
      expect('intoAccountId' in body).toBe(false);
      expect(notice(fixture)).toContain('Sold 2 g for $150.00. No money moved.');
    });

    it('preselects Into with exactly one open account in the currency, and keeps No account (#105)', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(of(sale()));

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);

      const select = root(fixture).querySelector<HTMLSelectElement>('#holding-account')!;
      expect(select.value).toBe('acc-1');
      expect(dialogText(fixture)).toContain("The amount is added to this account's balance.");
      expect([...select.options].map((o) => o.textContent?.trim())).toContain('No account');
      type(root(fixture), '#holding-amount', '150');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);
      expect(assetsService.sell.mock.calls[0][1]).toEqual({
        date: currentDate(),
        amount: '150',
        intoAccountId: 'acc-1',
      });
    });

    describe('From follows the price until the person chooses (#105)', () => {
      const from = (fixture: ComponentFixture<MetalEntriesPage>) =>
        root(fixture).querySelector<HTMLSelectElement>('#holding-account')!.value;

      it('is No account with a blank price, and a blank price submits and succeeds', async () => {
        const fixture = await render();
        historyService.add.mockReturnValue(
          of({ ...entry({ id: 'ent-8', quantity: '5.000000' }), holdingQuantity: '67.200000' }),
        );

        buttonNamed(root(fixture), 'Add more').click();
        await settle(fixture);
        expect(from(fixture)).toBe('');
        expect(dialogText(fixture)).toContain(
          'No money will move. This records the purchase only.',
        );
        type(root(fixture), '#holding-quantity', '5');
        inDialog(fixture, 'Add').click();
        await settle(fixture);

        expect(historyService.add).toHaveBeenCalledWith('ast-0002', {
          kind: 'BOUGHT',
          date: currentDate(),
          quantity: '5',
        });
        expect(notice(fixture)).toContain('Added 5 g. No money moved.');
      });

      it('selects the one matching account when a price is typed, and back to none when cleared', async () => {
        const fixture = await render();

        buttonNamed(root(fixture), 'Add more').click();
        await settle(fixture);
        type(root(fixture), '#holding-amount', '300');
        await settle(fixture);
        expect(from(fixture)).toBe('acc-1');
        expect(dialogText(fixture)).toContain("The amount is taken out of this account's balance.");

        type(root(fixture), '#holding-amount', '');
        await settle(fixture);
        expect(from(fixture)).toBe('');
        expect(dialogText(fixture)).toContain(
          'No money will move. This records the purchase only.',
        );
      });

      it('sends the account with a price', async () => {
        const fixture = await render();
        historyService.add.mockReturnValue(
          of({ ...entry({ id: 'ent-9', quantity: '5.000000' }), holdingQuantity: '67.200000' }),
        );

        buttonNamed(root(fixture), 'Add more').click();
        await settle(fixture);
        type(root(fixture), '#holding-quantity', '5');
        type(root(fixture), '#holding-amount', '300');
        await settle(fixture);
        inDialog(fixture, 'Add').click();
        await settle(fixture);

        expect(historyService.add.mock.calls[0][1]).toMatchObject({
          amount: '300',
          fromAccountId: 'acc-1',
        });
      });

      it('never changes a From the person picked, with a price or without', async () => {
        const fixture = await render();

        buttonNamed(root(fixture), 'Add more').click();
        await settle(fixture);
        await pick(fixture, 'acc-1');
        type(root(fixture), '#holding-amount', '300');
        type(root(fixture), '#holding-amount', '');
        await settle(fixture);
        expect(from(fixture)).toBe('acc-1');

        await pick(fixture, '');
        type(root(fixture), '#holding-amount', '300');
        await settle(fixture);
        expect(from(fixture)).toBe('');
      });
    });

    it('does not overrule a choice of No account when the accounts arrive later (#105)', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      await pick(fixture, '');
      await settle(fixture);

      expect(root(fixture).querySelector<HTMLSelectElement>('#holding-account')!.value).toBe('');
    });

    it('puts the currency in the one bracket of each amount label (#105)', async () => {
      const fixture = await render();
      const label = () =>
        root(fixture)
          .querySelector('label[for="holding-amount"]')
          ?.textContent?.replace(/\s+/g, ' ')
          .trim();

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      expect(label()).toBe('What you got (USD)');
      inDialog(fixture, 'Cancel').click();
      await settle(fixture);
      buttonNamed(root(fixture), 'Add more').click();
      await settle(fixture);
      expect(label()).toBe('What you paid, optional (USD)');
    });

    it('swaps the note once an account is chosen, and offers only open accounts in its currency', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      const options = [...root(fixture).querySelectorAll('#holding-account option')].map((o) =>
        o.textContent?.trim(),
      );
      expect(options).toEqual(['No account', 'Checking']);
      await pick(fixture, 'acc-1');
      expect(dialogText(fixture)).toContain("The amount is added to this account's balance.");
      expect(dialogText(fixture)).not.toContain('No money will move');
    });

    it('states a loss when the server says so', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(of(sale({ gain: '-12.5000' })));

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      type(root(fixture), '#holding-amount', '150');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      expect(notice(fixture)).toContain('Loss $12.50.');
    });

    it('does not send a blank or malformed amount, a future date, or a zero into an account', async () => {
      const fixture = await render();
      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);

      for (const amount of ['', '-5', 'ten']) {
        type(root(fixture), '#holding-amount', amount);
        inDialog(fixture, 'Sell').click();
        await settle(fixture);
      }
      type(root(fixture), '#holding-amount', '150');
      type(root(fixture), '#holding-date', '2999-01-01');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('Choose today or an earlier date.');

      type(root(fixture), '#holding-date', currentDate());
      type(root(fixture), '#holding-amount', '0');
      await pick(fixture, 'acc-1');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      expect(assetsService.sell).not.toHaveBeenCalled();
    });

    it('shows a refusal in the dialog and leaves the page as it was', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(
        throwError(() =>
          apiError(400, 'metal-quantity-negative', { date: '2026-11-15', short: '437.8' }),
        ),
      );

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      type(root(fixture), '#holding-quantity', '500');
      type(root(fixture), '#holding-amount', '150');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      expect(dialogText(fixture)).toContain("You'd be 437.8 g short on Nov 15, 2026.");
      // One message: the alert says it, and the weight field does not say "not accepted" too.
      expect(dialogText(fixture)).not.toContain('was not accepted');
      expect(root(fixture).querySelector('[data-testid="holding-now"]')?.textContent).toContain(
        '62.2 g',
      );
      expect(historyService.entries).toHaveBeenCalledTimes(1);
    });

    it('words a currency mismatch and a lock that was not granted', async () => {
      const fixture = await render();
      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      type(root(fixture), '#holding-amount', '150');

      assetsService.sell.mockReturnValueOnce(
        throwError(() => apiError(400, 'validation-failed', { reason: 'currency-mismatch' })),
      );
      inDialog(fixture, 'Sell').click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain("The currencies don't match");

      assetsService.sell.mockReturnValueOnce(throwError(() => apiError(409, 'record-busy')));
      inDialog(fixture, 'Sell').click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('Someone else is changing this right now');
    });

    it('reads again when somebody else already sold it', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(throwError(() => apiError(409, 'asset-already-sold')));

      buttonNamed(root(fixture), 'Sell').click();
      await settle(fixture);
      type(root(fixture), '#holding-amount', '150');
      inDialog(fixture, 'Sell').click();
      await settle(fixture);

      expect(dialogText(fixture)).toContain('already sold');
      expect(historyService.entries).toHaveBeenCalledTimes(2);
    });

    it('offers no Sell on a holding that is sold out, only Add more', async () => {
      const fixture = await render({
        asset: { ...COINS, quantity: '0.000000', sold: true, soldOn: '2026-12-01' },
      });

      expect(text(fixture)).toContain("You've sold all of this");
      expect(() => buttonNamed(root(fixture), /^\s*Sell\s*$/)).toThrow();
      expect(buttonNamed(root(fixture), 'Add more')).toBeTruthy();
    });
  });

  describe('Add more', () => {
    it('adds with what was paid From an account, and says what left it', async () => {
      const fixture = await render();
      historyService.add.mockReturnValue(
        of({
          ...entry({
            id: 'ent-8',
            quantity: '5.000000',
            amount: '300.0000',
            accountId: 'acc-1',
            transactionId: 't',
          }),
          holdingQuantity: '67.200000',
        }),
      );

      buttonNamed(root(fixture), 'Add more').click();
      await settle(fixture);
      type(root(fixture), '#holding-quantity', '5');
      type(root(fixture), '#holding-amount', '300');
      await pick(fixture, 'acc-1');
      expect(dialogText(fixture)).toContain("taken out of this account's balance");
      inDialog(fixture, 'Add').click();
      await settle(fixture);

      expect(historyService.add).toHaveBeenCalledWith('ast-0002', {
        kind: 'BOUGHT',
        date: currentDate(),
        quantity: '5',
        amount: '300',
        fromAccountId: 'acc-1',
      });
      expect(notice(fixture)).toContain('Added 5 g. $300.00 paid from Checking.');
    });

    it('adds with nothing paid, sends neither amount nor account, and says no money moved', async () => {
      const fixture = await render();
      historyService.add.mockReturnValue(
        of({ ...entry({ id: 'ent-8', quantity: '5.000000' }), holdingQuantity: '67.200000' }),
      );

      buttonNamed(root(fixture), 'Add more').click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('No money will move. This records the purchase only.');
      type(root(fixture), '#holding-quantity', '5');
      inDialog(fixture, 'Add').click();
      await settle(fixture);

      expect(historyService.add).toHaveBeenCalledWith('ast-0002', {
        kind: 'BOUGHT',
        date: currentDate(),
        quantity: '5',
      });
      expect(notice(fixture)).toContain('Added 5 g. No money moved.');
    });

    it('does not take money from an account without an amount, or a blank or zero weight', async () => {
      const fixture = await render();
      buttonNamed(root(fixture), 'Add more').click();
      await settle(fixture);

      for (const quantity of ['', '0', '0.000', '-1', 'two']) {
        type(root(fixture), '#holding-quantity', quantity);
        inDialog(fixture, 'Add').click();
        await settle(fixture);
      }
      type(root(fixture), '#holding-quantity', '5');
      await pick(fixture, 'acc-1');
      inDialog(fixture, 'Add').click();
      await settle(fixture);

      expect(historyService.add).not.toHaveBeenCalled();
      expect(dialogText(fixture)).toContain('This field is required.');
    });

    it('says plainly when a holding has all the entries it can have', async () => {
      const fixture = await render();
      historyService.add.mockReturnValue(throwError(() => apiError(409, 'asset-limit-reached')));

      buttonNamed(root(fixture), 'Add more').click();
      await settle(fixture);
      type(root(fixture), '#holding-quantity', '1');
      inDialog(fixture, 'Add').click();
      await settle(fixture);

      expect(dialogText(fixture)).toContain('as many assets');
    });
  });

  describe('Set what you paid', () => {
    it('is offered only on an opening entry with no price, and moves no money', async () => {
      const fixture = await render();
      historyService.setOpeningPrice.mockReturnValue(of({ ...OPENING, amount: '2500.0000' }));

      expect(root(fixture).querySelectorAll('button').length).toBeGreaterThan(0);
      const set = buttonNamed(root(fixture), 'Set what you paid');
      set.click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('This records the price only. No money moves.');
      // No account to choose: nothing can move.
      expect(root(fixture).querySelector('#holding-account')).toBeNull();
      type(root(fixture), '#holding-amount', '2500');
      inDialog(fixture, 'Save').click();
      await settle(fixture);

      expect(historyService.setOpeningPrice).toHaveBeenCalledWith('ast-0002', 'ent-1', '2500');
      expect(text(fixture)).toContain('Saved. What you paid is recorded.');
      expect(assetsService.sell).not.toHaveBeenCalled();
      expect(historyService.add).not.toHaveBeenCalled();
    });

    it('is not offered once the price is set, or on a purchase', async () => {
      const fixture = await render({
        entries: [entry({ id: 'ent-7', amount: '5.0000' }), { ...OPENING, amount: '2500.0000' }],
      });

      expect(text(fixture)).not.toContain('Set what you paid');
      expect(text(fixture)).toContain('Paid $2,500.00');
    });
  });

  describe('Undo and Delete', () => {
    function confirm(fixture: ComponentFixture<MetalEntriesPage>, name: string): void {
      inDialog(fixture, name).click();
    }

    it('undoes a sale after saying the money comes back out of the account', async () => {
      const fixture = await render();
      historyService.remove.mockReturnValue(of(undefined));
      assetsService.list.mockReturnValue(
        of({
          content: [{ ...COINS, quantity: '64.200000' }],
          page: 0,
          size: 200,
          totalElements: 1,
          totalPages: 1,
        }),
      );

      buttonNamed(root(fixture), /Undo sale\s+Sold/).click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('Undo this sale?');
      expect(dialogText(fixture)).toContain(
        '2 g is added back, and $150.00 comes out of Checking.',
      );
      confirm(fixture, 'Undo sale');
      await settle(fixture);

      expect(historyService.remove).toHaveBeenCalledWith('ast-0002', 'ent-2');
      expect(notice(fixture)).toContain('Sale undone. You now hold 64.2 g.');
    });

    it('deletes a purchase after saying the money goes back into the account', async () => {
      const fixture = await render({
        entries: [
          entry({
            id: 'ent-6',
            quantity: '5.000000',
            amount: '300.0000',
            accountId: 'acc-1',
            transactionId: 't',
          }),
          OPENING,
        ],
      });
      historyService.remove.mockReturnValue(of(undefined));

      buttonNamed(root(fixture), /Delete\s+Bought/).click();
      await settle(fixture);
      expect(dialogText(fixture)).toContain('Delete this purchase?');
      expect(dialogText(fixture)).toContain('5 g is removed, and $300.00 goes back into Checking.');
      confirm(fixture, 'Delete');
      await settle(fixture);

      expect(historyService.remove).toHaveBeenCalledWith('ast-0002', 'ent-6');
      expect(notice(fixture)).toContain('Deleted. You now hold');
    });

    it('says no account changes when the entry recorded none', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), /Delete\s+Owned before/).click();
      await settle(fixture);

      expect(dialogText(fixture)).toContain('62.2 g bought on Oct 1, 2026 is removed.');
      expect(dialogText(fixture)).toContain('No account changes.');
    });

    it.each([
      [409, 'asset-sale-settled', 'The deposit is matched to your bank'],
      [409, 'asset-purchase-settled', 'The payment is matched to your bank'],
      [400, 'metal-quantity-negative', 'less than zero on'],
      [409, 'record-busy', 'Someone else is changing this right now'],
      [409, 'stale-version', 'Somebody else changed this while you were editing it'],
      [409, 'asset-already-sold', 'already sold'],
    ])('shows %s %s and leaves the entry', async (status, code, words) => {
      const fixture = await render();
      historyService.remove.mockReturnValue(throwError(() => apiError(status, code)));

      buttonNamed(root(fixture), /Undo sale\s+Sold/).click();
      await settle(fixture);
      confirm(fixture, 'Undo sale');
      await settle(fixture);

      expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain(words);
      expect(root(fixture).querySelector('dialog')).toBeNull();
      expect(text(fixture)).toContain('Sold 2 g');
      expect(notice(fixture)).toBe('');
    });

    it('says how much deleting a purchase would leave the holding short, in its unit (#90)', async () => {
      const fixture = await render();
      historyService.remove.mockReturnValue(
        throwError(() =>
          apiError(400, 'metal-quantity-negative', { date: '2026-11-15', short: '2' }),
        ),
      );

      buttonNamed(root(fixture), /Undo sale\s+Sold/).click();
      await settle(fixture);
      confirm(fixture, 'Undo sale');
      await settle(fixture);

      expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain(
        "You'd be 2 g short on Nov 15, 2026.",
      );
    });
  });

  it('shows a viewer the history and no control that writes', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('Owned before Oct 1, 2026');
    expect(text(fixture)).toContain('Into Checking');
    expect(root(fixture).querySelectorAll('button')).toHaveLength(0);
    expect(root(fixture).querySelector('form')).toBeNull();
  });

  it('says so for an id that is not a metal holding of this household', async () => {
    const car = await render({ id: HOME.id });
    expect(text(car)).toContain("That metal holding isn't here");
    expect(historyService.entries).not.toHaveBeenCalled();

    const missing = await render({ id: 'nope' });
    expect(text(missing)).toContain("That metal holding isn't here");
  });

  it('still shows the history when the accounts cannot be read, naming no account', async () => {
    const fixture = await render();
    accountsService.list.mockReturnValue(throwError(() => apiError(500)));
    await fixture.componentInstance['load']();
    await settle(fixture);

    expect(text(fixture)).toContain('Into an account');
  });
});
