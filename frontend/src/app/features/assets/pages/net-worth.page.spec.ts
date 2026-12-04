import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
} from '../../../testing/helpers';
import { NetWorth } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { HistoryRange, NetWorthHistory } from '../data/net-worth-history.models';
import { NetWorthHistoryService } from '../data/net-worth-history.service';
import { NetWorthPage } from './net-worth.page';

const WORTH: NetWorth = {
  currency: 'USD',
  netWorth: '120515.7100',
  assets: '425292.1700',
  accounts: '8281.7100',
  debts: '313058.1700',
  assetsByKind: [
    { kind: 'PROPERTY', total: '410000.0000', count: 1 },
    { kind: 'PRECIOUS_METAL', total: '15292.1700', count: 2 },
  ],
  notInTotal: [
    {
      part: 'ACCOUNT',
      id: 'acc-0004',
      name: 'Berlin Savings',
      amount: '1200.0000',
      currency: 'EUR',
    },
  ],
  trend: [
    { month: '2026-09', asOf: '2026-09-30', assets: '419000.0000' },
    { month: '2026-10', asOf: '2026-10-31', assets: '421500.0000' },
    { month: '2026-11', asOf: '2026-11-30', assets: '425292.1700' },
  ],
  assetCount: 3,
};

const point = (day: string, netWorth: string) => ({
  day,
  netWorth,
  assets: '0.0000',
  accounts: '0.0000',
  debts: '0.0000',
});

const HISTORY: NetWorthHistory = {
  currency: 'USD',
  startsOn: '2026-01-01',
  startsWith: null,
  points: [
    point('2026-09-30', '100000.0000'),
    point('2026-10-30', '110000.0000'),
    point('2026-10-31', '111000.0000'),
    point('2026-11-30', '120515.7100'),
  ],
  parts: [],
};

