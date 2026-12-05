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
import { MetalHistoryService } from '../data/metal-history.service';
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

const EMPTY_HISTORY = { resolution: 'daily', livePrices: true, currency: 'USD', series: [] };

describe('AssetsPage', () => {
  const assetsService = {
    list: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    metalPrices: vi.fn(),
  };
  const debtsService = { list: vi.fn() };
  const historyService = { history: vi.fn() };

  async function render(
    options: {
      assets?: readonly Asset[];
      role?: HouseholdRole;
      live?: boolean;
      history?: unknown;
      open?: readonly string[];
    } = {},
  ): Promise<ComponentFixture<AssetsPage>> {
    for (const fn of [...Object.values(assetsService), debtsService.list, historyService.history]) {
      fn.mockReset();
    }
    const assets = options.assets ?? [HOME, COINS];
    assetsService.list.mockReturnValue(
      of({ content: [...assets], page: 0, size: 200, totalElements: assets.length, totalPages: 1 }),
    );
    assetsService.metalPrices.mockReturnValue(
      of({ enabled: options.live ?? true, source: 'api.gold-api.com', prices: [] }),
    );
    historyService.history.mockReturnValue(
      options.history instanceof Error
        ? throwError(() => options.history)
        : of(options.history ?? EMPTY_HISTORY),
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

    localStorage.clear();
    for (const metal of options.open ?? []) {
      localStorage.setItem('budget-owl.assets.metal-open.' + metal, '1');
    }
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
        { provide: MetalHistoryService, useValue: historyService },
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
    const fixture = await render({ assets: [silver, COINS, HOME, moreGold], open: ['GOLD'] });

    const headings = Array.from(root(fixture).querySelectorAll('.metal-heading')).map((heading) =>
      Array.from(heading.querySelectorAll('span:not([aria-hidden])')).map((part) =>
        part.textContent?.replace(/\s+/g, ' ').trim(),
      ),
    );
    expect(headings).toEqual([
      ['Gold', '2 holdings', '$4,392.17'],
      ['Silver', '1 holding', '$700.00'],
    ]);
    expect(text(fixture)).not.toContain('Platinum');
  });

  describe('folding a metal', () => {
    const SILVER: Asset = {
      ...COINS,
      id: 'ast-0003',
      name: 'Bars',
      metal: 'SILVER',
      value: '700.0000',
    };
    const toggle = (fixture: ComponentFixture<AssetsPage>, name: string): HTMLButtonElement =>
      Array.from(root(fixture).querySelectorAll<HTMLButtonElement>('.metal-toggle')).find((b) =>
        b.textContent?.includes(name),
      )!;

    it('starts folded: one row per metal with its count and total, no holdings', async () => {
      const fixture = await render({ assets: [COINS, SILVER] });

      const gold = toggle(fixture, 'Gold');
      expect(gold.getAttribute('aria-expanded')).toBe('false');
      expect(gold.textContent).toContain('1 holding');
      expect(gold.textContent).toContain('$4,292.17');
      expect(text(fixture)).not.toContain('Sovereigns');
      expect(text(fixture)).not.toContain('Bars');
    });

    it('opens and closes one metal at a time, and remembers it', async () => {
      const fixture = await render({ assets: [COINS, SILVER] });

      toggle(fixture, 'Gold').click();
      await settle(fixture);
      expect(toggle(fixture, 'Gold').getAttribute('aria-expanded')).toBe('true');
      expect(toggle(fixture, 'Silver').getAttribute('aria-expanded')).toBe('false');
      expect(text(fixture)).toContain('Sovereigns');
      expect(text(fixture)).not.toContain('Bars');
      expect(localStorage.getItem('budget-owl.assets.metal-open.GOLD')).toBe('1');

      toggle(fixture, 'Gold').click();
      await settle(fixture);
      expect(text(fixture)).not.toContain('Sovereigns');
      expect(localStorage.getItem('budget-owl.assets.metal-open.GOLD')).toBe('0');
    });

    it('is a real button, so Enter and Space work', async () => {
      const fixture = await render({ assets: [COINS] });

      expect(toggle(fixture, 'Gold').tagName).toBe('BUTTON');
      expect(toggle(fixture, 'Gold').type).toBe('button');
    });

    it('opens the metals this device left open', async () => {
      const fixture = await render({ assets: [COINS, SILVER], open: ['SILVER'] });

      expect(toggle(fixture, 'Silver').getAttribute('aria-expanded')).toBe('true');
      expect(toggle(fixture, 'Gold').getAttribute('aria-expanded')).toBe('false');
      expect(text(fixture)).toContain('Bars');
    });

    it('works when storage throws, on read and on write', async () => {
      const get = vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      const set = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
        throw new Error('blocked');
      });
      try {
        const fixture = await render({ assets: [COINS] });
        expect(toggle(fixture, 'Gold').getAttribute('aria-expanded')).toBe('false');

        toggle(fixture, 'Gold').click();
        await settle(fixture);
        expect(toggle(fixture, 'Gold').getAttribute('aria-expanded')).toBe('true');
        expect(text(fixture)).toContain('Sovereigns');
      } finally {
        get.mockRestore();
        set.mockRestore();
      }
    });

    it('gives each metal its own colour on the row and on the chart line', async () => {
      const history = {
        resolution: 'daily',
        livePrices: true,
        currency: 'USD',
        series: ['GOLD', 'SILVER'].map((metal) => ({
          metal,
          points: [
            { at: '2026-11-03T20:00:00Z', value: '100.00' },
            { at: '2026-12-03T20:00:00Z', value: '110.00' },
          ],
        })),
      };
      const fixture = await render({ assets: [COINS, SILVER], history });

      const swatches = Array.from(root(fixture).querySelectorAll<HTMLElement>('.metal-swatch')).map(
        (swatch) => swatch.style.backgroundColor,
      );
      expect(swatches).toEqual(['var(--color-metal-gold)', 'var(--color-metal-silver)']);
      const lines = Array.from(
        root(fixture).querySelectorAll<SVGElement>('polyline.chart-line'),
      ).map((line) => line.style.stroke);
      expect(lines).toEqual(['var(--color-metal-gold)', 'var(--color-metal-silver)']);
      const heads = Array.from(root(fixture).querySelectorAll<HTMLElement>('.panel-swatch')).map(
        (swatch) => swatch.style.backgroundColor,
      );
      expect(heads).toEqual(['var(--color-metal-gold)', 'var(--color-metal-silver)']);
    });

    it('keeps Add an asset for a writer and shows a viewer none', async () => {
      const owner = await render({ assets: [COINS], open: ['GOLD'] });
      expect(text(owner)).toContain('Add an asset');
      expect(text(owner)).toContain('Edit');

      const viewer = await render({ assets: [COINS], open: ['GOLD'], role: 'VIEWER' });
      expect(text(viewer)).not.toContain('Add an asset');
      expect(text(viewer)).not.toContain('Delete');
    });
  });

  it('says when a spot price was taken, and what the holding is', async () => {
    const fixture = await render({ assets: [COINS], open: ['GOLD'] });

    expect(text(fixture)).toContain('Spot $2,341.10/oz, 2 hours ago');
    expect(text(fixture)).toContain('62.2 g, purity 0.9167');
    expect(text(fixture)).toContain('Gold');
  });

  it('says a live holding with no price has no value, rather than showing zero', async () => {
    const fixture = await render({
      assets: [{ ...COINS, value: null, price: null }],
      open: ['GOLD'],
    });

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
    // The range switch is a reading control, not a write: every other button is.
    const writes = [...root(fixture).querySelectorAll('button')].filter(
      (button) => !button.closest('.ranges') && !button.classList.contains('metal-toggle'),
    );
    expect(writes).toHaveLength(0);
  });

  describe('metals over time', () => {
    const HISTORY = {
      resolution: 'daily',
      livePrices: true,
      currency: 'USD',
      series: [
        {
          metal: 'GOLD',
          points: [
            { at: '2026-11-03T20:00:00Z', value: '4200.00' },
            { at: '2026-12-03T20:00:00Z', value: '4292.17' },
          ],
        },
      ],
    };

    it('asks for a month first, shows the chart under the holdings, and re-asks on a new range', async () => {
      const fixture = await render({ assets: [HOME, COINS], history: HISTORY });

      expect(historyService.history).toHaveBeenLastCalledWith('1m');
      expect(text(fixture)).toContain('Metals over time');
      expect(text(fixture)).toContain('+$92.17');

      buttonNamed(root(fixture), '1 year').click();
      await settle(fixture);
      expect(historyService.history).toHaveBeenLastCalledWith('1y');
    });

    it('puts the chart before the metal holdings', async () => {
      const fixture = await render({ assets: [HOME, COINS], history: HISTORY });

      const chart = root(fixture).querySelector('app-metal-history');
      const toggle = root(fixture).querySelector('.metal-toggle');
      expect(chart).not.toBeNull();
      expect(toggle).not.toBeNull();
      expect(
        chart!.compareDocumentPosition(toggle!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('asks nothing and shows nothing when no metal is held', async () => {
      const fixture = await render({ assets: [HOME] });

      expect(historyService.history).not.toHaveBeenCalled();
      expect(text(fixture)).not.toContain('Metals over time');
    });

    it('hides the chart, without an error, on a server a release behind', async () => {
      const fixture = await render({ assets: [COINS], history: apiError(404, 'not-found') });

      expect(text(fixture)).not.toContain('Metals over time');
      expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
    });

    it('links each metal holding to its Bought and Sold entries, for a viewer too', async () => {
      const fixture = await render({ assets: [HOME, COINS], role: 'VIEWER', open: ['GOLD'] });

      const links = [...root(fixture).querySelectorAll('a')].filter((a) =>
        a.textContent?.includes('Bought and sold'),
      );
      expect(links).toHaveLength(1);
      expect(links[0].getAttribute('href')).toBe('/assets/ast-0002/entries');
    });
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
