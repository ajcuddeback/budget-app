import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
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
import { NetWorthPage, kindsSaid } from './net-worth.page';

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

  // The start line names a day without its year only in the year it is read.
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-27T12:00:00Z'));
  });
  afterEach(() => vi.useRealTimers());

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

  const root = (fixture: ComponentFixture<NetWorthPage>): HTMLElement => fixture.nativeElement;
  const testId = (fixture: ComponentFixture<NetWorthPage>, id: string): string =>
    root(fixture)
      .querySelector(`[data-testid="${id}"]`)
      ?.textContent?.replace(/\s+/g, ' ')
      .trim() ?? '';
  /** A part card's lines, one space apart. */
  const part = (fixture: ComponentFixture<NetWorthPage>, id: string): string =>
    Array.from(root(fixture).querySelectorAll(`[data-testid="${id}"] > span`))
      .map((line) => line.textContent?.trim())
      .filter((line) => line)
      .join(' ');
  const pressed = (fixture: ComponentFixture<NetWorthPage>): string[] =>
    Array.from(root(fixture).querySelectorAll<HTMLElement>('[aria-pressed="true"]')).map(
      (button) => button.textContent?.trim() ?? '',
    );

  it('heads the hero with the base currency’s name and the server’s figure', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('h1')?.textContent).toContain('Net worth');
    expect(text(fixture)).toContain('What you have, minus what you owe.');
    expect(root(fixture).querySelector('#net-worth-today')?.textContent?.trim()).toBe(
      'Today, in US dollars',
    );
    expect(testId(fixture, 'net-worth-figure')).toBe('$120,515.71');
  });

  it('says what the first point of the line was, on its day', async () => {
    const fixture = await render();

    expect(testId(fixture, 'net-worth-start')).toBe('On September 30 it was $100,000.00.');
  });

  it('gives the first point’s year when it was in another year', async () => {
    const fixture = await render(
      of(WORTH),
      of({ ...HISTORY, points: [point('2025-12-27', '6444.8200'), ...HISTORY.points] }),
    );

    expect(testId(fixture, 'net-worth-start')).toBe('On December 27, 2025 it was $6,444.82.');
  });

  it('says up or down since the start once the server sends the change', async () => {
    const up = await render(of(WORTH), of({ ...HISTORY, change: '2140.3000' }));
    expect(testId(up, 'net-worth-start')).toBe('Up $2,140.30 since September');

    const down = await render(of(WORTH), of({ ...HISTORY, change: '-8.4000' }));
    expect(testId(down, 'net-worth-start')).toBe('Down $8.40 since September');
  });

  it('opens each part’s page from its card, with the server’s figures and nothing added', async () => {
    const fixture = await render();
    const href = (id: string) =>
      root(fixture).querySelector(`[data-testid="${id}"]`)?.getAttribute('href');

    expect(part(fixture, 'part-accounts')).toBe('In your accounts $8,281.71');
    expect(href('part-accounts')).toBe('/accounts');
    expect(part(fixture, 'part-assets')).toBe('Things you own $425,292.17 1 home and 2 metals');
    expect(href('part-assets')).toBe('/assets');
    expect(part(fixture, 'part-debts')).toBe('What you owe -$313,058.17');
    expect(href('part-debts')).toBe('/debt-plan');
  });

  it('writes a note for each thing another currency leaves out', async () => {
    const fixture = await render();

    expect(testId(fixture, 'not-in-total')).toBe(
      "Berlin Savings isn't in this total. It's €1,200.00 in euros. Nightjar Budget never mixes currencies.",
    );
  });

  it('draws net worth over time at a year by default, the points in a table on request', async () => {
    const fixture = await render();

    expect(historyService.history).toHaveBeenCalledTimes(1);
    expect(historyService.history).toHaveBeenCalledWith('1y');
    expect(pressed(fixture)).toEqual(['Year']);
    expect(root(fixture).querySelector('.hero-chart')?.getAttribute('aria-hidden')).toBe('true');
    expect(root(fixture).querySelector('app-line-chart')).not.toBeNull();
    expect(root(fixture).querySelector('.trend-table')).toBeNull();

    const show = buttonNamed(root(fixture), 'Show as a table');
    expect(show.getAttribute('aria-expanded')).toBe('false');
    show.click();
    await settle(fixture);

    const rows = Array.from(root(fixture).querySelectorAll('.trend-table tbody tr')).map((row) =>
      row.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(rows).toEqual([
      'September 2026$100,000.00',
      'October 2026$111,000.00',
      'November 2026$120,515.71',
    ]);
    expect(buttonNamed(root(fixture), 'Hide the table').getAttribute('aria-expanded')).toBe('true');
  });

  it('draws every returned point on a fitted scale', async () => {
    const fixture = await render();

    expect(
      root(fixture).querySelector('polyline')?.getAttribute('points')?.split(' '),
    ).toHaveLength(HISTORY.points.length);
    expect(root(fixture).querySelectorAll('.chart-y-label').length).toBeGreaterThanOrEqual(2);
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

  it('says the line starts tomorrow, and draws no chart, with fewer than two points', async () => {
    const fixture = await render(of(WORTH), of({ ...HISTORY, points: [HISTORY.points[0]] }));

    expect(testId(fixture, 'net-worth-start')).toBe('The line starts tomorrow.');
    expect(root(fixture).querySelector('app-line-chart')).toBeNull();
    expect(text(fixture)).not.toContain('Show as a table');
  });

  it('shows today’s figure alone, without an error, on a server that has no history (404)', async () => {
    const fixture = await render(
      of(WORTH),
      throwError(() => apiError(404)),
    );

    expect(root(fixture).querySelector('[role="alert"]')).toBeNull();
    expect(testId(fixture, 'net-worth-figure')).toBe('$120,515.71');
    expect(root(fixture).querySelector('app-line-chart')).toBeNull();
  });

  it('shows any other failure of the history in the hero with a way to try again', async () => {
    const fixture = await render(
      of(WORTH),
      throwError(() => apiError(500, 'internal-error')),
    );

    expect(testId(fixture, 'net-worth-figure')).toBe('$120,515.71');
    expect(text(fixture)).toContain('Try again');
    expect(testId(fixture, 'part-accounts')).toContain('$8,281.71');
  });

  it('shows a VIEWER all of it', async () => {
    const fixture = await render(of(WORTH), of(HISTORY), 'VIEWER');

    expect(root(fixture).querySelector('app-line-chart')).not.toBeNull();
    expect(testId(fixture, 'net-worth-start')).toBe('On September 30 it was $100,000.00.');
    expect(testId(fixture, 'part-debts')).toContain('-$313,058.17');
    expect(testId(fixture, 'not-in-total')).toContain('Berlin Savings');
  });

  it('shows a failure with a way to try again', async () => {
    const fixture = await render(throwError(() => apiError(500, 'internal-error')));

    expect(text(fixture)).toContain('Try again');
  });
});

describe('kindsSaid', () => {
  // Stands in for the copy: "netWorth.kindCount.VEHICLE.one" with 1 → "1 VEHICLE.one".
  const t = (key: string, params: Record<string, string | number>) =>
    key === 'netWorth.list'
      ? `${params['list']} and ${params['last']}`
      : `${params['count']} ${key.split('.').slice(2).join('.')}`;

  it('says nothing for nothing owned, and one kind alone', () => {
    expect(kindsSaid([], t)).toBe('');
    expect(kindsSaid([{ kind: 'VEHICLE', total: '1.0000', count: 1 }], t)).toBe('1 VEHICLE.one');
  });

  it('joins the kinds in the server’s order, the last with and, and skips a count of none', () => {
    const said = kindsSaid(
      [
        { kind: 'VEHICLE', total: '1.0000', count: 1 },
        { kind: 'PRECIOUS_METAL', total: '1.0000', count: 2 },
        { kind: 'INVESTMENT', total: '0.0000', count: 0 },
        { kind: 'OTHER', total: '1.0000', count: 1 },
      ],
      t,
    );

    expect(said).toBe('1 VEHICLE.one, 2 PRECIOUS_METAL.other and 1 OTHER.one');
  });
});
