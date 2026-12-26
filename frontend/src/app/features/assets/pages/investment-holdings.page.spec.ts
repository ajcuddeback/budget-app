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
import { Asset } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { Holdings, Position } from '../data/investment.models';
import { InvestmentsService } from '../data/investments.service';
import { InvestmentHoldingsPage } from './investment-holdings.page';

const BROKERAGE: Asset = {
  id: 'ast-0005',
  name: 'Retirement brokerage',
  kind: 'INVESTMENT',
  currency: 'USD',
  valuation: 'HOLDINGS',
  value: '15000.0000',
  valueAsOf: null,
  metal: null,
  quantity: null,
  unit: null,
  purity: null,
  price: null,
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
  note: null,
  createdAt: '2026-08-20T12:00:00Z',
  updatedAt: '2026-08-20T12:00:00Z',
  version: 3,
  valueSource: null,
  positionCount: 3,
  unpricedPositions: 0,
  bankLinked: false,
};

const VTI: Position = {
  id: 'pos-0001',
  symbol: 'VTI',
  name: 'Total market',
  type: 'FUND',
  source: 'MANUAL',
  quantity: '40.00000000',
  price: { price: '268.4000', currency: 'USD', date: '2026-08-19', source: 'MANUAL' },
  value: '10736.0000',
  change: '536.0000',
  priced: true,
  version: 0,
};

const AAPL: Position = {
  ...VTI,
  id: 'pos-0003',
  symbol: 'AAPL',
  name: null,
  type: 'STOCK',
  quantity: '12.00000000',
  price: { price: '224.5300', currency: 'USD', date: '2026-08-19', source: 'FEED' },
  value: '2694.3600',
  change: '-12.0000',
};

const CASH: Position = {
  ...VTI,
  id: 'pos-0004',
  symbol: null,
  name: null,
  type: 'CASH',
  quantity: '1250.00000000',
  price: null,
  value: '1250.0000',
  change: null,
};

const HOLDINGS: Holdings = {
  assetId: 'ast-0005',
  currency: 'USD',
  range: '1m',
  positions: [AAPL, VTI],
  cash: CASH,
  allocation: [
    { type: 'STOCK', value: '2694.3600', share: '0.1840' },
    { type: 'FUND', value: '10736.0000', share: '0.7306' },
    { type: 'CASH', value: '1250.0000', share: '0.0854' },
  ],
  total: '14680.3600',
  unpriced: 0,
  bankLinked: false,
};

