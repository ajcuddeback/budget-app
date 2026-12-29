import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  comparedRows,
  csvFileName,
  largestFigure,
  lastCompleteMonth,
  lastMonths,
  unfinishedMonth,
} from './reports-data';
import {
  CategorySpending,
  IncomeAndSpending,
  MonthFigures,
  SpendingByCategory,
} from './reports.models';
import { ReportsService } from './reports.service';

describe('report ranges', () => {
  it('builds the last twelve months from the device date, ending this month', () => {
    expect(lastMonths(12, new Date(2026, 7, 20))).toEqual({ from: '2025-09', to: '2026-08' });
  });

  it('builds the six months the shorter range offers, across a year end too', () => {
    expect(lastMonths(6, new Date(2026, 7, 20))).toEqual({ from: '2026-03', to: '2026-08' });
    expect(lastMonths(6, new Date(2027, 0, 2))).toEqual({ from: '2026-08', to: '2027-01' });
  });

  it('uses the device calendar, not UTC: the first of the month is already that month', () => {
    // Local midnight on 1 September. In a zone east of UTC that instant is still 31 August in UTC,
    // and the member's "this month" is the device's, which is the reason there is no server
    // default (decision 10).
    expect(lastMonths(6, new Date(2026, 8, 1, 0, 5)).to).toBe('2026-09');
  });

  it('compares the last complete month, never this one', () => {
    expect(lastCompleteMonth(new Date(2026, 7, 20))).toBe('2026-07');
    expect(lastCompleteMonth(new Date(2027, 0, 3))).toBe('2026-12');
  });
});

function month(period: string, overrides: Partial<MonthFigures> = {}): MonthFigures {
  return {
    period,
    income: '100.0000',
    spending: '50.0000',
    uncategorisedIn: '0.0000',
    uncategorisedOut: '0.0000',
    kept: '50.0000',
    complete: true,
    ...overrides,
  };
}

describe('the bars', () => {
  it('names the month the server calls unfinished, and none when all are', () => {
    expect(unfinishedMonth([month('2026-07'), month('2026-08', { complete: false })])).toBe(
      '2026-08',
    );
    expect(unfinishedMonth([month('2026-07')])).toBeNull();
  });

  it('scales to the largest income or spending, compared exactly, never parsed', () => {
    expect(
      largestFigure([
        month('2026-07', { income: '3159.0900', spending: '2080.4400' }),
        month('2026-08', { income: '99.0000', spending: '3159.1000' }),
      ]),
    ).toBe('3159.1000');
    expect(largestFigure([month('2026-08', { income: '-5.0000', spending: '-1.0000' })])).toBe('0');
  });
});

function category(name: string, spending: string, comparedSpending: string): CategorySpending {
  return {
    categoryId: `cat-${name}`,
    name,
    archived: false,
    spending,
    comparedSpending,
    change: null,
    share: null,
    direct: spending,
    children: [],
  };
}

function report(from: string, complete: boolean): SpendingByCategory {
  return {
    from,
    to: from,
    comparedFrom: '2026-06',
    comparedTo: '2026-06',
    complete,
    baseCurrency: 'USD',
    currencies: [
      {
        currency: 'USD',
        spending: '1780.6500',
        comparedSpending: '1802.8500',
        categories: [
          category('Groceries', '191.1500', '225.7500'),
          category('Eating Out', '41.2000', '28.8000'),
          category('Bills', '1548.3000', '1548.3000'),
        ],
        uncategorised: { spending: '0.0000', count: 0 },
      },
    ],
  };
}

describe('compared with the month before', () => {
  const today = new Date(2026, 7, 20);

  it('says each category of the last complete month as less, more or the same, exactly', () => {
    expect(comparedRows(report('2026-07', true), 'USD', today)).toEqual([
      {
        id: 'cat-Groceries',
        name: 'Groceries',
        spending: '191.1500',
        movement: 'less',
        difference: '34.6000',
      },
      {
        id: 'cat-Eating Out',
        name: 'Eating Out',
        spending: '41.2000',
        movement: 'more',
        difference: '12.4000',
      },
      {
        id: 'cat-Bills',
        name: 'Bills',
        spending: '1548.3000',
        movement: 'same',
        difference: '0.0000',
      },
    ]);
  });

  it('never compares the month in progress, whatever the report says', () => {
    expect(comparedRows(report('2026-08', true), 'USD', today)).toBeNull();
    expect(comparedRows(report('2026-08', false), 'USD', today)).toBeNull();
  });

  it('never compares a month the server still counts as open', () => {
    expect(comparedRows(report('2026-07', false), 'USD', today)).toBeNull();
  });

  it('shows nothing for a currency the month has no rows in, or before the report arrives', () => {
    expect(comparedRows(report('2026-07', true), 'EUR', today)).toBeNull();
    expect(comparedRows(null, 'USD', today)).toBeNull();
  });
});