describe('NetWorthPage', () => {
  const assetsService = { netWorth: vi.fn() };
  const historyService = { history: vi.fn() };

  async function render(
    answer = of(WORTH),
    history: Observable<NetWorthHistory> = of(HISTORY),
    role: 'OWNER' | 'VIEWER' = 'OWNER',
  ): Promise<ComponentFixture<NetWorthPage>> {
    assetsService.netWorth.mockReset();
    assetsService.netWorth.mockReturnValue(answer);
    historyService.history.mockReset();
    historyService.history.mockReturnValue(history);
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
            household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD', role },
          }),
        },
        { provide: AssetsService, useValue: assetsService },
        { provide: NetWorthHistoryService, useValue: historyService },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(NetWorthPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<NetWorthPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('states the server’s net worth and its three parts', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('$120,515.71');
    expect(text(fixture)).toContain('$425,292.17');
    expect(text(fixture)).toContain('$8,281.71');
    expect(text(fixture)).toContain('$313,058.17');
  });

  it('breaks assets down by kind and lists what another currency leaves out', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Homes and property');
    expect(text(fixture)).toContain('Berlin Savings');
    expect(text(fixture)).toContain('€1,200.00');
  });

  const root = (fixture: ComponentFixture<NetWorthPage>): HTMLElement => fixture.nativeElement;
  const pressed = (fixture: ComponentFixture<NetWorthPage>): string[] =>
    Array.from(root(fixture).querySelectorAll<HTMLElement>('[aria-pressed="true"]')).map(
      (button) => button.textContent?.trim() ?? '',
    );

  it('draws net worth over time at one year by default, with month ends in a table', async () => {
    const fixture = await render();

    expect(historyService.history).toHaveBeenCalledTimes(1);
    expect(historyService.history).toHaveBeenCalledWith('1y');
    expect(pressed(fixture)).toEqual(['1 year']);
    expect(root(fixture).querySelector('svg')).not.toBeNull();
    const rows = Array.from(root(fixture).querySelectorAll('.trend-table tbody tr')).map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toEqual([
      'September 2026$100,000.00',
      'October 2026$111,000.00',
      'November 2026$120,515.71',
    ]);
    expect(text(fixture)).toContain(
      'Net worth: $100,000.00 in September 2026 to $120,515.71 in November 2026',
    );
    expect(text(fixture)).not.toContain('What your assets were worth');
  });

  it('draws every returned point on a fitted scale, with the month ends only in the table', async () => {
    const fixture = await render();
    const line = root(fixture).querySelector('polyline');

    expect(line?.getAttribute('points')?.split(' ')).toHaveLength(HISTORY.points.length);
    expect(root(fixture).querySelectorAll('.chart-y-label').length).toBeGreaterThanOrEqual(2);
    expect(root(fixture).querySelectorAll('.trend-table tbody tr')).toHaveLength(3);

    buttonNamed(root(fixture), '3 months').click();
    await settle(fixture);
    expect(
      root(fixture).querySelector('polyline')?.getAttribute('points')?.split(' '),
    ).toHaveLength(HISTORY.points.length);
  });

  it('writes a zero line and its label when net worth crosses zero', async () => {
    const below = {
      ...HISTORY,
      points: [point('2026-10-01', '-5000.0000'), point('2026-11-30', '3000.0000')],
    };
    const fixture = await render(of(WORTH), of(below));

    expect(root(fixture).querySelector('.chart-zero')).not.toBeNull();
    const labels = Array.from(root(fixture).querySelectorAll('.chart-y-label')).map((label) =>
      label.textContent?.trim(),
    );
    expect(labels).toEqual(expect.arrayContaining(['$3,000.00', '-$5,000.00', '$0.00']));
  });

  it('asks again for the range that is chosen', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), '3 months').click();
    await settle(fixture);
    expect(historyService.history).toHaveBeenLastCalledWith('3m' satisfies HistoryRange);
    expect(pressed(fixture)).toEqual(['3 months']);

    buttonNamed(root(fixture), 'All').click();
    await settle(fixture);
    expect(historyService.history).toHaveBeenLastCalledWith('all' satisfies HistoryRange);
    expect(pressed(fixture)).toEqual(['All']);
  });

  it('says where history starts when that is later than the range, for an account or an asset', async () => {
    const later = (part: 'DEBT' | 'ASSET') => ({
      ...HISTORY,
      startsOn: '2026-08-15',
      startsWith: { part, name: 'Mortgage' },
    });
    const debt = await render(of(WORTH), of(later('DEBT')));
    expect(text(debt)).toContain(
      "History starts August 2026, when Mortgage's balance was first recorded.",
    );

    const asset = await render(of(WORTH), of(later('ASSET')));
    expect(text(asset)).toContain(
      "History starts August 2026, when Mortgage's value was first recorded.",
    );
  });

  it('does not say it when history starts before the range, on All, or names nothing', async () => {
    const early = {
      ...HISTORY,
      startsOn: '2020-01-01',
      startsWith: { part: 'DEBT' as const, name: 'Mortgage' },
    };
    expect(text(await render(of(WORTH), of(early)))).not.toContain('History starts');

    const late = { ...early, startsOn: '2026-08-15' };
    const fixture = await render(of(WORTH), of(late));
    expect(text(fixture)).toContain('History starts August 2026');
    buttonNamed(root(fixture), 'All').click();
    await settle(fixture);
    expect(text(fixture)).not.toContain('History starts');

    expect(text(await render(of(WORTH), of({ ...late, startsWith: null })))).not.toContain(
      'History starts',
    );
  });

  it('draws a line from two points even inside one month', async () => {
    const fixture = await render(
      of(WORTH),
      of({ ...HISTORY, points: [point('2026-11-20', '1.0000'), point('2026-11-30', '2.0000')] }),
    );

    expect(root(fixture).querySelector('polyline')).not.toBeNull();
  });

  it('says the history starts today, and draws no chart, with fewer than two points', async () => {
    const fixture = await render(of(WORTH), of({ ...HISTORY, points: [HISTORY.points[0]] }));

    expect(text(fixture)).toContain('Your net worth history starts today. Check back tomorrow.');
    expect(root(fixture).querySelector('svg')).toBeNull();
    expect(root(fixture).querySelector('.trend-table')).toBeNull();
  });

  it('hides the whole section, without an error, on a server that has no history (404)', async () => {
    const fixture = await render(
      of(WORTH),
      throwError(() => apiError(404)),
    );

    expect(text(fixture)).not.toContain('Net worth over time');
    expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
    expect(text(fixture)).toContain('$120,515.71');
  });

  it('shows any other failure of the history in its own card with a way to try again', async () => {
    const fixture = await render(
      of(WORTH),
      throwError(() => apiError(500, 'internal-error')),
    );

    expect(text(fixture)).toContain('Net worth over time');
    expect(text(fixture)).toContain('Try again');
  });

  it('shows a VIEWER the same history', async () => {
    const fixture = await render(of(WORTH), of(HISTORY), 'VIEWER');

    expect(root(fixture).querySelector('svg')).not.toBeNull();
    expect(root(fixture).querySelectorAll('.trend-table tbody tr')).toHaveLength(3);
  });

  it('shows a failure with a way to try again', async () => {
    const fixture = await render(throwError(() => apiError(500, 'internal-error')));

    expect(text(fixture)).toContain('Try again');
  });
});
