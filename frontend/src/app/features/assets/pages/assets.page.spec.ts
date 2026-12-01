import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { DebtsService } from '../../debt/data/debts.service';
import { Asset } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { AssetsPage } from './assets.page';

export const HOME: Asset = {
  id: 'ast-0001',
  name: 'Home',
  kind: 'PROPERTY',
  currency: 'USD',
  valuation: 'MANUAL',
  value: '410000.0000',
  valueAsOf: '2026-11-02',
  metal: null,
  quantity: null,
  unit: null,
  purity: null,
  price: null,
  debtId: 'deb-0004',
  debtName: 'Mortgage',
  debtBalance: '268000.0000',
  debtCurrency: 'USD',
  equity: '142000.0000',
  equityReason: null,
  note: null,
  createdAt: '2026-11-02T09:00:00Z',
  updatedAt: '2026-11-02T09:00:00Z',
  version: 1,
};

export const COINS: Asset = {
  ...HOME,
  id: 'ast-0002',
  name: 'Sovereigns',
  kind: 'PRECIOUS_METAL',
  valuation: 'LIVE_PRICE',
  value: '4292.1700',
  valueAsOf: null,
  metal: 'GOLD',
  quantity: '62.200000',
  unit: 'GRAM',
  purity: '0.9167',
  price: {
    price: '2341.1000',
    currency: 'USD',
    takenAt: new Date(Date.now() - 2 * 3600_000).toISOString(),
  },
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
};

