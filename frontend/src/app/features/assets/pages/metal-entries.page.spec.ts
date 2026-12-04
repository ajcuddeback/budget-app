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

const BOUGHT: MetalEntry = {
  id: 'ent-1',
  kind: 'BOUGHT',
  date: '2026-10-01',
  quantity: '62.200000',
  createdAt: '2026-10-01T09:00:00Z',
};
const SOLD: MetalEntry = {
  id: 'ent-2',
  kind: 'SOLD',
  date: '2026-11-15',
  quantity: '2.000000',
  createdAt: '2026-11-15T09:00:00Z',
};

describe('MetalEntriesPage', () => {
  const assetsService = { list: vi.fn() };
  const historyService = { entries: vi.fn(), add: vi.fn(), remove: vi.fn() };

  async function render(
    options: { role?: HouseholdRole; id?: string; entries?: MetalEntry[] } = {},
  ): Promise<ComponentFixture<MetalEntriesPage>> {
    for (const fn of [assetsService.list, ...Object.values(historyService)]) {
      fn.mockReset();
    }
    assetsService.list.mockReturnValue(
      of({ content: [HOME, COINS], page: 0, size: 200, totalElements: 2, totalPages: 1 }),
    );
    historyService.entries.mockReturnValue(
      of({
        content: options.entries ?? [SOLD, BOUGHT],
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
        { provide: MetalHistoryService, useValue: historyService },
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
    root(fixture).textContent ?? '';

  function fill(
    fixture: ComponentFixture<MetalEntriesPage>,
    quantity: string,
    date?: string,
  ): void {
    if (date) {
      type(root(fixture), '#entry-date', date);
    }
    type(root(fixture), '#entry-quantity', quantity);
  }

  it('shows the holding now and the entries, newest first, in the holding’s unit', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('[data-testid="holding-now"]')?.textContent).toContain(
      '62.2 g',
    );
    const rows = [...root(fixture).querySelectorAll('.row-title')].map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toEqual(['Sold 2 g', 'Bought 62.2 g']);
    expect(historyService.entries).toHaveBeenCalledWith('ast-0002');
  });

  it('adds an entry, sends the quantity as typed, and states the holding after it', async () => {
    const fixture = await render();
    historyService.add.mockReturnValue(
      of({ ...BOUGHT, id: 'ent-3', quantity: '5', holdingQuantity: '65.200000' }),
    );

    fill(fixture, '5', '2026-12-01');
    buttonNamed(root(fixture), 'Add entry').click();
    await settle(fixture);

    expect(historyService.add).toHaveBeenCalledWith('ast-0002', {
      kind: 'BOUGHT',
      date: '2026-12-01',
      quantity: '5',
    });
    expect(text(fixture)).toContain('Added. You now hold 65.2 g.');
    expect(root(fixture).querySelector('[data-testid="holding-now"]')?.textContent).toContain(
      '65.2 g',
    );
    expect(historyService.entries).toHaveBeenCalledTimes(2);
  });

  it('records a sale when Sold is chosen', async () => {
    const fixture = await render();
    historyService.add.mockReturnValue(of({ ...SOLD, holdingQuantity: '60.2' }));

    // Bought, then Sold.
    const sold = root(fixture).querySelectorAll<HTMLInputElement>('input[type="radio"]')[1];
    if (sold) {
      sold.checked = true;
      sold.dispatchEvent(new Event('change', { bubbles: true }));
    }
    fill(fixture, '2', '2026-12-01');
    buttonNamed(root(fixture), 'Add entry').click();
    await settle(fixture);

    expect(historyService.add.mock.calls[0][1]).toMatchObject({ kind: 'SOLD', quantity: '2' });
  });

  it('does not send a zero, a negative or a blank weight', async () => {
    const fixture = await render();

    for (const quantity of ['', '0', '0.000', '-1', 'two']) {
      fill(fixture, quantity);
      buttonNamed(root(fixture), 'Add entry').click();
      await settle(fixture);
    }

    expect(historyService.add).not.toHaveBeenCalled();
  });

  it('names the date when an entry would take the holding below zero, and changes nothing', async () => {
    const fixture = await render();
    historyService.add.mockReturnValue(
      throwError(() =>
        apiError(400, 'metal-quantity-negative', { field: 'quantity', date: '2026-11-15' }),
      ),
    );

    fill(fixture, '100', '2026-12-01');
    buttonNamed(root(fixture), 'Add entry').click();
    await settle(fixture);

    const alert = root(fixture).querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('less than zero on');
    expect(alert?.textContent).toContain('Nov 15, 2026');
    expect(root(fixture).querySelector('[data-testid="holding-now"]')?.textContent).toContain(
      '62.2 g',
    );
    expect(historyService.entries).toHaveBeenCalledTimes(1);
  });

  it('says plainly when a holding has all the entries it can have', async () => {
    const fixture = await render();
    historyService.add.mockReturnValue(throwError(() => apiError(409, 'asset-limit-reached')));

    fill(fixture, '1', '2026-12-01');
    buttonNamed(root(fixture), 'Add entry').click();
    await settle(fixture);

    expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain('1,000 entries');
  });

  it('deletes an entry after asking, and states the holding the server now has', async () => {
    const fixture = await render();
    historyService.remove.mockReturnValue(of(undefined));
    assetsService.list.mockReturnValue(
      of({
        content: [{ ...COINS, quantity: '64.200000' } as Asset],
        page: 0,
        size: 200,
        totalElements: 1,
        totalPages: 1,
      }),
    );

    buttonNamed(root(fixture), /Delete\s+Sold/).click();
    await settle(fixture);
    expect(text(fixture)).toContain('Sold 2 g on Nov 15, 2026 will be deleted.');
    const confirm = [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')].find(
      (button) => button.textContent?.trim() === 'Delete',
    );
    confirm?.click();
    await settle(fixture);

    expect(historyService.remove).toHaveBeenCalledWith('ast-0002', 'ent-2');
    expect(text(fixture)).toContain('Deleted. You now hold 64.2 g.');
  });

  it('shows the refusal when a later sale relied on the entry being deleted', async () => {
    const fixture = await render();
    historyService.remove.mockReturnValue(
      throwError(() => apiError(400, 'metal-quantity-negative', { date: '2026-11-15' })),
    );

    buttonNamed(root(fixture), /Delete\s+Bought/).click();
    await settle(fixture);
    [...root(fixture).querySelectorAll<HTMLButtonElement>('dialog button')]
      .find((button) => button.textContent?.trim() === 'Delete')
      ?.click();
    await settle(fixture);

    expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain(
      'less than zero on',
    );
  });

  it('shows a viewer the entries and no control', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('Bought 62.2 g');
    expect(root(fixture).querySelectorAll('button')).toHaveLength(0);
    expect(root(fixture).querySelector('form')).toBeNull();
  });

  it('says so for an id that is not a metal holding of this household', async () => {
    const car = await render({ id: HOME.id });
    expect(text(car)).toContain('isn’t here'.replace('’', "'"));
    expect(historyService.entries).not.toHaveBeenCalled();

    const missing = await render({ id: 'nope' });
    expect(text(missing)).toContain("That metal holding isn't here");
  });
});