describe('InvestmentHoldingsPage', () => {
  const assetsService = { list: vi.fn() };
  const investments = {
    holdings: vi.fn(),
    addPosition: vi.fn(),
    changePosition: vi.fn(),
    deletePosition: vi.fn(),
    entries: vi.fn(),
    addEntry: vi.fn(),
    deleteEntry: vi.fn(),
    addPrice: vi.fn(),
    securityPrices: vi.fn(),
  };

  async function render(
    options: {
      role?: HouseholdRole;
      asset?: Asset;
      holdings?: Holdings | Error;
      openingSource?: 'MANUAL' | 'BANK';
    } = {},
  ): Promise<ComponentFixture<InvestmentHoldingsPage>> {
    for (const fn of [assetsService.list, ...Object.values(investments)]) {
      fn.mockReset();
    }
    const asset = options.asset ?? BROKERAGE;
    assetsService.list.mockReturnValue(
      of({ content: [asset], page: 0, size: 200, totalElements: 1, totalPages: 1 }),
    );
    investments.holdings.mockReturnValue(
      options.holdings instanceof Error
        ? throwError(() => options.holdings)
        : of(options.holdings ?? HOLDINGS),
    );
    investments.securityPrices.mockReturnValue(
      of({ enabled: false, configured: false, source: 'api.tiingo.com' }),
    );
    investments.entries.mockReturnValue(
      of({
        content: [
          {
            id: 'ent-2',
            kind: 'BOUGHT',
            date: '2026-06-03',
            quantity: '2.50000000',
            source: 'BANK',
            opening: false,
            createdAt: '2026-06-03T09:00:00Z',
          },
          {
            id: 'ent-1',
            kind: 'BOUGHT',
            date: '2026-03-02',
            quantity: '37.50000000',
            source: options.openingSource ?? 'MANUAL',
            opening: true,
            createdAt: '2026-03-02T09:00:00Z',
          },
        ],
        page: 0,
        size: 200,
        totalElements: 2,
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
        { provide: InvestmentsService, useValue: investments },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(InvestmentHoldingsPage);
    fixture.componentRef.setInput('id', asset.id);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<InvestmentHoldingsPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<InvestmentHoldingsPage>): string =>
    (root(fixture).textContent ?? '').replace(/\s+/g, ' ');

  it('shows the value, where it came from, the allocation and every holding with its change', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('[data-testid="invest-value"]')?.textContent).toContain(
      '$15,000.00',
    );
    expect(text(fixture)).toContain('From what it holds');
    expect(text(fixture)).toContain('Fund');
    expect(text(fixture)).toContain('73%');
    expect(text(fixture)).toContain('$268.40 a share · typed');
    expect(text(fixture)).toContain('closing price');
    expect(text(fixture)).toContain('Up $536.00');
    expect(text(fixture)).toContain('Down $12.00');
    expect(text(fixture)).toContain('Cash');
    expect(text(fixture)).toContain('40 shares');
    expect(investments.holdings).toHaveBeenCalledWith('ast-0005', '1m');
  });

  it('says a bank sets the value of a linked investment, and the day of its figure', async () => {
    const fixture = await render({
      asset: { ...BROKERAGE, valuation: 'MANUAL', valueSource: 'BANK', valueAsOf: '2026-08-19' },
      holdings: { ...HOLDINGS, bankLinked: true },
    });

    expect(text(fixture)).toContain("Your bank's latest figure is from Aug 19, 2026");
    expect(text(fixture)).not.toContain('no money moved');
    expect(root(fixture).querySelector('[data-testid="bank-note"]')).not.toBeNull();
  });

  it('says when the bank was last reached apart from the day of its figure (#174)', async () => {
    const fixture = await render({
      asset: {
        ...BROKERAGE,
        valuation: 'MANUAL',
        valueSource: 'BANK',
        valueAsOf: '2026-08-19',
        bankCheck: { checkedAt: '2026-08-20T15:12:00Z', failing: false },
      },
      holdings: { ...HOLDINGS, bankLinked: true },
    });

    const lines = [...root(fixture).querySelectorAll('[data-testid="invest-source"]')].map((line) =>
      line.textContent?.trim(),
    );
    expect(lines).toHaveLength(2);
    expect(lines[0]).toBe("Your bank's latest figure is from Aug 19, 2026");
    expect(lines[1]).toMatch(/^Checked with your bank on Aug 20, 2026 at /);
  });

  it('says plainly when the bank behind the value cannot be reached (#174)', async () => {
    const fixture = await render({
      asset: {
        ...BROKERAGE,
        valuation: 'MANUAL',
        valueSource: 'BANK',
        valueAsOf: '2026-08-19',
        bankCheck: { checkedAt: '2026-08-19T15:12:00Z', failing: true },
      },
      holdings: { ...HOLDINGS, bankLinked: true },
    });

    expect(text(fixture)).toContain("Couldn't reach your bank since Aug 19, 2026");
    expect(text(fixture)).not.toContain('Checked with your bank');
  });

  it('asks for another range and reads every figure again', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), '1 year').click();
    await settle(fixture);

    expect(investments.holdings).toHaveBeenLastCalledWith('ast-0005', '1y');
  });

  it('adds a holding as typed, upper-cased, with its date and price as strings', async () => {
    const fixture = await render();
    investments.addPosition.mockReturnValue(of({ ...VTI, id: 'pos-9', symbol: 'BND' }));

    type(root(fixture), '#add-symbol', ' bnd ');
    type(root(fixture), '#add-quantity', '60');
    type(root(fixture), '#add-date', '2026-03-02');
    type(root(fixture), '#add-price', '72.15');
    buttonNamed(root(fixture), 'Add holding').click();
    await settle(fixture);

    expect(investments.addPosition).toHaveBeenCalledWith('ast-0005', {
      type: 'FUND',
      quantity: '60',
      date: '2026-03-02',
      symbol: 'BND',
      price: '72.15',
    });
    expect(text(fixture)).toContain('BND added.');
  });

  it('refuses a ticker or quantity the server would, before sending anything', async () => {
    const fixture = await render();

    type(root(fixture), '#add-symbol', '../etc');
    type(root(fixture), '#add-quantity', '1');
    buttonNamed(root(fixture), 'Add holding').click();
    await settle(fixture);
    expect(text(fixture)).toContain('Enter a ticker');

    type(root(fixture), '#add-symbol', 'VTI');
    type(root(fixture), '#add-quantity', '0');
    buttonNamed(root(fixture), 'Add holding').click();
    await settle(fixture);
    expect(text(fixture)).toContain('Enter a number above zero');
    expect(investments.addPosition).not.toHaveBeenCalled();
  });

  it('opens a holding: its entries, an entry to add, a price to type, and says the bank ones', async () => {
    const fixture = await render();
    investments.addEntry.mockReturnValue(
      of({ entry: { id: 'ent-3' }, positionQuantity: '41.00000000' }),
    );

    buttonNamed(root(fixture), /Details\s*VTI/).click();
    await settle(fixture);
    expect(text(fixture)).toContain('Bought 2.5');
    expect(text(fixture)).toContain('from your bank');

    type(root(fixture), '#entry-quantity-pos-0001', '1');
    buttonNamed(root(fixture), /^\s*Add\s*$/).click();
    await settle(fixture);
    expect(investments.addEntry).toHaveBeenCalledWith('ast-0005', 'pos-0001', {
      kind: 'BOUGHT',
      date: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      quantity: '1',
    });
    expect(text(fixture)).toContain('No money moves');
  });

  it('shows the entry a holding was added with as owned before its date, with what was held', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), /Details\s*VTI/).click();
    await settle(fixture);

    expect(text(fixture)).toContain('Owned before Mar 2, 2026');
    expect(text(fixture)).toContain('37.5 shares');
    expect(text(fixture)).not.toContain('Bought 37.5');
    expect(
      buttonNamed(root(fixture), /Delete\s*VTI, Owned before Mar 2, 2026, 37\.5 shares/),
    ).toBeTruthy();
  });

  it('says a bank-kept opening entry came from the bank, as every bank entry does (#90)', async () => {
    const fixture = await render({ openingSource: 'BANK' });

    buttonNamed(root(fixture), /Details\s*VTI/).click();
    await settle(fixture);

    expect(text(fixture)).toContain('Owned before Mar 2, 2026');
    expect(text(fixture)).toContain('37.5 shares · from your bank');
    expect(text(fixture)).toContain('Jun 3, 2026 · from your bank');
  });

  it('says how many shares an entry would leave it short, and on which day (#90)', async () => {
    const fixture = await render();
    investments.addEntry.mockReturnValue(
      throwError(() =>
        apiError(400, 'investment-quantity-negative', {
          field: 'quantity',
          date: '2026-01-01',
          short: '3.5',
        }),
      ),
    );

    buttonNamed(root(fixture), /Details\s*VTI/).click();
    await settle(fixture);
    type(root(fixture), '#entry-quantity-pos-0001', '500');
    buttonNamed(root(fixture), /^\s*Add\s*$/).click();
    await settle(fixture);

    expect(text(fixture)).toContain('You’d be 3.5 shares short on Jan 1, 2026.');
  });

  it('says a cash shortfall as an amount of money', async () => {
    const fixture = await render();
    investments.addEntry.mockReturnValue(
      throwError(() =>
        apiError(400, 'investment-quantity-negative', {
          field: 'quantity',
          date: '2026-01-01',
          short: '40',
        }),
      ),
    );

    buttonNamed(root(fixture), /Details\s*Cash/).click();
    await settle(fixture);
    type(root(fixture), '#entry-quantity-pos-0004', '5000');
    buttonNamed(root(fixture), /^\s*Add\s*$/).click();
    await settle(fixture);

    expect(text(fixture)).toContain('You’d be $40.00 short on Jan 1, 2026.');
  });

  it('says the refusal when an entry would sell what was not held', async () => {
    const fixture = await render();
    investments.addEntry.mockReturnValue(
      throwError(() =>
        apiError(400, 'investment-quantity-negative', { field: 'quantity', date: '2026-01-01' }),
      ),
    );

    buttonNamed(root(fixture), /Details\s*VTI/).click();
    await settle(fixture);
    type(root(fixture), '#entry-quantity-pos-0001', '500');
    buttonNamed(root(fixture), /^\s*Add\s*$/).click();
    await settle(fixture);

    expect(text(fixture)).toContain('less than zero');
  });

  it('shows a viewer every figure and no control that writes', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(root(fixture).querySelector('#add-symbol')).toBeNull();
    buttonNamed(root(fixture), /Details\s*VTI/).click();
    await settle(fixture);
    expect(root(fixture).querySelector('#entry-quantity-pos-0001')).toBeNull();
    expect(text(fixture)).not.toContain('Delete holding');
    expect(text(fixture)).toContain('Bought 2.5');
  });

  it('says an investment that is not here is not here', async () => {
    const fixture = await render({ holdings: apiError(404, 'not-found') as unknown as Error });

    expect(text(fixture)).toContain('That investment isn’t here.');
  });
});
