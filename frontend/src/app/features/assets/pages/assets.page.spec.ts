import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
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
import { IconComponent } from '../../../shared/components/icon.component';
import { ChartSeries, LineChartComponent } from '../../../shared/components/line-chart.component';
import { AccountsService } from '../../accounts/data/accounts.service';
import { DebtsService } from '../../debt/data/debts.service';
import { Asset, NetWorth, Sale } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { MetalHistoryService } from '../data/metal-history.service';
import { AssetsPage } from './assets.page';

const HOME: Asset = {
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

const COINS: Asset = {
  ...HOME,
  id: 'ast-0002',
  name: 'Sovereigns',
  kind: 'PRECIOUS_METAL',
  valuation: 'LIVE_PRICE',
  value: '5511.5800',
  valueAsOf: null,
  metal: 'GOLD',
  quantity: '79.880000',
  unit: 'GRAM',
  purity: '0.9167',
  price: { price: '2341.1000', currency: 'USD', takenAt: '2026-12-27T09:00:00Z' },
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
};

const GUITAR: Asset = {
  ...HOME,
  id: 'ast-0003',
  name: '1968 Gibson guitar',
  kind: 'OTHER',
  value: '4200.0000',
  valueAsOf: '2026-07-12',
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
};

const FUND: Asset = {
  ...GUITAR,
  id: 'ast-0004',
  name: 'Brokerage',
  kind: 'INVESTMENT',
  value: '12000.0000',
  valueAsOf: '2026-08-20',
  valueSource: 'BANK',
  bankLinked: true,
};

const WORTH: NetWorth = {
  currency: 'USD',
  netWorth: '1.0000',
  assets: '26783.4100',
  accounts: '0.0000',
  debts: '0.0000',
  assetsByKind: [],
  notInTotal: [],
  trend: [],
  assetCount: 2,
};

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
    netWorth: vi.fn(),
  };
  const accountsService = { list: vi.fn() };
  const debtsService = { list: vi.fn() };
  const historyService = { history: vi.fn() };

  // A day is said without its year only in the year it is read.
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-27T12:00:00Z'));
  });
  afterEach(() => vi.useRealTimers());

  async function render(
    options: {
      assets?: readonly Asset[];
      /** What `status=SOLD` answers. */
      sold?: readonly Asset[];
      role?: HouseholdRole;
      live?: boolean;
      history?: unknown;
      /** What `GET /api/net-worth` answers, or an error. */
      worth?: NetWorth | Error;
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
    const worth = options.worth ?? WORTH;
    assetsService.netWorth.mockReturnValue(
      worth instanceof Error ? throwError(() => worth) : of(worth),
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
        { provide: AccountsService, useValue: accountsService },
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
  const words = (element: Element | null | undefined): string =>
    element?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const cardOf = (fixture: ComponentFixture<AssetsPage>, id: string): HTMLElement | null =>
    root(fixture).querySelector<HTMLElement>(`[data-testid="asset-${id}"]`);
  const dialog = (fixture: ComponentFixture<AssetsPage>): HTMLElement => {
    const found = root(fixture).querySelector<HTMLElement>('dialog');
    if (!found) {
      throw new Error('no dialog is open');
    }
    return found;
  };

  it('heads the page with what it is all worth, from the server’s net worth', async () => {
    const fixture = await render();

    expect(words(root(fixture).querySelector('h1'))).toBe('Things you own');
    expect(words(root(fixture).querySelector('[data-testid="assets-worth"]'))).toBe(
      'Worth $26,783.41 today. It counts toward your net worth.',
    );
    expect(assetsService.netWorth).toHaveBeenCalledTimes(1);
  });

  it('leaves the worth sentence out, and keeps the cards, when net worth cannot be read', async () => {
    const fixture = await render({ worth: apiError(500, 'internal-error') });

    expect(root(fixture).querySelector('[data-testid="assets-worth"]')).toBeNull();
    expect(cardOf(fixture, 'ast-0001')).not.toBeNull();
    expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
  });

  it('puts each asset in its group, in the fixed order, leaving out groups with nothing', async () => {
    const fixture = await render({ assets: [GUITAR, COINS, HOME] });

    const headings = [...root(fixture).querySelectorAll('.group-name')].map(words);
    expect(headings).toEqual(['Homes', 'Precious metals', 'Everything else']);
    const titles = [...root(fixture).querySelectorAll('h3')].map(words);
    expect(titles).toEqual(['Home', 'Sovereigns', '1968 Gibson guitar']);
  });

  describe('charts first, then the list by type (0.9.1)', () => {
    const TREND_WORTH: NetWorth = {
      ...WORTH,
      assetsByKind: [
        { kind: 'PROPERTY', total: '410000.0000', count: 1 },
        { kind: 'PRECIOUS_METAL', total: '5511.5800', count: 1 },
      ],
      trend: [
        { month: '2026-10', asOf: '2026-10-31', assets: '400000.0000' },
        { month: '2026-11', asOf: '2026-11-30', assets: '412000.0000' },
        { month: '2026-12', asOf: '2026-12-27', assets: '415511.5800' },
      ],
    };

    it('puts Value over time, By type and Metals over time above every group', async () => {
      const fixture = await render({ assets: [HOME, COINS], worth: TREND_WORTH });

      const order = [
        ...root(fixture).querySelectorAll(
          '[data-testid="assets-overview"], app-metal-history, section.group',
        ),
      ].map((el) => el.getAttribute('data-testid') ?? el.tagName.toLowerCase());
      expect(order).toEqual([
        'assets-overview',
        'app-metal-history',
        'group-homes',
        'group-metals',
      ]);
      expect(text(fixture)).toContain('Value over time');
      const chart = fixture.debugElement.query(By.directive(LineChartComponent));
      const series = chart.componentInstance.series() as readonly ChartSeries[];
      expect(series).toHaveLength(1);
      expect(series[0].points.map((point) => point.amount)).toEqual([
        '400000.0000',
        '412000.0000',
        '415511.5800',
      ]);
    });

    it('says each type’s count and the server’s subtotal, in the summary and on its group', async () => {
      const fixture = await render({ assets: [HOME, COINS], worth: TREND_WORTH });

      const types = [...root(fixture).querySelectorAll('[data-testid="assets-by-type"] li')].map(
        words,
      );
      expect(types).toEqual(['Homes 1 thing$410,000.00', 'Precious metals 1 thing$5,511.58']);
      const homes = root(fixture).querySelector('#group-toggle-homes');
      expect(words(homes?.querySelector('.group-count'))).toBe('1 thing');
      expect(words(homes?.querySelector('.group-total'))).toBe('$410,000.00');
    });

    it('draws no line with fewer than two month ends, and keeps By type', async () => {
      const fixture = await render({ assets: [HOME], worth: { ...TREND_WORTH, trend: [] } });

      expect(fixture.debugElement.query(By.directive(LineChartComponent))).toBeNull();
      expect(root(fixture).querySelector('[data-testid="assets-by-type"]')).not.toBeNull();
      expect(root(fixture).querySelector('[data-testid="assets-jump"]')).toBeNull();
    });

    it('starts a group of more than four folded, and unfolds it from its heading', async () => {
      const metals = Array.from({ length: 5 }, (_, i) => ({
        ...COINS,
        id: `ast-m${i}`,
        name: `Coin ${i}`,
      }));
      const fixture = await render({ assets: [HOME, ...metals], worth: TREND_WORTH });

      const toggle = root(fixture).querySelector<HTMLButtonElement>('#group-toggle-metals')!;
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(root(fixture).querySelector<HTMLElement>('#group-body-metals')!.hidden).toBe(true);
      expect(
        root(fixture).querySelector('#group-toggle-homes')!.getAttribute('aria-expanded'),
      ).toBe('true');

      toggle.click();
      await settle(fixture);
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(root(fixture).querySelector<HTMLElement>('#group-body-metals')!.hidden).toBe(false);
    });

    it('jumps to a folded group from its type chip, unfolding it', async () => {
      const metals = Array.from({ length: 6 }, (_, i) => ({
        ...COINS,
        id: `ast-m${i}`,
        name: `Coin ${i}`,
      }));
      const fixture = await render({ assets: [HOME, ...metals], worth: TREND_WORTH });

      const chips = [
        ...root(fixture).querySelectorAll<HTMLButtonElement>('[data-testid="assets-jump"] button'),
      ];
      expect(chips.map(words)).toEqual(['Homes', 'Precious metals']);
      chips[1].click();
      await settle(fixture);
      expect(
        root(fixture).querySelector('#group-toggle-metals')!.getAttribute('aria-expanded'),
      ).toBe('true');
    });
  });

  it('gives a card its kind’s icon, its name as a link to its page, a meta line and its value', async () => {
    const fixture = await render({ assets: [HOME, COINS, FUND] });
    const home = cardOf(fixture, 'ast-0001');

    const icons = fixture.debugElement
      .queryAll(By.directive(IconComponent))
      .filter((icon) => icon.nativeElement.closest('.asset-icon'))
      .map((icon) => (icon.componentInstance as IconComponent).name());
    expect(icons).toEqual(['house', 'coins', 'chart']);
    expect(home?.querySelector('h3 a')?.getAttribute('href')).toBe('/assets/ast-0001/values');
    expect(cardOf(fixture, 'ast-0002')?.querySelector('h3 a')?.getAttribute('href')).toBe(
      '/assets/ast-0002/entries',
    );
    expect(cardOf(fixture, 'ast-0004')?.querySelector('h3 a')?.getAttribute('href')).toBe(
      '/assets/ast-0004/holdings',
    );
    expect(words(home?.querySelector('.asset-meta'))).toBe('Home · tied to the Mortgage');
    expect(words(cardOf(fixture, 'ast-0002')?.querySelector('.asset-meta'))).toBe(
      '79.88 g of gold',
    );
    expect(words(home?.querySelector('.asset-value'))).toBe('$410,000.00');
  });

  describe('the source line, always in words', () => {
    const source = (fixture: ComponentFixture<AssetsPage>, id: string) =>
      words(cardOf(fixture, id)?.querySelector('[data-testid="source"] > span:last-child'));
    const chip = (fixture: ComponentFixture<AssetsPage>, id: string) =>
      cardOf(fixture, id)?.querySelector('app-chip') ?? null;

    it('says a typed value is yours, and its day', async () => {
      const fixture = await render({ assets: [HOME] });

      expect(source(fixture, 'ast-0001')).toBe('Your value · Nov 2');
      expect(chip(fixture, 'ast-0001')).toBeNull();
    });

    it('gives the year of a value from another year', async () => {
      const fixture = await render({ assets: [{ ...HOME, valueAsOf: '2025-08-15' }] });

      expect(source(fixture, 'ast-0001')).toBe('Your value · Aug 15, 2025');
    });

    it('marks a car’s curve and a house price estimate with the Estimate chip', async () => {
      const car: Asset = {
        ...HOME,
        id: 'ast-0009',
        kind: 'VEHICLE',
        valueSource: 'ESTIMATE',
        valueAsOf: '2026-08-15',
      };
      const home: Asset = { ...HOME, valueSource: 'INDEX', estimate: 'HOUSE_PRICE_INDEX' };
      const fixture = await render({ assets: [home, car] });

      expect(source(fixture, 'ast-0009')).toBe('Estimate · Aug 15');
      expect(words(chip(fixture, 'ast-0009'))).toBe('Estimate');
      expect(source(fixture, 'ast-0001')).toBe('Estimate · Nov 2');
      expect(chip(fixture, 'ast-0001')).not.toBeNull();
    });

    it('says a live price and the time it was taken, and its day once a day old', async () => {
      const fixture = await render({ assets: [COINS] });
      expect(source(fixture, 'ast-0002')).toMatch(/^Live price · \d{1,2}:\d{2}\s?[AP]M$/);
      expect(chip(fixture, 'ast-0002')).toBeNull();

      const old = await render({
        assets: [{ ...COINS, price: { ...COINS.price!, takenAt: '2026-12-20T09:00:00Z' } }],
      });
      expect(source(old, 'ast-0002')).toBe('Live price · Dec 20');
    });

    it('says a bank’s figure came from the bank, and when the bank cannot be reached', async () => {
      const failing: Asset = {
        ...FUND,
        bankCheck: { checkedAt: '2026-12-01T09:00:00Z', failing: true },
      };
      const fixture = await render({ assets: [failing] });

      expect(source(fixture, 'ast-0004')).toBe('From your bank · Aug 20');
      expect(text(fixture)).toContain('Dec 1, 2026');
    });

    it('says a live holding with no price has no value yet, rather than showing zero', async () => {
      const fixture = await render({ assets: [{ ...COINS, value: null, price: null }] });

      expect(source(fixture, 'ast-0002')).toContain('No spot price yet.');
      expect(words(cardOf(fixture, 'ast-0002')?.querySelector('.asset-value'))).toBe(
        'No value yet',
      );
      expect(text(fixture)).not.toContain('$0.00');
    });
  });

  it('says what a home still owes and what is yours outright, as the server worked out', async () => {
    const fixture = await render({ assets: [HOME] });

    const lines = [...(cardOf(fixture, 'ast-0001')?.querySelectorAll('.debt-line') ?? [])].map(
      (line) => `${words(line.querySelector('dt'))} ${words(line.querySelector('dd'))}`,
    );
    expect(lines).toEqual(['Mortgage still owed -$268,000.00', 'Yours outright $142,000.00']);
  });

  it('says why there is no outright figure when the server has none', async () => {
    const fixture = await render({
      assets: [{ ...HOME, value: null, equity: null, equityReason: 'no-value' }],
    });

    expect(text(fixture)).toContain("What's yours outright shows once this has a value.");
    expect(text(fixture)).not.toContain('Yours outright $');
  });

  it('marks a value in another currency as left out of net worth', async () => {
    const fixture = await render({ assets: [{ ...HOME, currency: 'EUR', debtId: null }] });

    expect(text(fixture)).toContain('In EUR: shown here, not added to your net worth.');
  });

  it('gives a writer each card’s actions: Update the value, I sold it and Delete', async () => {
    const fixture = await render({ assets: [GUITAR] });

    const actions = [
      ...(cardOf(fixture, 'ast-0003')?.querySelectorAll('.asset-actions > *') ?? []),
    ].map((el) => words(el).replace(' 1968 Gibson guitar', ''));
    expect(actions).toEqual(['Update the value', 'I sold it', 'Delete']);
  });

  it('sends a metal’s I sold it to its Buy and sell page', async () => {
    const fixture = await render({ assets: [COINS] });

    const sold = [
      ...(cardOf(fixture, 'ast-0002')?.querySelectorAll('.asset-actions a') ?? []),
    ].find((a) => a.textContent?.includes('I sold it'));
    expect(sold?.getAttribute('href')).toBe('/assets/ast-0002/entries');
  });

  it('shows a viewer every figure and no control but the chart’s range and the folds', async () => {
    const fixture = await render({ role: 'VIEWER', assets: [HOME, COINS, GUITAR] });

    expect(text(fixture)).toContain('$410,000.00');
    expect(text(fixture)).toContain('Your value · Nov 2');
    expect(root(fixture).querySelector('.asset-actions')).toBeNull();
    expect(text(fixture)).not.toContain('Add something');
    const writes = [...root(fixture).querySelectorAll('button')].filter(
      (button) =>
        !button.closest('app-metal-history') &&
        !button.closest('.jump') &&
        !button.classList.contains('group-toggle'),
    );
    expect(writes).toHaveLength(0);
    expect(cardOf(fixture, 'ast-0001')?.querySelector('h3 a')?.getAttribute('href')).toBe(
      '/assets/ast-0001/values',
    );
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

    it('shows the chart above the groups, a month first, and re-asks on a new range', async () => {
      const fixture = await render({ assets: [HOME, COINS], history: HISTORY });

      expect(historyService.history).toHaveBeenLastCalledWith('1m');
      const chart = root(fixture).querySelector('app-metal-history');
      expect(chart?.closest('section.group')).toBeNull();
      expect(
        chart!.compareDocumentPosition(root(fixture).querySelector('section.group')!) &
          Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(text(fixture)).toContain('+$92.17');

      buttonNamed(root(fixture), '1 year').click();
      await settle(fixture);
      expect(historyService.history).toHaveBeenLastCalledWith('1y');
    });

    it('asks nothing and shows nothing when no metal is held', async () => {
      const fixture = await render({ assets: [HOME] });

      expect(historyService.history).not.toHaveBeenCalled();
      expect(root(fixture).querySelector('app-metal-history')).toBeNull();
    });

    it('hides the chart, without an error, on a server a release behind', async () => {
      const fixture = await render({ assets: [COINS], history: apiError(404, 'not-found') });

      expect(root(fixture).querySelector('app-metal-history')).toBeNull();
      expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
    });
  });

  it('shows the empty state with Add something when nothing is owned', async () => {
    const fixture = await render({ assets: [] });

    expect(text(fixture)).toContain('Nothing here yet');
    expect(text(fixture)).toContain("A home, a car, gold or anything you'd sell.");
    expect(buttonNamed(root(fixture), 'Add something')).toBeTruthy();
    expect(root(fixture).querySelectorAll('.group')).toHaveLength(0);
    // The calm mascot, once: the shared mascot note.
    expect(root(fixture).querySelectorAll('app-mascot-note')).toHaveLength(1);
  });

  it('shows a viewer the empty state without Add something', async () => {
    const fixture = await render({ assets: [], role: 'VIEWER' });

    expect(text(fixture)).toContain('Nothing here yet');
    expect(text(fixture)).not.toContain('Add something');
  });

  it('says a failed read and offers to try again', async () => {
    const fixture = await render();
    assetsService.list.mockReturnValue(throwError(() => apiError(500, 'internal-error')));
    (fixture.componentInstance as unknown as { load(): Promise<void> }).load();
    await settle(fixture);

    expect(buttonNamed(root(fixture), 'Try again')).toBeTruthy();
    expect(cardOf(fixture, 'ast-0001')).toBeNull();
  });

  it('adds a home with its value, date and the loan it secures', async () => {
    const fixture = await render({ assets: [] });
    assetsService.create.mockReturnValue(of(HOME));

    buttonNamed(root(fixture), 'Add something').click();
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

    buttonNamed(root(fixture), 'Add something').click();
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

    buttonNamed(root(fixture), 'Add something').click();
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

    buttonNamed(root(fixture), 'Update the value').click();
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

    buttonNamed(root(fixture), 'Add something').click();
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

    it('lists a sold asset under Sold with its date and amount, outside the groups', async () => {
      const fixture = await render({ assets: [COINS, HOME], sold: [SOLD_HOME] });

      const sold = root(fixture).querySelector('section[aria-labelledby="assets-sold"]');
      expect(sold?.textContent).toContain('Old flat');
      expect(sold?.textContent).toContain('Sold Nov 20, 2026 for $250,000.00');
      // The name is the link to its value history, so the row has one button of its own (#105).
      const link = sold?.querySelector('a');
      expect(link?.getAttribute('href')).toBe('/assets/ast-0009/values');
      expect(link?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Old flat Value history');
      expect([...(sold?.querySelectorAll('a, button') ?? [])]).toHaveLength(2);
      expect(cardOf(fixture, 'ast-0009')).toBeNull();
    });

    it('lists a metal holding sold to zero, linking to its holding page with no Undo', async () => {
      const fixture = await render({ assets: [HOME], sold: [SOLD_COINS] });

      const sold = root(fixture).querySelector('section[aria-labelledby="assets-sold"]');
      expect(sold?.textContent).toContain('Old sovereigns');
      expect(sold?.querySelector('a')?.getAttribute('href')).toBe('/assets/ast-0008/entries');
      // A metal's sale is undone in its history, not from here.
      expect(sold?.querySelector('button')).toBeNull();
    });

    it('sells a whole home into an account and says what happened', async () => {
      const fixture = await render({ assets: [HOME] });
      assetsService.sell.mockReturnValue(of(sale()));

      buttonNamed(root(fixture), 'I sold it').click();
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

      buttonNamed(root(fixture), 'I sold it').click();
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

      buttonNamed(root(fixture), 'I sold it').click();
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
      buttonNamed(root(two), 'I sold it').click();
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
      buttonNamed(root(one), 'I sold it').click();
      await settle(one);
      expect(root(one).querySelector<HTMLSelectElement>('#holding-account')!.value).toBe('acc-1');
    });

    it('puts the currency in the one bracket of the amount label (#105)', async () => {
      const fixture = await render({ assets: [HOME] });

      buttonNamed(root(fixture), 'I sold it').click();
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

      buttonNamed(root(fixture), 'I sold it').click();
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

      buttonNamed(root(fixture), 'I sold it').click();
      await settle(fixture);
      type(root(fixture), '#holding-amount', '420000');
      dialogButton(fixture, 'Sell')?.click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')?.textContent).toContain('already sold');
    });

    it('undoes a whole sale after saying the money comes back out of the account', async () => {
      const fixture = await render({ assets: [COINS], sold: [SOLD_HOME] });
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
      const fixture = await render({ assets: [COINS], sold: [SOLD_HOME] });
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
      });

      expect(text(fixture)).toContain('Old flat');
      const names = [...root(fixture).querySelectorAll('button')].map((b) => b.textContent ?? '');
      expect(names.filter((name) => /sold|Undo|Update|Delete|Add something/.test(name))).toEqual(
        [],
      );
    });

    it('adds a metal holding with what was paid and the account it came From', async () => {
      const fixture = await render({ assets: [] });
      assetsService.create.mockReturnValue(of(COINS));

      buttonNamed(root(fixture), 'Add something').click();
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

      buttonNamed(root(fixture), 'Add something').click();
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
    const actionOf = (fixture: ComponentFixture<AssetsPage>, id: string, label: string) =>
      [
        ...(cardOf(fixture, id)?.querySelectorAll<HTMLElement>(
          '.asset-actions a, .asset-actions button',
        ) ?? []),
      ].find((el) => el.textContent?.includes(label));

    it("offers a car's Estimate the value, opening its details with the estimate ticked", async () => {
      const fixture = await render({ assets: [CAR] });

      const action = actionOf(fixture, 'ast-0009', 'Estimate the value');
      expect(action?.getAttribute('href')).toBe('/assets/ast-0009/values?details=estimate');
      expect(actionOf(fixture, 'ast-0009', 'Follow house prices')).toBeUndefined();
    });

    it('offers a viewer no estimate', async () => {
      const fixture = await render({ assets: [CAR], role: 'VIEWER' });

      expect(actionOf(fixture, 'ast-0009', 'Estimate the value')).toBeUndefined();
    });

    it('offers house prices only once the index is on and downloaded', async () => {
      let fixture = await render({ assets: [{ ...HOME, estimate: null }] });
      expect(actionOf(fixture, 'ast-0001', 'Follow house prices')).toBeUndefined();

      fixture = await render({
        assets: [{ ...HOME, estimate: null }],
        houseIndex: { ...INDEX_ON, states: [] },
      });
      expect(actionOf(fixture, 'ast-0001', 'Follow house prices')).toBeUndefined();

      fixture = await render({
        assets: [{ ...HOME, estimate: 'HOUSE_PRICE_INDEX' }],
        houseIndex: INDEX_ON,
      });
      expect(actionOf(fixture, 'ast-0001', 'Follow house prices')).toBeUndefined();

      fixture = await render({
        assets: [{ ...HOME, estimate: null }],
        houseIndex: INDEX_ON,
        role: 'VIEWER',
      });
      expect(actionOf(fixture, 'ast-0001', 'Follow house prices')).toBeUndefined();

      fixture = await render({ assets: [{ ...HOME, estimate: null }], houseIndex: INDEX_ON });
      expect(actionOf(fixture, 'ast-0001', 'Follow house prices')).toBeDefined();
    });

    it("opens the home's form with Follow house prices ticked, saying what is sent word for word", async () => {
      const fixture = await render({ assets: [{ ...HOME, estimate: null }], houseIndex: INDEX_ON });

      actionOf(fixture, 'ast-0001', 'Follow house prices')!.click();
      await settle(fixture);

      const box = dialog(fixture).querySelector<HTMLInputElement>(
        'input[formcontrolname="followIndex"]',
      )!;
      expect(box.checked).toBe(true);
      expect(dialog(fixture).querySelector('#asset-index-place')).not.toBeNull();
      expect(
        dialog(fixture).querySelector('[data-testid="index-sends"]')?.textContent?.trim(),
      ).toBe('Downloads a public price index. Sends nothing about your home.');
    });

    it("links a car's form to its details", async () => {
      const fixture = await render({ assets: [CAR] });

      actionOf(fixture, 'ast-0009', 'Update the value')!.click();
      await settle(fixture);

      const link = [...dialog(fixture).querySelectorAll('a')].find((a) =>
        a.textContent?.includes('Edit car details'),
      );
      expect(link?.getAttribute('href')).toBe('/assets/ast-0009/values?details=edit');
    });
  });
});