describe('AssetsPage', () => {
  const assetsService = {
    list: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    metalPrices: vi.fn(),
  };
  const debtsService = { list: vi.fn() };

  async function render(
    options: { assets?: readonly Asset[]; role?: HouseholdRole; live?: boolean } = {},
  ): Promise<ComponentFixture<AssetsPage>> {
    for (const fn of [...Object.values(assetsService), debtsService.list]) {
      fn.mockReset();
    }
    const assets = options.assets ?? [HOME, COINS];
    assetsService.list.mockReturnValue(
      of({ content: [...assets], page: 0, size: 200, totalElements: assets.length, totalPages: 1 }),
    );
    assetsService.metalPrices.mockReturnValue(
      of({ enabled: options.live ?? true, source: 'api.gold-api.com', prices: [] }),
    );
    debtsService.list.mockReturnValue(
      of({
        debts: [{ id: 'deb-0004', name: 'Mortgage', archived: false }],
        strategy: 'AVALANCHE',
        currency: 'USD',
        owed: '0',
        debtMinimums: '0',
        debtCount: 1,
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
        { provide: DebtsService, useValue: debtsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(AssetsPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<AssetsPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<AssetsPage>): string => root(fixture).textContent ?? '';
  const dialog = (fixture: ComponentFixture<AssetsPage>): HTMLElement => {
    const found = root(fixture).querySelector<HTMLElement>('dialog');
    if (!found) {
      throw new Error('no dialog is open');
    }
    return found;
  };

  it('groups assets by kind and states each value, its date and its equity', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Homes and property');
    expect(text(fixture)).toContain('Precious metals');
    expect(text(fixture)).toContain('$410,000.00');
    expect(text(fixture)).toContain('Updated November 2026');
    expect(text(fixture)).toContain('Equity $142,000.00 · owes $268,000.00 on Mortgage');
  });

  it('lists metal holdings under one heading per metal held, each with its total', async () => {
    const silver: Asset = {
      ...COINS,
      id: 'ast-0003',
      name: 'Bars',
      metal: 'SILVER',
      value: '700.0000',
    };
    const moreGold: Asset = { ...COINS, id: 'ast-0004', name: 'Krugerrand', value: '100.0000' };
    const fixture = await render({ assets: [silver, COINS, HOME, moreGold] });

    const headings = Array.from(root(fixture).querySelectorAll('.metal-heading')).map((heading) =>
      Array.from(heading.querySelectorAll('span')).map((part) => part.textContent?.trim()),
    );
    expect(headings).toEqual([
      ['Gold', '$4,392.17'],
      ['Silver', '$700.00'],
    ]);
    expect(text(fixture)).not.toContain('Platinum');
  });

  it('says when a spot price was taken, and what the holding is', async () => {
    const fixture = await render({ assets: [COINS] });

    expect(text(fixture)).toContain('Spot $2,341.10/oz, 2 hours ago');
    expect(text(fixture)).toContain('62.2 g, purity 0.9167');
    expect(text(fixture)).toContain('Gold');
  });

  it('says a live holding with no price has no value, rather than showing zero', async () => {
    const fixture = await render({ assets: [{ ...COINS, value: null, price: null }] });

    expect(text(fixture)).toContain('No value yet');
    expect(text(fixture)).not.toContain('$0.00');
  });

  it('marks a value in another currency as left out of net worth', async () => {
    const fixture = await render({ assets: [{ ...HOME, currency: 'EUR', debtId: null }] });

    expect(text(fixture)).toContain('In EUR: shown here, not added to your net worth.');
  });

  it('shows a viewer every figure and no control', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('$410,000.00');
    expect(root(fixture).querySelectorAll('button')).toHaveLength(0);
  });

  it('explains assets when there are none', async () => {
    const fixture = await render({ assets: [] });

    expect(text(fixture)).toContain('No assets yet');
    expect(buttonNamed(root(fixture), 'Add an asset')).toBeTruthy();
  });

  it('adds a home with its value, date and the loan it secures', async () => {
    const fixture = await render({ assets: [] });
    assetsService.create.mockReturnValue(of(HOME));

    buttonNamed(root(fixture), 'Add an asset').click();
    await settle(fixture);
    type(root(fixture), '#asset-name', 'Home');
    type(root(fixture), '#asset-value', '410000');
    const debt = root(fixture).querySelector<HTMLSelectElement>('#asset-debt');
    if (debt) {
      debt.value = 'deb-0004';
      debt.dispatchEvent(new Event('change'));
    }
    buttonNamed(dialog(fixture), 'Add an asset').click();
    await settle(fixture);

    const request = assetsService.create.mock.calls[0][0];
    expect(request).toMatchObject({
      name: 'Home',
      kind: 'PROPERTY',
      valuation: 'MANUAL',
      value: '410000',
      debtId: 'deb-0004',
    });
    expect(request.metal).toBeUndefined();
    expect(text(fixture)).toContain('Home added.');
  });

  it('does not offer a live price while live prices are switched off', async () => {
    const fixture = await render({ assets: [], live: false });

    buttonNamed(root(fixture), 'Add an asset').click();
    await settle(fixture);
    const kind = root(fixture).querySelector<HTMLSelectElement>('#asset-kind');
    if (kind) {
      kind.value = 'PRECIOUS_METAL';
      kind.dispatchEvent(new Event('change'));
    }
    await settle(fixture);

    expect(text(fixture)).toContain('Live spot prices are off on this server.');
    expect(root(fixture).querySelector('input[value="LIVE_PRICE"]')).toBeNull();
  });

  it('asks for the metal facts before saving a metal holding', async () => {
    const fixture = await render({ assets: [] });

    buttonNamed(root(fixture), 'Add an asset').click();
    await settle(fixture);
    const kind = root(fixture).querySelector<HTMLSelectElement>('#asset-kind');
    if (kind) {
      kind.value = 'PRECIOUS_METAL';
      kind.dispatchEvent(new Event('change'));
    }
    await settle(fixture);
    type(root(fixture), '#asset-name', 'Coins');
    type(root(fixture), '#asset-value', '2300');
    buttonNamed(dialog(fixture), 'Add an asset').click();
    await settle(fixture);

    expect(assetsService.create).not.toHaveBeenCalled();
  });

  it('sends only what changed when a value is updated', async () => {
    const fixture = await render({ assets: [HOME] });
    assetsService.update.mockReturnValue(of(HOME));

    buttonNamed(root(fixture), /Edit/).click();
    await settle(fixture);
    type(root(fixture), '#asset-value', '415000');
    buttonNamed(dialog(fixture), 'Save').click();
    await settle(fixture);

    expect(assetsService.update).toHaveBeenCalledWith('ast-0001', {
      value: '415000',
      valueAsOf: '2026-11-02',
      version: 1,
    });
  });

  it('deletes an asset only after asking', async () => {
    const fixture = await render({ assets: [HOME] });
    assetsService.remove.mockReturnValue(of(undefined));

    buttonNamed(root(fixture), /^\s*Delete/).click();
    await settle(fixture);
    expect(text(fixture)).toContain('A loan it secured stays.');
    const confirm = [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')].find(
      (button) => button.textContent?.trim() === 'Delete',
    );
    confirm?.click();
    await settle(fixture);

    expect(assetsService.remove).toHaveBeenCalledWith('ast-0001');
  });

  it('shows the server’s refusal in the dialog and keeps it open', async () => {
    const fixture = await render({ assets: [] });
    assetsService.create.mockReturnValue(throwError(() => apiError(409, 'asset-debt-taken')));

    buttonNamed(root(fixture), 'Add an asset').click();
    await settle(fixture);
    type(root(fixture), '#asset-name', 'Cabin');
    type(root(fixture), '#asset-value', '1');
    buttonNamed(dialog(fixture), 'Add an asset').click();
    await settle(fixture);

    expect(text(fixture)).toContain('That debt already secures another asset.');
    expect(root(fixture).querySelector('dialog')).not.toBeNull();
  });
});
