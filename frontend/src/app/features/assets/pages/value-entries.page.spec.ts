import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { currentDate, shiftDate } from '../../../core/period';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { AccountsService } from '../../accounts/data/accounts.service';
import { Asset, Sale } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { ValueEntry } from '../data/value-history.models';
import { ValueHistoryService } from '../data/value-history.service';
import { ValueEntriesPage } from './value-entries.page';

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
};
const COINS: Asset = {
  ...HOME,
  id: 'ast-0002',
  name: 'Sovereigns',
  kind: 'PRECIOUS_METAL',
  valuation: 'LIVE_PRICE',
  metal: 'GOLD',
};

const NEW: ValueEntry = {
  id: 'val-2',
  value: '410000.0000',
  currency: 'USD',
  date: '2026-11-02',
  source: 'MANUAL',
  createdAt: '2026-11-02T09:00:00Z',
};
const OLD: ValueEntry = {
  id: 'val-1',
  value: '395000.0000',
  currency: 'USD',
  date: '2025-12-05',
  source: 'MANUAL',
  createdAt: '2025-12-05T09:00:00Z',
};
const HISTORY = {
  assetId: 'ast-0001',
  name: 'Home',
  kind: 'PROPERTY',
  currency: 'USD',
  points: [
    { day: '2025-12-05', value: '395000.0000' },
    { day: '2026-11-02', value: '410000.0000' },
    { day: '2026-12-05', value: '410000.0000' },
  ],
};