describe('the rest', () => {
  it('names a CSV from the report and the two periods only', () => {
    expect(csvFileName('income-and-spending', '2025-09', '2026-08')).toBe(
      'budget-owl-income-and-spending-2025-09-2026-08.csv',
    );
  });
});

describe('ReportsService', () => {
  let http: HttpTestingController;
  let service: ReportsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ReportsService);
  });

  afterEach(() => http.verify());

  it('sends tagId to both reports and the CSV only when a tag is chosen (#96)', () => {
    service.incomeAndSpending('2025-09', '2026-08', 'g1').subscribe();
    service.spendingByCategory('2026-07', '2026-07', 'g1').subscribe();
    service.csv('spending-by-category', '2026-07', '2026-07', 'g1').subscribe();
    const tagged = http.match((r) => r.url.startsWith('/api/reports/'));
    expect(tagged.map((r) => r.request.params.get('tagId'))).toEqual(['g1', 'g1', 'g1']);
    tagged.forEach((r) => r.flush(null));

    service.incomeAndSpending('2025-09', '2026-08').subscribe();
    const plain = http.expectOne((r) => r.url === '/api/reports/income-and-spending');
    expect(plain.request.params.has('tagId')).toBe(false);
    plain.flush(null);
  });

  it('asks for income and spending with both periods, and keeps every amount a string', async () => {
    const report = firstValueFrom(service.incomeAndSpending('2025-09', '2026-08'));

    const request = http.expectOne(
      (r) =>
        r.url === '/api/reports/income-and-spending' &&
        r.params.get('from') === '2025-09' &&
        r.params.get('to') === '2026-08',
    );
    expect(request.request.method).toBe('GET');
    request.flush({
      from: '2025-09',
      to: '2026-08',
      baseCurrency: 'GBP',
      currencies: [
        {
          currency: 'GBP',
          months: [
            {
              period: '2026-08',
              income: '123456789012345.6789',
              spending: '-50.0000',
              uncategorisedIn: '0.0000',
              uncategorisedOut: '0.0000',
              kept: '123456789012395.6789',
              complete: false,
            },
          ],
          totals: {
            income: '123456789012345.6789',
            spending: '-50.0000',
            uncategorisedIn: '0.0000',
            uncategorisedOut: '0.0000',
            kept: '123456789012395.6789',
          },
          averageKept: null,
          bestMonth: null,
          completeMonths: 0,
          uncategorisedCount: 0,
          transactionCount: 2,
        },
      ],
    } satisfies IncomeAndSpending);

    const month = (await report).currencies[0].months[0];
    expect(typeof month.income).toBe('string');
    expect(month.income).toBe('123456789012345.6789');
    expect(month.spending).toBe('-50.0000');
  });

  it('asks for spending by category for one month', async () => {
    const report = firstValueFrom(service.spendingByCategory('2026-07', '2026-07'));

    const request = http.expectOne((r) => r.url === '/api/reports/spending-by-category');
    expect(request.request.params.get('from')).toBe('2026-07');
    expect(request.request.params.get('to')).toBe('2026-07');
    request.flush({
      from: '2026-07',
      to: '2026-07',
      comparedFrom: '2026-06',
      comparedTo: '2026-06',
      complete: true,
      baseCurrency: 'GBP',
      currencies: [],
    });
    expect((await report).comparedFrom).toBe('2026-06');
  });

  it('asks for the same resource as CSV, with Accept and nothing else', async () => {
    const file = firstValueFrom(service.csv('spending-by-category', '2026-07', '2026-07'));

    const request = http.expectOne((r) => r.url === '/api/reports/spending-by-category');
    expect(request.request.headers.get('Accept')).toBe('text/csv');
    expect(request.request.responseType).toBe('blob');
    expect(request.request.method).toBe('GET');
    request.flush(new Blob(['"currency"\r\n'], { type: 'text/csv' }));
    expect(await file).toBeInstanceOf(Blob);
  });
});

describe('formatting a share', () => {
  it('formats the server’s ratio with Intl and computes nothing', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const i18n = TestBed.inject(I18nService);
    await i18n.use('en-GB');

    expect(i18n.formatPercent('0.1600')).toBe('16%');
    expect(i18n.formatPercent('-0.2200')).toBe('22%');
    // The server's figure wins even where it looks odd: the page never recomputes it.
    expect(i18n.formatPercent('0.1555')).toBe('16%');
    expect(i18n.formatPercent('not a ratio')).toBe('');
  });

  it('formats a range of months as one range, not two dates', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const i18n = TestBed.inject(I18nService);
    await i18n.use('en-GB');

    // Intl puts thin spaces around the dash; the shape is what matters here.
    expect(i18n.formatMonthRange('2025-09', '2026-08').replace(/\s/g, ' ')).toBe(
      'Sept 2025 – Aug 2026',
    );
    expect(i18n.formatMonthShort('2026-08')).toBe('Aug 2026');
    expect(i18n.formatMonthRange('2026-13', '2026-08')).toBe('');
  });
});
