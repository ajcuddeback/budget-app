import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, of, throwError } from 'rxjs';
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
import { currentDate } from '../../../core/period';
import { AccountsService } from '../../accounts/data/accounts.service';
import { DebtsService } from '../../debt/data/debts.service';
import { Asset, Sale } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { MetalHistoryService } from '../data/metal-history.service';
import { ValueHistoryService } from '../data/value-history.service';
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

const EMPTY_VALUES = { kind: 'PROPERTY', currency: 'USD', total: [], series: [] };
const EMPTY_HISTORY = { resolution: 'daily', livePrices: true, currency: 'USD', series: [] };

describe('AssetsPage', () => {
  const assetsService = {
    list: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    metalPrices: vi.fn(),
    sell: vi.fn(),
    undoSale: vi.fn(),
    houseIndex: vi.fn(),
  };
  const accountsService = { list: vi.fn() };
  const debtsService = { list: vi.fn() };
  const historyService = { history: vi.fn() };
  const valueService = { kindHistory: vi.fn() };
  let query: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let navigate: ReturnType<typeof vi.spyOn>;

  async function render(
    options: {
      assets?: readonly Asset[];
      /** What `status=SOLD` answers. */
      sold?: readonly Asset[];
      role?: HouseholdRole;
      live?: boolean;
      history?: unknown;
      open?: readonly string[];
      /** The URL's `tab`. */
      tab?: string;
      values?: unknown;
      /** What the house price index answers (#150); off by default. */
      houseIndex?: unknown;
      /** Every account the household has; one USD and one EUR account by default. */
      accounts?: readonly { id: string; name: string; currency: string; archived: boolean }[];
    } = {},
  ): Promise<ComponentFixture<AssetsPage>> {
    for (const fn of [
      ...Object.values(assetsService),
      debtsService.list,
      accountsService.list,
      historyService.history,
      valueService.kindHistory,
    ]) {
      fn.mockReset();
    }
    const assets = options.assets ?? [HOME, COINS];
    const sold = options.sold ?? [];
    const pageOf = (content: readonly Asset[]) =>
      of({
        content: [...content],
        page: 0,
        size: 200,
        totalElements: content.length,
        totalPages: 1,
      });
    assetsService.list.mockImplementation((status?: string) =>
      pageOf(status === 'SOLD' ? sold : assets),
    );
    const accounts = options.accounts ?? [
      { id: 'acc-1', name: 'Checking', currency: 'USD', archived: false },
      { id: 'acc-2', name: 'Euro savings', currency: 'EUR', archived: false },
    ];
    accountsService.list.mockReturnValue(
      of({
        content: [...accounts],
        page: 0,
        size: 200,
        totalElements: accounts.length,
        totalPages: 1,
      }),
    );
    assetsService.houseIndex.mockReturnValue(
      of(
        options.houseIndex ?? {
          enabled: false,
          source: 'www.fhfa.gov',
          loadedAt: null,
          latest: null,
          states: [],
          metros: [],
        },
      ),
    );
    assetsService.metalPrices.mockReturnValue(
      of({ enabled: options.live ?? true, source: 'api.gold-api.com', prices: [] }),
    );
    historyService.history.mockReturnValue(
      options.history instanceof Error
        ? throwError(() => options.history)
        : of(options.history ?? EMPTY_HISTORY),
    );
    valueService.kindHistory.mockReturnValue(
      options.values instanceof Error
        ? throwError(() => options.values)
        : of(options.values ?? EMPTY_VALUES),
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

    query = new BehaviorSubject(convertToParamMap(options.tab ? { tab: options.tab } : {}));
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
        { provide: AccountsService, useValue: accountsService },
        { provide: MetalHistoryService, useValue: historyService },
        { provide: ValueHistoryService, useValue: valueService },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: query } as unknown as ActivatedRoute,
        },
      ],
    });
    navigate = vi
      .spyOn(TestBed.inject(Router), 'navigate')
      .mockImplementation((_commands, extras) => {
        query.next(convertToParamMap({ tab: String(extras?.queryParams?.['tab']) }));
        return Promise.resolve(true);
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
    const fixture = await render({ tab: 'property' });

    expect(text(fixture)).toContain('Homes and property');
    expect(text(fixture)).not.toContain('Precious metals');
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
    expect(root(fixture).querySelector('#assets-tab-metals')?.getAttribute('aria-selected')).toBe(
      'true',
    );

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
    // Stamp the price now: COINS is built when the file loads, and a long run would age it.
    const takenAt = new Date(Date.now() - 2 * 3600_000).toISOString();
    const fixture = await render({
      assets: [{ ...COINS, price: { ...COINS.price!, takenAt } }],
      open: ['GOLD'],
    });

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
    const fixture = await render({ role: 'VIEWER', tab: 'property' });

    expect(text(fixture)).toContain('$410,000.00');
    // The range switch is a reading control, not a write: every other button is.
    const writes = [...root(fixture).querySelectorAll('button')].filter(
      (button) =>
        !button.closest('.ranges') &&
        !button.classList.contains('metal-toggle') &&
        button.getAttribute('role') !== 'tab',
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

    it('links each metal holding to its Buy and sell page, for a viewer too', async () => {
      const fixture = await render({ assets: [HOME, COINS], role: 'VIEWER', open: ['GOLD'] });

      const links = [...root(fixture).querySelectorAll('a')].filter((a) =>
        a.textContent?.includes('Buy and sell'),
      );
      expect(links).toHaveLength(1);
      expect(links[0].getAttribute('href')).toBe('/assets/ast-0002/entries');
    });
  });

  describe('tabs (#101)', () => {
    const CAR: Asset = {
      ...HOME,
      id: 'ast-0005',
      name: 'Subaru',
      kind: 'VEHICLE',
      value: '16500.0000',
      debtId: null,
      debtName: null,
      debtBalance: null,
      equity: null,
      equityReason: 'no-debt',
    };
    const GUITAR: Asset = {
      ...CAR,
      id: 'ast-0006',
      name: 'Guitar',
      kind: 'OTHER',
      value: '4200.0000',
    };
    const ALL = [GUITAR, CAR, HOME, COINS];

    const tabLabels = (fixture: ComponentFixture<AssetsPage>): string[] =>
      Array.from(root(fixture).querySelectorAll('[role="tab"]')).map((tab) =>
        (tab.textContent ?? '').trim(),
      );
    const tabNamed = (fixture: ComponentFixture<AssetsPage>, name: string): HTMLElement =>
      Array.from(root(fixture).querySelectorAll<HTMLElement>('[role="tab"]')).find(
        (tab) => tab.textContent?.trim() === name,
      )!;
    const press = async (
      fixture: ComponentFixture<AssetsPage>,
      name: string,
      key: string,
    ): Promise<void> => {
      tabNamed(fixture, name).dispatchEvent(
        new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }),
      );
      await settle(fixture);
    };
    const selected = (fixture: ComponentFixture<AssetsPage>): string[] =>
      Array.from(root(fixture).querySelectorAll('[role="tab"][aria-selected="true"]')).map((tab) =>
        (tab.textContent ?? '').trim(),
      );

    it('has one tab per kind held, in the order Metals, Property, Vehicles, Other', async () => {
      const fixture = await render({ assets: ALL });

      expect(tabLabels(fixture)).toEqual(['Metals', 'Property', 'Vehicles', 'Other']);
      expect(root(fixture).querySelector('[role="tablist"]')?.getAttribute('aria-label')).toBe(
        'Kinds of asset',
      );
      expect(selected(fixture)).toEqual(['Metals']);
    });

    it('has no tab for a kind that is not held', async () => {
      const fixture = await render({ assets: [CAR, HOME] });

      expect(tabLabels(fixture)).toEqual(['Property', 'Vehicles']);
    });

    it('has no tabs at all when only one kind is held, and still shows its total and chart', async () => {
      const fixture = await render({ assets: [HOME] });

      expect(root(fixture).querySelector('[role="tablist"]')).toBeNull();
      expect(root(fixture).querySelector('[role="tabpanel"]')).toBeNull();
      expect(root(fixture).querySelector('[data-testid="tab-total"]')?.textContent).toContain(
        '$410,000.00',
      );
      expect(valueService.kindHistory).toHaveBeenCalledWith('PROPERTY', '1m');
      expect(text(fixture)).toContain('Value over time');
    });

    it('shows the open kind only: its total, then its chart, then its assets', async () => {
      const fixture = await render({ assets: ALL, tab: 'vehicles' });

      expect(selected(fixture)).toEqual(['Vehicles']);
      expect(text(fixture)).toContain('Subaru');
      expect(text(fixture)).not.toContain('Home');
      expect(text(fixture)).not.toContain('Guitar');
      const panel = root(fixture).querySelector('[role="tabpanel"]')!;
      expect(panel.getAttribute('aria-labelledby')).toBe('assets-tab-vehicles');
      const total = panel.querySelector('[data-testid="tab-total"]')!;
      const chart = panel.querySelector('app-value-history')!;
      const list = panel.querySelector('ul.rows')!;
      expect(total.textContent).toContain('$16,500.00');
      expect(total.compareDocumentPosition(chart) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(chart.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(valueService.kindHistory).toHaveBeenLastCalledWith('VEHICLE', '1m');
      expect(historyService.history).not.toHaveBeenCalled();
    });

    it('opens the tab the URL names, and falls back to the first for one that is not held', async () => {
      const named = await render({ assets: ALL, tab: 'other' });
      expect(selected(named)).toEqual(['Other']);

      const unheld = await render({ assets: [CAR, HOME], tab: 'metals' });
      expect(selected(unheld)).toEqual(['Property']);

      const nonsense = await render({ assets: ALL, tab: 'nonsense' });
      expect(selected(nonsense)).toEqual(['Metals']);
    });

    it('puts the chosen tab in the URL, keeping the tab it replaces out of the page', async () => {
      const fixture = await render({ assets: ALL });

      tabNamed(fixture, 'Property').click();
      await settle(fixture);

      expect(navigate).toHaveBeenCalledWith([], {
        queryParams: { tab: 'property' },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
      expect(selected(fixture)).toEqual(['Property']);
      expect(text(fixture)).toContain('Home');
      expect(text(fixture)).not.toContain('Sovereigns');
      expect(valueService.kindHistory).toHaveBeenLastCalledWith('PROPERTY', '1m');
    });

    it('keeps Add an asset in the page header on every tab', async () => {
      const fixture = await render({ assets: ALL });

      for (const name of ['Metals', 'Property', 'Vehicles', 'Other']) {
        tabNamed(fixture, name).click();
        await settle(fixture);
        const header = root(fixture).querySelector('.section-head')!;
        expect(header.textContent).toContain('Add an asset');
      }
    });

    it('is a roving-tabindex tablist: only the open tab is in the tab order', async () => {
      const fixture = await render({ assets: ALL, tab: 'property' });

      const indexes = Array.from(root(fixture).querySelectorAll('[role="tab"]')).map((tab) =>
        tab.getAttribute('tabindex'),
      );
      expect(indexes).toEqual(['-1', '0', '-1', '-1']);
      expect(root(fixture).querySelector('[role="tabpanel"]')?.getAttribute('tabindex')).toBe('0');
    });

    it('moves with the arrow keys, wraps, and jumps with Home and End', async () => {
      const fixture = await render({ assets: ALL });

      await press(fixture, 'Metals', 'ArrowRight');
      expect(selected(fixture)).toEqual(['Property']);
      await press(fixture, 'Property', 'ArrowLeft');
      expect(selected(fixture)).toEqual(['Metals']);
      await press(fixture, 'Metals', 'ArrowLeft');
      expect(selected(fixture)).toEqual(['Other']);
      await press(fixture, 'Other', 'ArrowRight');
      expect(selected(fixture)).toEqual(['Metals']);
      await press(fixture, 'Metals', 'End');
      expect(selected(fixture)).toEqual(['Other']);
      await press(fixture, 'Other', 'Home');
      expect(selected(fixture)).toEqual(['Metals']);
      await press(fixture, 'Metals', 'a');
      expect(selected(fixture)).toEqual(['Metals']);
    });

    it('links each non-metal asset to its value history, for a viewer too', async () => {
      const fixture = await render({ assets: ALL, tab: 'property', role: 'VIEWER' });

      const links = [...root(fixture).querySelectorAll('a')].filter((a) =>
        a.textContent?.includes('Value history'),
      );
      expect(links).toHaveLength(1);
      expect(links[0].getAttribute('href')).toBe('/assets/ast-0001/values');
    });
  });

  describe('value over time (#102)', () => {
    const SERIES = (id: string, name: string, points: { day: string; value: string }[]) => ({
      assetId: id,
      name,
      kind: 'PROPERTY',
      currency: 'USD',
      points,
    });
    const HOME_LINE = SERIES('ast-0001', 'Home', [
      { day: '2026-11-05', value: '395000.0000' },
      { day: '2026-11-20', value: '410000.0000' },
      { day: '2026-12-05', value: '410000.0000' },
    ]);

    it('draws a step line per asset: a point where the value changes, held until then', async () => {
      const values = { kind: 'PROPERTY', currency: 'USD', total: [], series: [HOME_LINE] };
      const fixture = await render({ assets: [HOME], values });

      const line = root(fixture).querySelector<SVGPolylineElement>('polyline.chart-line')!;
      const points = line.getAttribute('points')!.trim().split(/\s+/);
      // Three server points become four: the value held at 395,000 up to the 20th, then the rise.
      expect(points).toHaveLength(4);
      const xs = points.map((point) => point.split(',')[0]);
      const ys = points.map((point) => point.split(',')[1]);
      expect(xs[1]).toBe(xs[2]);
      expect(ys[0]).toBe(ys[1]);
      expect(ys[2]).not.toBe(ys[1]);
      expect(text(fixture)).toContain('+$15,000.00');
      expect(text(fixture)).toContain('Home: $395,000.00 on');
    });

    it('draws one chart per asset, and a Total chart when more than one is in the total', async () => {
      const second: Asset = { ...HOME, id: 'ast-0007', name: 'Cabin', debtId: null };
      const values = {
        kind: 'PROPERTY',
        currency: 'USD',
        total: [
          { day: '2026-11-05', value: '500000.0000' },
          { day: '2026-12-05', value: '560000.0000' },
        ],
        series: [
          HOME_LINE,
          SERIES('ast-0007', 'Cabin', [
            { day: '2026-11-05', value: '105000.0000' },
            { day: '2026-12-05', value: '150000.0000' },
          ]),
        ],
      };
      const fixture = await render({ assets: [HOME, second], values });

      const names = Array.from(root(fixture).querySelectorAll('.panel-name')).map((name) =>
        name.textContent?.trim(),
      );
      expect(names).toEqual(['Total', 'Home', 'Cabin']);
      expect(root(fixture).querySelectorAll('polyline.chart-line')).toHaveLength(3);
    });

    it('asks again when the range changes', async () => {
      const values = { kind: 'PROPERTY', currency: 'USD', total: [], series: [HOME_LINE] };
      const fixture = await render({ assets: [HOME], values });

      buttonNamed(root(fixture), '1 year').click();
      await settle(fixture);

      expect(valueService.kindHistory).toHaveBeenLastCalledWith('PROPERTY', '1y');
    });

    it('says an asset with one value so far has no line yet', async () => {
      const values = {
        kind: 'PROPERTY',
        currency: 'USD',
        total: [],
        series: [SERIES('ast-0001', 'Home', [{ day: '2026-12-05', value: '410000.0000' }])],
      };
      const fixture = await render({ assets: [HOME], values });

      expect(text(fixture)).toContain('One value so far.');
      expect(root(fixture).querySelector('polyline.chart-line')).toBeNull();
    });

    it('hides the chart, without an error, on a server a release behind', async () => {
      const fixture = await render({ assets: [HOME], values: apiError(404, 'not-found') });

      expect(text(fixture)).not.toContain('Value over time');
      expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
      expect(text(fixture)).toContain('Home');
    });

    it('says a failed read, and can try again, while the assets stay', async () => {
      const fixture = await render({ assets: [HOME], values: apiError(500, 'internal') });

      expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
      expect(buttonNamed(root(fixture), 'Try again')).toBeTruthy();
      expect(text(fixture)).toContain('Home');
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

  it('draws Value over time again after a save, so the chart shows the new value', async () => {
    const fixture = await render({ assets: [HOME] });
    assetsService.update.mockReturnValue(of(HOME));
    const before = valueService.kindHistory.mock.calls.length;

    buttonNamed(root(fixture), /Edit/).click();
    await settle(fixture);
    type(root(fixture), '#asset-value', '415000');
    buttonNamed(dialog(fixture), 'Save').click();
    await settle(fixture);

    expect(valueService.kindHistory.mock.calls.length).toBeGreaterThan(before);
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
  describe('sell and the Sold list (#103)', () => {
    const SOLD_HOME: Asset = {
      ...HOME,
      id: 'ast-0009',
      name: 'Old flat',
      value: '0.0000',
      debtId: null,
      debtName: null,
      equity: null,
      sold: true,
      soldOn: '2026-11-20',
      soldAmount: '250000.0000',
      soldTransactionId: 'txn-1',
      soldAccountId: 'acc-1',
    };
    const SOLD_COINS: Asset = {
      ...COINS,
      id: 'ast-0008',
      name: 'Old sovereigns',
      quantity: '0.000000',
      value: '0.0000',
      sold: true,
      soldOn: null,
    };
    const sale = (over: Partial<Sale> = {}): Sale => ({
      assetId: 'ast-0001',
      kind: 'PROPERTY',
      date: currentDate(),
      received: '420000.0000',
      currency: 'USD',
      entryId: null,
      quantity: null,
      holdingQuantity: null,
      soldOut: true,
      transactionId: 'txn-9',
      accountId: 'acc-1',
      costBasis: null,
      gain: null,
      version: 2,
      ...over,
    });
    const dialogButton = (fixture: ComponentFixture<AssetsPage>, name: string) =>
      [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')].find(
        (button) => button.textContent?.trim() === name,
      );

    it('asks for the active and the sold list by name', async () => {
      await render({ assets: [HOME], sold: [SOLD_HOME] });

      expect(assetsService.list).toHaveBeenCalledWith('ACTIVE');
      expect(assetsService.list).toHaveBeenCalledWith('SOLD');
    });

    it('lists a sold asset under Sold with its date and amount, outside the active list', async () => {
      const fixture = await render({ assets: [COINS, HOME], sold: [SOLD_HOME], tab: 'property' });

      const sold = root(fixture).querySelector('section[aria-labelledby="assets-sold-PROPERTY"]');
      expect(sold?.textContent).toContain('Old flat');
      expect(sold?.textContent).toContain('Sold Nov 20, 2026 for $250,000.00');
      // The name is the link to its value history, so the row has one button of its own (#105).
      const link = sold?.querySelector('a');
      expect(link?.getAttribute('href')).toBe('/assets/ast-0009/values');
      expect(link?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Old flat Value history');
      expect([...(sold?.querySelectorAll('a, button') ?? [])]).toHaveLength(2);
      const active = root(fixture).querySelector('section[aria-labelledby="assets-PROPERTY"]');
      expect(active?.textContent).not.toContain('Old flat');
      // Totals are of active assets only: the sold flat is not in the tab's total.
      expect(root(fixture).querySelector('[data-testid="tab-total"]')?.textContent).toContain(
        '$410,000.00',
      );
    });

    it('shows a metal holding sold to zero on the Metals tab, linking to its holding page', async () => {
      const fixture = await render({ assets: [HOME], sold: [SOLD_COINS], tab: 'metals' });

      const sold = root(fixture).querySelector(
        'section[aria-labelledby="assets-sold-PRECIOUS_METAL"]',
      );
      expect(sold?.textContent).toContain('Old sovereigns');
      const link = sold?.querySelector('a');
      expect(link?.getAttribute('href')).toBe('/assets/ast-0008/entries');
      // A metal's sale is undone in its history, not from here.
      expect(sold?.querySelector('button')).toBeNull();
    });

    it('gives a kind that holds only sold assets its tab', async () => {
      const fixture = await render({ assets: [HOME], sold: [SOLD_COINS] });

      expect(text(fixture)).toContain('Metals');
      expect(text(fixture)).toContain('Sold');
    });

    it('sells a whole home into an account and says what happened', async () => {
      const fixture = await render({ assets: [HOME] });
      assetsService.sell.mockReturnValue(of(sale()));

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('#holding-quantity')).toBeNull();
      type(root(fixture), '#holding-amount', '420000');
      const select = root(fixture).querySelector<HTMLSelectElement>('#holding-account')!;
      select.value = 'acc-1';
      select.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      dialogButton(fixture, 'Sell')?.click();
      await settle(fixture);

      expect(assetsService.sell).toHaveBeenCalledWith('ast-0001', {
        date: currentDate(),
        amount: '420000',
        intoAccountId: 'acc-1',
      });
      const said = root(fixture).querySelector('[data-testid="sold-notice"]')?.textContent;
      expect(said?.replace(/\s+/g, ' ')).toContain('Sold Home for $420,000.00 into Checking.');
    });

    it('with no account records the sale alone and says no money moved', async () => {
      const fixture = await render({ assets: [HOME] });
      assetsService.sell.mockReturnValue(of(sale({ accountId: null, transactionId: null })));

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);
      // The one matching account is preselected; the person chooses No account.
      const select = root(fixture).querySelector<HTMLSelectElement>('#holding-account')!;
      select.value = '';
      select.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain(
        'No money will move. This records the sale only.',
      );
      type(root(fixture), '#holding-amount', '420000');
      dialogButton(fixture, 'Sell')?.click();
      await settle(fixture);

      expect(assetsService.sell.mock.calls[0][1]).toEqual({
        date: currentDate(),
        amount: '420000',
      });
      expect(text(fixture)).toContain('Sold Home for $420,000.00. No money moved.');
    });

    it('preselects Into when exactly one open account is in the right currency (#105)', async () => {
      const fixture = await render({ assets: [HOME] });
      assetsService.sell.mockReturnValue(of(sale()));

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);
      const select = root(fixture).querySelector<HTMLSelectElement>('#holding-account')!;
      expect(select.value).toBe('acc-1');
      expect([...select.options].map((o) => o.textContent?.trim())).toEqual([
        'No account',
        'Checking',
      ]);
      expect(root(fixture).querySelector('[data-testid="money-note"]')?.textContent).toContain(
        "added to this account's balance",
      );
      type(root(fixture), '#holding-amount', '420000');
      dialogButton(fixture, 'Sell')?.click();
      await settle(fixture);

      expect(assetsService.sell.mock.calls[0][1]).toEqual({
        date: currentDate(),
        amount: '420000',
        intoAccountId: 'acc-1',
      });
    });

    it('preselects nothing with two matching accounts, ignoring archived and foreign ones', async () => {
      const two = await render({
        assets: [HOME],
        accounts: [
          { id: 'acc-1', name: 'Checking', currency: 'USD', archived: false },
          { id: 'acc-3', name: 'Savings', currency: 'USD', archived: false },
        ],
      });
      buttonNamed(root(two), /^\s*Sell/).click();
      await settle(two);
      expect(root(two).querySelector<HTMLSelectElement>('#holding-account')!.value).toBe('');
      two.destroy();

      const one = await render({
        assets: [HOME],
        accounts: [
          { id: 'acc-1', name: 'Checking', currency: 'USD', archived: false },
          { id: 'acc-3', name: 'Old savings', currency: 'USD', archived: true },
          { id: 'acc-2', name: 'Euro savings', currency: 'EUR', archived: false },
        ],
      });
      buttonNamed(root(one), /^\s*Sell/).click();
      await settle(one);
      expect(root(one).querySelector<HTMLSelectElement>('#holding-account')!.value).toBe('acc-1');
    });

    it('puts the currency in the one bracket of the amount label (#105)', async () => {
      const fixture = await render({ assets: [HOME] });

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);

      const label = root(fixture).querySelector('label[for="holding-amount"]')?.textContent;
      expect(label?.replace(/\s+/g, ' ').trim()).toBe('What you got (USD)');
    });

    it('shows a refusal that has its own sentence once, not again under a field (#105)', async () => {
      const fixture = await render({ assets: [HOME] });
      assetsService.sell.mockReturnValue(
        throwError(() =>
          apiError(400, 'metal-quantity-negative', { date: '2026-11-15' }, ['quantity']),
        ),
      );

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);
      type(root(fixture), '#holding-amount', '420000');
      dialogButton(fixture, 'Sell')?.click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('less than zero on');
      expect(dialog.textContent).not.toContain('was not accepted');
    });

    it('keeps the dialog open and says why when the sale is refused', async () => {
      const fixture = await render({ assets: [HOME] });
      assetsService.sell.mockReturnValue(throwError(() => apiError(409, 'asset-already-sold')));

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);
      type(root(fixture), '#holding-amount', '420000');
      dialogButton(fixture, 'Sell')?.click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')?.textContent).toContain('already sold');
    });

    it('undoes a whole sale after saying the money comes back out of the account', async () => {
      const fixture = await render({ assets: [COINS], sold: [SOLD_HOME], tab: 'property' });
      assetsService.undoSale.mockReturnValue(of(undefined));

      buttonNamed(root(fixture), /Undo sale/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain(
        'Old flat is back in your assets, and $250,000.00 comes out of Checking.',
      );
      dialogButton(fixture, 'Undo sale')?.click();
      await settle(fixture);

      expect(assetsService.undoSale).toHaveBeenCalledWith('ast-0009');
      expect(text(fixture)).toContain('Sale undone. Old flat is back in your assets.');
    });

    it.each([
      ['asset-sale-settled', 'The deposit is matched to your bank'],
      ['asset-not-sold', "This isn't sold"],
      ['record-busy', 'Someone else is changing this right now'],
      ['stale-version', 'Somebody else changed this'],
    ])('shows %s when the undo is refused', async (code, words) => {
      const fixture = await render({ assets: [COINS], sold: [SOLD_HOME], tab: 'property' });
      assetsService.undoSale.mockReturnValue(throwError(() => apiError(409, code)));

      buttonNamed(root(fixture), /Undo sale/).click();
      await settle(fixture);
      dialogButton(fixture, 'Undo sale')?.click();
      await settle(fixture);

      expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain(words);
      expect(text(fixture)).toContain('Old flat');
    });

    it('says no account changes when the sale recorded none', async () => {
      const fixture = await render({
        assets: [COINS],
        sold: [{ ...SOLD_HOME, soldAccountId: null, soldTransactionId: null }],
        tab: 'property',
      });

      buttonNamed(root(fixture), /Undo sale/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')?.textContent).toContain(
        'Old flat is back in your assets. No account changes.',
      );
    });

    it('shows a viewer the Sold list and no Sell or Undo', async () => {
      const fixture = await render({
        assets: [HOME, COINS],
        sold: [SOLD_HOME],
        role: 'VIEWER',
        tab: 'property',
      });

      expect(text(fixture)).toContain('Old flat');
      const names = [...root(fixture).querySelectorAll('button')].map((b) => b.textContent ?? '');
      expect(names.filter((name) => /Sell|Undo|Edit|Delete|Add an asset/.test(name))).toEqual([]);
    });

    it('adds a metal holding with what was paid and the account it came From', async () => {
      const fixture = await render({ assets: [] });
      assetsService.create.mockReturnValue(of(COINS));

      buttonNamed(root(fixture), 'Add an asset').click();
      await settle(fixture);
      const kind = root(fixture).querySelector<HTMLSelectElement>('#asset-kind')!;
      kind.value = 'PRECIOUS_METAL';
      kind.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      type(root(fixture), '#asset-name', 'Krugerrands');
      const metal = root(fixture).querySelector<HTMLSelectElement>('#asset-metal')!;
      metal.value = 'GOLD';
      metal.dispatchEvent(new Event('change', { bubbles: true }));
      type(root(fixture), '#asset-quantity', '2');
      type(root(fixture), '#asset-purity', '0.9167');
      type(root(fixture), '#asset-value', '4000');
      type(root(fixture), '#asset-paid', '3900');
      const from = root(fixture).querySelector<HTMLSelectElement>('#asset-paid-from')!;
      expect([...from.options].map((o) => o.textContent?.trim())).toEqual([
        'No account',
        'Checking',
      ]);
      from.value = 'acc-1';
      from.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      buttonNamed(dialog(fixture), 'Add an asset').click();
      await settle(fixture);

      expect(assetsService.create.mock.calls[0][0]).toMatchObject({
        paid: '3900',
        paidFromAccountId: 'acc-1',
      });
    });

    it('does not send an account for a purchase with no amount', async () => {
      const fixture = await render({ assets: [] });

      buttonNamed(root(fixture), 'Add an asset').click();
      await settle(fixture);
      const kind = root(fixture).querySelector<HTMLSelectElement>('#asset-kind')!;
      kind.value = 'PRECIOUS_METAL';
      kind.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      type(root(fixture), '#asset-name', 'Krugerrands');
      const metal = root(fixture).querySelector<HTMLSelectElement>('#asset-metal')!;
      metal.value = 'GOLD';
      metal.dispatchEvent(new Event('change', { bubbles: true }));
      type(root(fixture), '#asset-quantity', '2');
      type(root(fixture), '#asset-purity', '0.9167');
      type(root(fixture), '#asset-value', '4000');
      const from = root(fixture).querySelector<HTMLSelectElement>('#asset-paid-from')!;
      from.value = 'acc-1';
      from.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      buttonNamed(dialog(fixture), 'Add an asset').click();
      await settle(fixture);

      expect(assetsService.create).not.toHaveBeenCalled();
    });
  });
  describe('a way in to an estimate (#173)', () => {
    const CAR: Asset = {
      ...HOME,
      id: 'ast-0009',
      name: 'Civic',
      kind: 'VEHICLE',
      debtId: null,
      debtName: null,
      debtBalance: null,
      debtCurrency: null,
      equity: null,
      equityReason: 'no-debt',
      estimate: null,
      vehicle: {
        modelYear: 2021,
        make: 'Honda',
        model: 'Civic',
        trim: null,
        vinEnding: null,
        purchasePrice: null,
        purchaseDate: null,
        boughtNew: null,
        newCarFirstYear: false,
        estimateRate: '15.0',
        estimateFrom: 'PURCHASE',
        estimateStartValue: null,
        estimateStartDate: null,
        estimateShowsFrom: null,
      },
    };
    const INDEX_ON = {
      enabled: true,
      source: 'www.fhfa.gov',
      loadedAt: '2026-12-01T00:00:00Z',
      latest: '2026-Q3',
      states: [{ placeId: 'OH', name: 'Ohio' }],
      metros: [],
    };
    const promptFor = (fixture: ComponentFixture<AssetsPage>, label: string) =>
      [...root(fixture).querySelectorAll<HTMLElement>('.prompt')].find((el) =>
        el.textContent?.includes(label),
      );

    it("offers a car's estimate, opening its details with the estimate ticked", async () => {
      const fixture = await render({ assets: [CAR] });

      const prompt = promptFor(fixture, 'Estimate its value from what you paid');
      expect(prompt?.getAttribute('href')).toBe('/assets/ast-0009/values?details=estimate');
    });

    it('offers nothing for a car already estimated, or to a viewer', async () => {
      let fixture = await render({ assets: [{ ...CAR, estimate: 'DEPRECIATION' }] });
      expect(promptFor(fixture, 'Estimate its value')).toBeUndefined();

      fixture = await render({ assets: [CAR], role: 'VIEWER' });
      expect(promptFor(fixture, 'Estimate its value')).toBeUndefined();
    });

    it('offers house prices only once the index is on and downloaded', async () => {
      let fixture = await render({ assets: [{ ...HOME, estimate: null }] });
      expect(promptFor(fixture, 'Follow house prices')).toBeUndefined();

      fixture = await render({
        assets: [{ ...HOME, estimate: null }],
        houseIndex: { ...INDEX_ON, states: [] },
      });
      expect(promptFor(fixture, 'Follow house prices')).toBeUndefined();

      fixture = await render({
        assets: [{ ...HOME, estimate: 'HOUSE_PRICE_INDEX' }],
        houseIndex: INDEX_ON,
      });
      expect(promptFor(fixture, 'Follow house prices')).toBeUndefined();

      fixture = await render({
        assets: [{ ...HOME, estimate: null }],
        houseIndex: INDEX_ON,
        role: 'VIEWER',
      });
      expect(promptFor(fixture, 'Follow house prices')).toBeUndefined();
    });

    it("opens the home's form with Follow house prices ticked, saying no address is sent", async () => {
      const fixture = await render({ assets: [{ ...HOME, estimate: null }], houseIndex: INDEX_ON });

      promptFor(fixture, 'Follow house prices in your area')!.click();
      await settle(fixture);

      const box = dialog(fixture).querySelector<HTMLInputElement>(
        'input[formcontrolname="followIndex"]',
      )!;
      expect(box.checked).toBe(true);
      expect(dialog(fixture).querySelector('#asset-index-place')).not.toBeNull();
      expect(dialog(fixture).textContent).toContain('Your address isn’t needed or sent.');
    });

    it("links a car's Edit to its details", async () => {
      const fixture = await render({ assets: [CAR] });

      buttonNamed(root(fixture), /Edit\s+Civic/).click();
      await settle(fixture);

      const link = [...dialog(fixture).querySelectorAll('a')].find((a) =>
        a.textContent?.includes('Edit car details'),
      );
      expect(link?.getAttribute('href')).toBe('/assets/ast-0009/values?details=edit');
    });
  });
});