describe('ValueEntriesPage', () => {
  const assetsService = {
    list: vi.fn(),
    sell: vi.fn(),
    undoSale: vi.fn(),
    vinLookupStatus: vi.fn(),
    updateVehicle: vi.fn(),
    lookUpVin: vi.fn(),
  };
  const accountsService = { list: vi.fn() };
  const valueService = {
    entries: vi.fn(),
    add: vi.fn(),
    remove: vi.fn(),
    assetHistory: vi.fn(),
  };

  async function render(
    options: {
      role?: HouseholdRole;
      id?: string;
      entries?: ValueEntry[];
      history?: unknown;
      asset?: Asset;
    } = {},
  ): Promise<ComponentFixture<ValueEntriesPage>> {
    for (const fn of [
      ...Object.values(assetsService),
      accountsService.list,
      ...Object.values(valueService),
    ]) {
      fn.mockReset();
    }
    assetsService.list.mockReturnValue(
      of({
        content: [options.asset ?? HOME, COINS],
        page: 0,
        size: 200,
        totalElements: 2,
        totalPages: 1,
      }),
    );
    accountsService.list.mockReturnValue(
      of({
        content: [{ id: 'acc-1', name: 'Checking', currency: 'USD', archived: false }],
        page: 0,
        size: 200,
        totalElements: 1,
        totalPages: 1,
      }),
    );
    const entries = options.entries ?? [NEW, OLD];
    valueService.entries.mockReturnValue(
      of({
        content: entries,
        page: 0,
        size: 200,
        totalElements: entries.length,
        totalPages: 1,
      }),
    );
    assetsService.vinLookupStatus.mockReturnValue(of({ enabled: false, source: 'vpic.test' }));
    valueService.assetHistory.mockReturnValue(
      options.history instanceof Error
        ? throwError(() => options.history)
        : of(options.history ?? HISTORY),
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
        { provide: AccountsService, useValue: accountsService },
        { provide: ValueHistoryService, useValue: valueService },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(ValueEntriesPage);
    fixture.componentRef.setInput('id', options.id ?? HOME.id);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<ValueEntriesPage>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<ValueEntriesPage>): string =>
    root(fixture).textContent ?? '';
  const deleteButtons = (fixture: ComponentFixture<ValueEntriesPage>): HTMLButtonElement[] =>
    Array.from(root(fixture).querySelectorAll<HTMLButtonElement>('.row-actions button'));

  async function add(
    fixture: ComponentFixture<ValueEntriesPage>,
    value: string,
    date?: string,
  ): Promise<void> {
    if (date) {
      type(root(fixture), '#value-date', date);
    }
    type(root(fixture), '#value-amount', value);
    buttonNamed(root(fixture), 'Add value').click();
    await settle(fixture);
  }

  it('shows the value now, the entries newest first with their source, and the step chart', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('[data-testid="value-now"]')?.textContent).toContain(
      '$410,000.00',
    );
    const rows = Array.from(root(fixture).querySelectorAll('ul.rows .row')).map((row) =>
      (row.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    expect(rows[0]).toContain('$410,000.00');
    expect(rows[0]).toContain('Entered by you');
    expect(rows[1]).toContain('$395,000.00');
    expect(valueService.assetHistory).toHaveBeenCalledWith('ast-0001', '1m');
    // Three server points: the value held at 395,000 until the rise, so four drawn.
    const line = root(fixture).querySelector('polyline.chart-line')!;
    expect(line.getAttribute('points')!.trim().split(/\s+/)).toHaveLength(4);
  });

  it('asks again for the chart when the range changes', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), '1 year').click();
    await settle(fixture);

    expect(valueService.assetHistory).toHaveBeenLastCalledWith('ast-0001', '1y');
  });

  it('adds a value with its date and refreshes the list, the value now and the chart', async () => {
    const fixture = await render();
    valueService.add.mockReturnValue(of(NEW));

    await add(fixture, '420000', '2026-12-01');

    expect(valueService.add).toHaveBeenCalledWith('ast-0001', {
      date: '2026-12-01',
      value: '420000',
    });
    expect(text(fixture)).toContain('Value added.');
    expect(valueService.entries).toHaveBeenCalledTimes(2);
    expect(valueService.assetHistory).toHaveBeenCalledTimes(2);
    expect(assetsService.list).toHaveBeenCalledTimes(2);
  });

  it('does not send a date after today, and says so', async () => {
    const fixture = await render();

    await add(fixture, '420000', shiftDate(currentDate(), 1));

    expect(valueService.add).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('Choose today or an earlier date.');
  });

  it('does not send a missing or malformed value', async () => {
    const fixture = await render();

    await add(fixture, '');
    expect(valueService.add).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('This field is required.');

    await add(fixture, '-5');
    expect(valueService.add).not.toHaveBeenCalled();
    await add(fixture, '12,5');
    expect(valueService.add).not.toHaveBeenCalled();
  });

  it('marks the field the server refused', async () => {
    const fixture = await render();
    valueService.add.mockReturnValue(
      throwError(() => apiError(400, 'validation-failed', {}, ['value'])),
    );

    await add(fixture, '420000');

    expect(text(fixture)).toContain('Some of what you entered is not valid.');
    expect(text(fixture)).toContain('This value was not accepted.');
  });

  it('says the cap is reached in words', async () => {
    const fixture = await render();
    valueService.add.mockReturnValue(throwError(() => apiError(409, 'asset-limit-reached')));

    await add(fixture, '420000');

    expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain(
      'this asset as many values',
    );
  });

  it('deletes an entry only after asking, then reads everything back', async () => {
    const fixture = await render();
    valueService.remove.mockReturnValue(of(undefined));

    deleteButtons(fixture)[1].click();
    await settle(fixture);
    expect(text(fixture)).toContain('$395,000.00 on');
    expect(valueService.remove).not.toHaveBeenCalled();
    const confirm = [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')].find(
      (button) => button.textContent?.trim() === 'Delete',
    );
    confirm?.click();
    await settle(fixture);

    expect(valueService.remove).toHaveBeenCalledWith('ast-0001', 'val-1');
    expect(text(fixture)).toContain('Value deleted.');
    expect(valueService.entries).toHaveBeenCalledTimes(2);
  });

  it('disables Delete on the only entry and says why', async () => {
    const fixture = await render({ entries: [NEW] });

    const only = deleteButtons(fixture);
    expect(only).toHaveLength(1);
    expect(only[0].disabled).toBe(true);
    const hint = root(fixture).querySelector('#values-last-hint');
    expect(hint?.textContent).toContain('An asset keeps at least one value.');
    expect(only[0].getAttribute('aria-describedby')).toBe('values-last-hint');
  });

  it('leaves Delete on while there are two entries', async () => {
    const fixture = await render();

    expect(deleteButtons(fixture).every((button) => !button.disabled)).toBe(true);
    expect(root(fixture).querySelector('#values-last-hint')).toBeNull();
  });

  it('words asset-value-last when the server refuses, and shows what is true now', async () => {
    const fixture = await render();
    valueService.remove.mockReturnValue(throwError(() => apiError(409, 'asset-value-last')));

    deleteButtons(fixture)[0].click();
    await settle(fixture);
    [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')]
      .find((button) => button.textContent?.trim() === 'Delete')
      ?.click();
    await settle(fixture);

    expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain(
      'An asset keeps at least one value, so this one can',
    );
    expect(root(fixture).querySelector('dialog')).toBeNull();
    expect(valueService.entries).toHaveBeenCalledTimes(2);
  });

  it('shows a viewer the value, the chart and the entries, and no control', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('$395,000.00');
    expect(root(fixture).querySelector('form')).toBeNull();
    expect(root(fixture).querySelector('.row-actions')).toBeNull();
    expect(text(fixture)).not.toContain('Add value');
    expect(root(fixture).querySelector('#values-last-hint')).toBeNull();
    const writes = [...root(fixture).querySelectorAll('button')].filter(
      (button) => !button.closest('.ranges'),
    );
    expect(writes).toHaveLength(0);
  });

  it('hides the chart, without an error, on a server a release behind', async () => {
    const fixture = await render({ history: apiError(404, 'not-found') });

    expect(text(fixture)).not.toContain('Value over time');
    expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
    expect(text(fixture)).toContain('$395,000.00');
  });

  describe('a car (#151)', () => {
    const CAR: Asset = {
      ...HOME,
      id: 'ast-0003',
      name: 'Civic',
      kind: 'VEHICLE',
      estimate: 'DEPRECIATION',
      valueSource: 'ESTIMATE',
      vehicle: {
        modelYear: 2021,
        make: 'Honda',
        model: 'Civic',
        trim: null,
        vinEnding: null,
        purchasePrice: '32000.0000',
        purchaseDate: '2023-03-15',
        boughtNew: null,
        newCarFirstYear: false,
        estimateRate: '15.0',
        estimateFrom: 'PURCHASE',
        estimateStartValue: '32000.0000',
        estimateStartDate: '2023-03-15',
      },
    };
    const POINT: ValueEntry = { ...NEW, id: 'val-3', source: 'ESTIMATE' };

    it('shows the details, says a curve point is estimated, and offers it no Delete', async () => {
      const fixture = await render({ asset: CAR, id: CAR.id, entries: [POINT, OLD] });

      expect(root(fixture).querySelector('[data-testid="vehicle-card"]')).not.toBeNull();
      expect(text(fixture)).toContain('2021 Honda Civic');
      const rows = Array.from(root(fixture).querySelectorAll('ul.rows .row'));
      expect(rows[0].textContent).toContain('Estimated');
      expect(rows[0].querySelector('.row-actions')).toBeNull();
      expect(rows[1].querySelector('.row-actions')).not.toBeNull();
      expect(assetsService.vinLookupStatus).toHaveBeenCalled();
    });

    it('offers a curve point Delete once the estimate is off', async () => {
      const fixture = await render({
        asset: { ...CAR, estimate: null },
        id: CAR.id,
        entries: [POINT, OLD],
      });

      expect(deleteButtons(fixture)).toHaveLength(2);
    });

    it('asks a viewer nothing about the lookup and shows no edit', async () => {
      const fixture = await render({ asset: CAR, id: CAR.id, role: 'VIEWER' });

      expect(assetsService.vinLookupStatus).not.toHaveBeenCalled();
      expect(text(fixture)).not.toContain('Edit details');
    });

    it('shows no car details for a home', async () => {
      const fixture = await render();

      expect(root(fixture).querySelector('[data-testid="vehicle-card"]')).toBeNull();
    });
  });

  it('says a metal holding has no value history here', async () => {
    const fixture = await render({ id: COINS.id });

    expect(text(fixture)).toContain("That asset isn't here");
    expect(valueService.entries).not.toHaveBeenCalled();
  });

  it('says an unknown asset is not there', async () => {
    const fixture = await render({ id: 'nope' });

    expect(text(fixture)).toContain("That asset isn't here");
  });

  describe('selling the whole asset (#103)', () => {
    const SOLD: Asset = {
      ...HOME,
      value: '0.0000',
      sold: true,
      soldOn: '2026-11-20',
      soldAmount: '420000.0000',
      soldTransactionId: 'txn-1',
      soldAccountId: 'acc-1',
    };
    const sale: Sale = {
      assetId: 'ast-0001',
      kind: 'PROPERTY',
      date: currentDate(),
      received: '420000.0000',
      currency: 'USD',
      entryId: null,
      quantity: null,
      holdingQuantity: null,
      soldOut: true,
      transactionId: null,
      accountId: null,
      costBasis: null,
      gain: null,
      version: 2,
    };
    const inDialog = (fixture: ComponentFixture<ValueEntriesPage>, name: string) =>
      [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')].find(
        (button) => button.textContent?.trim() === name,
      );

    it('sells with no account, and says no money moved', async () => {
      const fixture = await render();
      assetsService.sell.mockReturnValue(of(sale));

      buttonNamed(root(fixture), /^\s*Sell/).click();
      await settle(fixture);
      const into = root(fixture).querySelector<HTMLSelectElement>('#holding-account')!;
      into.value = '';
      into.dispatchEvent(new Event('change', { bubbles: true }));
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain('No money will move');
      type(root(fixture), '#holding-amount', '420000');
      inDialog(fixture, 'Sell')?.click();
      await settle(fixture);

      expect(assetsService.sell).toHaveBeenCalledWith('ast-0001', {
        date: currentDate(),
        amount: '420000',
      });
      expect(text(fixture).replace(/\s+/g, ' ')).toContain(
        'Sold Home for $420,000.00. No money moved.',
      );
    });

    it('shows a sold asset as sold, with Undo and no Sell, and undoes it', async () => {
      const fixture = await render({ asset: SOLD });
      assetsService.undoSale.mockReturnValue(of(undefined));

      expect(text(fixture)).toContain('Sold Nov 20, 2026 for $420,000.00');
      expect(() => buttonNamed(root(fixture), /^\s*Sell/)).toThrow();
      buttonNamed(root(fixture), 'Undo sale').click();
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain(
        '$420,000.00 comes out of Checking',
      );
      inDialog(fixture, 'Undo sale')?.click();
      await settle(fixture);

      expect(assetsService.undoSale).toHaveBeenCalledWith('ast-0001');
      expect(text(fixture)).toContain('Sale undone.');
    });

    it('shows a viewer neither Sell nor Undo', async () => {
      const fixture = await render({ role: 'VIEWER', asset: SOLD });

      expect(text(fixture)).toContain('Sold Nov 20, 2026');
      expect(root(fixture).querySelectorAll('.now-actions')).toHaveLength(0);
    });
  });
});
