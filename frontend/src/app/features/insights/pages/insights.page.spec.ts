import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../../core/api-error';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { OWNER, OWNER_MEMBERSHIP, fakeAuth, settle } from '../../../testing/helpers';
import {
  CategorySpending,
  CurrencyIncomeAndSpending,
  IncomeAndSpending,
  MonthFigures,
  SpendingByCategory,
} from '../data/reports.models';
import { ReportsService } from '../data/reports.service';
import { Tag } from '../../categories/data/tag.models';
import { TagsService } from '../../categories/data/tags.service';
import { InsightsPage } from './insights.page';

function month(period: string, overrides: Partial<MonthFigures> = {}): MonthFigures {
  return {
    period,
    income: '3159.0900',
    spending: '2080.4400',
    uncategorisedIn: '0.0000',
    uncategorisedOut: '0.0000',
    kept: '1078.6500',
    complete: true,
    ...overrides,
  };
}

const USD: CurrencyIncomeAndSpending = {
  currency: 'USD',
  months: [
    month('2026-06'),
    month('2026-07', { spending: '-50.0000', kept: '3209.0900' }),
    month('2026-08', { income: '220.0000', spending: '1872.6500', complete: false }),
  ],
  totals: {
    income: '6538.1800',
    spending: '3903.0900',
    uncategorisedIn: '0.0000',
    uncategorisedOut: '0.0000',
    kept: '2635.0900',
  },
  // Deliberately not the mean of the months above: the page shows the server's figure and never
  // computes its own.
  averageKept: '1078.6500',
  bestMonth: { period: '2026-07', kept: '3209.0900' },
  completeMonths: 11,
  uncategorisedCount: 3,
  transactionCount: 41,
};

const EUR: CurrencyIncomeAndSpending = {
  ...USD,
  currency: 'EUR',
  averageKept: '12.0000',
};

const INCOME: IncomeAndSpending = {
  from: '2025-09',
  to: '2026-08',
  baseCurrency: 'USD',
  currencies: [USD],
};

function category(name: string, overrides: Partial<CategorySpending> = {}): CategorySpending {
  return {
    categoryId: `cat-${name}`,
    name,
    archived: false,
    spending: '100.0000',
    comparedSpending: '100.0000',
    change: '0.0000',
    share: '0.0500',
    direct: '100.0000',
    children: [],
    ...overrides,
  };
}

/** August so far, against all of July. */
const AUGUST: SpendingByCategory = {
  from: '2026-08',
  to: '2026-08',
  comparedFrom: '2026-07',
  comparedTo: '2026-07',
  complete: false,
  baseCurrency: 'USD',
  currencies: [
    {
      currency: 'USD',
      spending: '1872.6500',
      comparedSpending: '1943.1000',
      categories: [
        // The share is the server's own: 83% because it said "0.8300".
        category('Bills', {
          spending: '1548.3000',
          share: '0.8300',
          children: [category('Rent', { spending: '1200.0000' })],
        }),
        category('Groceries', { spending: '191.1500', share: '0.1000' }),
        category('Transport', { spending: '92.0000' }),
        category('Eating Out', { spending: '41.2000', share: '0.0200' }),
        category('Shopping', { spending: '-50.0000', change: null, share: null }),
        category('Archived thing', { archived: true }),
        category('Seventh'),
      ],
      uncategorised: { spending: '92.1500', count: 3 },
    },
  ],
};

/** July, complete, against June. */
const JULY: SpendingByCategory = {
  from: '2026-07',
  to: '2026-07',
  comparedFrom: '2026-06',
  comparedTo: '2026-06',
  complete: true,
  baseCurrency: 'USD',
  currencies: [
    {
      currency: 'USD',
      spending: '1780.6500',
      comparedSpending: '1802.8500',
      categories: [
        category('Groceries', { spending: '191.1500', comparedSpending: '225.7500' }),
        category('Eating Out', { spending: '41.2000', comparedSpending: '28.8000' }),
        category('Bills', { spending: '1548.3000', comparedSpending: '1548.3000' }),
      ],
      uncategorised: { spending: '0.0000', count: 0 },
    },
  ],
};

describe('InsightsPage', () => {
  let reports: {
    incomeAndSpending: ReturnType<typeof vi.fn>;
    spendingByCategory: ReturnType<typeof vi.fn>;
    csv: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    // The device's own date decides the months: 20 August 2026, local time.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 7, 20, 12));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  async function render(
    options: {
      role?: HouseholdRole;
      income?: IncomeAndSpending;
      august?: SpendingByCategory;
      july?: SpendingByCategory;
      failWith?: ApiError;
      /** The household's tags (#96); none unless given. */
      tags?: readonly Tag[];
    } = {},
  ): Promise<ComponentFixture<InsightsPage>> {
    const auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD', role: options.role ?? 'OWNER' },
    });
    reports = {
      incomeAndSpending: vi
        .fn()
        .mockReturnValue(
          options.failWith ? throwError(() => options.failWith) : of(options.income ?? INCOME),
        ),
      spendingByCategory: vi.fn((from: string) =>
        of(from === '2026-07' ? (options.july ?? JULY) : (options.august ?? AUGUST)),
      ),
      csv: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: ReportsService, useValue: reports },
        {
          provide: TagsService,
          useValue: {
            listOrNone: vi.fn().mockReturnValue(of([...(options.tags ?? [])])),
          },
        },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(InsightsPage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<InsightsPage>): HTMLElement => fixture.nativeElement;
  const text = (fixture: ComponentFixture<InsightsPage>): string => root(fixture).textContent ?? '';
  const squash = (value: string): string => value.replace(/\s+/g, ' ').trim();

  /** A button by what a screen reader announces: its aria-label, or else its text. */
  function buttonNamed(container: HTMLElement, name: RegExp): HTMLButtonElement {
    const found = Array.from(container.querySelectorAll('button')).find((button) =>
      name.test(squash(button.getAttribute('aria-label') ?? button.textContent ?? '')),
    );
    if (!found) {
      throw new Error(`no button named ${String(name)}`);
    }
    return found;
  }

  it('asks for the last twelve months, this month, and the last complete month', async () => {
    await render();

    expect(reports.incomeAndSpending).toHaveBeenCalledWith('2025-09', '2026-08', undefined);
    expect(reports.spendingByCategory).toHaveBeenCalledWith('2026-08', '2026-08', undefined);
    expect(reports.spendingByCategory).toHaveBeenCalledWith('2026-07', '2026-07', undefined);
    expect(reports.spendingByCategory).toHaveBeenCalledTimes(2);
  });

  it('says what the page is, with the two ranges', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('h1')?.textContent).toContain('Insights');
    expect(text(fixture)).toContain('How your money moved over time.');
    expect(buttonNamed(root(fixture), /^12 months$/).getAttribute('aria-pressed')).toBe('true');
    expect(buttonNamed(root(fixture), /^6 months$/).getAttribute('aria-pressed')).toBe('false');
    const headings = Array.from(root(fixture).querySelectorAll('h2')).map((h) =>
      squash(h.textContent ?? ''),
    );
    expect(headings).toEqual([
      'Coming in and going out',
      'Where August went',
      'Compared with June',
    ]);
  });

  it('shows two tiles, each the server’s figure, and no average it was not sent', async () => {
    const fixture = await render();

    const tiles = Array.from(root(fixture).querySelectorAll('.tile')).map((tile) =>
      squash(tile.textContent ?? ''),
    );
    expect(tiles).toEqual([
      'Kept a month, on average $1,078.65 Over 11 full months',
      'August so far $1,872.65 July: $1,943.10 in all',
    ]);
    expect(text(fixture)).not.toContain('Average spent a month');
    expect(text(fixture)).not.toContain('Average coming in');
  });

  it('adds the two average tiles once the server sends them (API gap 9)', async () => {
    const fixture = await render({
      income: {
        ...INCOME,
        currencies: [{ ...USD, averageSpending: '2080.4400', averageIncome: '3159.0900' }],
      },
    });

    const tiles = Array.from(root(fixture).querySelectorAll('.tile .tile-label')).map((label) =>
      squash(label.textContent ?? ''),
    );
    expect(tiles).toEqual([
      'Average spent a month',
      'Average coming in',
      'Kept a month, on average',
      'August so far',
    ]);
    expect(text(fixture)).toContain('$2,080.44');
    expect(text(fixture)).toContain('$3,159.09');
  });

  it('shows no kept tile, rather than $0, when no month is complete', async () => {
    const fixture = await render({
      income: {
        ...INCOME,
        currencies: [{ ...USD, averageKept: null, bestMonth: null, completeMonths: 0 }],
      },
    });

    expect(text(fixture)).not.toContain('Kept a month, on average');
    expect(text(fixture)).toContain('August so far');
  });

  it('draws a bar pair a month as a picture, hatching the unfinished month and saying so', async () => {
    const fixture = await render();

    const bars = root(fixture).querySelector('app-income-bars .bars')!;
    expect(bars.getAttribute('aria-hidden')).toBe('true');
    expect(bars.querySelectorAll('.month')).toHaveLength(3);
    expect(bars.querySelectorAll('.month.unfinished')).toHaveLength(1);
    expect(bars.querySelector('.month.unfinished .label')?.textContent).toContain('Aug');
    expect(squash(root(fixture).querySelector('.legend')?.textContent ?? '')).toBe(
      "Coming in Going out August isn't finished yet.",
    );
  });

  it('has a real table behind the bars, and says negative spending is drawn at zero', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('summary')?.textContent).toContain('Show as a table');
    const table = root(fixture).querySelector('table')!;
    expect(table.querySelector('caption')?.textContent).toContain('in USD');
    const july = Array.from(table.querySelectorAll('tbody tr'))[1];
    expect(Array.from(july.children).map((cell) => squash(cell.textContent ?? ''))).toEqual([
      'July 2026',
      '$3,159.09',
      '-$50.00',
      '$0.00',
      '$0.00',
      '$3,209.09',
    ]);
    expect(squash(table.querySelector('tbody')?.textContent ?? '')).toContain(
      'August 2026 (so far)',
    );
    expect(text(fixture)).toContain('Months where refunds beat spending are drawn at zero.');
  });

  it('lists where this month went with the server’s share, and none for a non-positive row', async () => {
    const fixture = await render();

    const first = squash(root(fixture).querySelector('.category')?.textContent ?? '');
    expect(first).toContain('Bills 83% $1,548.30');
    const shopping = Array.from(root(fixture).querySelectorAll('.category')).find((row) =>
      row.textContent?.includes('Shopping'),
    )!;
    expect(shopping.querySelector('.share')).toBeNull();
    expect(shopping.querySelector('.share-track')).toBeNull();
  });

  it('links what needs a category to Transactions', async () => {
    const fixture = await render();

    const link = Array.from(root(fixture).querySelectorAll('a')).find((a) =>
      a.textContent?.includes('needs a category'),
    )!;
    expect(squash(link.textContent ?? '')).toBe('$92.15 needs a category');
    expect(link.getAttribute('href')).toBe('/transactions?filter=uncategorised');
  });

  it('puts rows past the sixth behind "Show all", and opens a parent to its children', async () => {
    const fixture = await render();

    expect(root(fixture).querySelectorAll('.categories > .category')).toHaveLength(6);
    buttonNamed(root(fixture), /Show all 7 categories/).click();
    await settle(fixture);
    expect(root(fixture).querySelectorAll('.categories > .category')).toHaveLength(7);

    buttonNamed(root(fixture), /Show what's in Bills/).click();
    await settle(fixture);
    expect(text(fixture)).toContain('Rent');
  });

  it('compares the last complete month with the one before: less, more and the same', async () => {
    const fixture = await render();

    const rows = Array.from(root(fixture).querySelectorAll('.compared')).map((row) =>
      squash(row.textContent ?? ''),
    );
    expect(rows).toEqual([
      'Groceries $34.60 less than June $191.15',
      'Eating Out $12.40 more than June $41.20',
      'Bills Same as June $1,548.30',
    ]);
  });

  it('never compares the month in progress, even if a report for it came back', async () => {
    const fixture = await render({ july: { ...AUGUST } });

    expect(text(fixture)).not.toContain('Compared with');
    expect(root(fixture).querySelector('.compared')).toBeNull();
  });

  it('never compares a month the server still counts as open', async () => {
    const fixture = await render({ july: { ...JULY, complete: false } });

    expect(text(fixture)).not.toContain('Compared with');
  });

  it('shows one sentence, and no tiles or bars, when nothing was recorded', async () => {
    const fixture = await render({
      income: { ...INCOME, currencies: [{ ...USD, transactionCount: 0 }] },
    });

    expect(squash(text(fixture))).toContain('Nothing to show yet. Insights fill in after a month.');
    expect(root(fixture).querySelector('.tile')).toBeNull();
    expect(root(fixture).querySelector('app-income-bars')).toBeNull();
  });

  it('offers a currency switcher when there are several, and never a combined figure', async () => {
    const fixture = await render({ income: { ...INCOME, currencies: [USD, EUR] } });

    expect(buttonNamed(root(fixture), /^USD$/).getAttribute('aria-pressed')).toBe('true');
    expect(text(fixture)).toContain('$1,078.65');

    buttonNamed(root(fixture), /^EUR$/).click();
    await settle(fixture);

    expect(buttonNamed(root(fixture), /^EUR$/).getAttribute('aria-pressed')).toBe('true');
    expect(text(fixture)).toContain('€12.00');
    expect(text(fixture)).not.toContain('$1,078.65');
    // Neither month report has EUR rows: no tile, list or comparison borrows the dollars.
    expect(text(fixture)).not.toContain('August so far');
    expect(text(fixture)).not.toContain('Compared with');
  });

  it('offers no switcher for one currency', async () => {
    const fixture = await render();

    expect(
      root(fixture).querySelector('[aria-labelledby="insights-currency-label"][role="group"]'),
    ).toBeNull();
  });

  it('asks report 1 again for six months, and saves nothing', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), /^6 months$/).click();
    await settle(fixture);

    expect(reports.incomeAndSpending).toHaveBeenLastCalledWith('2026-03', '2026-08', undefined);
    expect(buttonNamed(root(fixture), /^6 months$/).getAttribute('aria-pressed')).toBe('true');
  });

  it('shows a VIEWER everything an OWNER sees', async () => {
    const owner = squash(text(await render({ role: 'OWNER' })));
    TestBed.resetTestingModule();
    const viewer = squash(text(await render({ role: 'VIEWER' })));

    expect(viewer).toBe(owner);
    expect(viewer).toContain('Download CSV');
  });

  it('asks the server for the CSV rather than building one', async () => {
    const fixture = await render();
    reports.csv.mockReturnValue(of(new Blob(['x'], { type: 'text/csv' })));
    const created = vi.fn().mockReturnValue('blob:report');
    const revoked = vi.fn();
    vi.stubGlobal(
      'URL',
      Object.assign(URL, { createObjectURL: created, revokeObjectURL: revoked }),
    );
    let attachedWhenClicked: boolean | undefined;
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      attachedWhenClicked = this.isConnected;
    });

    buttonNamed(root(fixture), /Download CSV of income and spending/).click();
    await settle(fixture);
    buttonNamed(root(fixture), /Download CSV of where August went/).click();
    await settle(fixture);

    expect(reports.csv).toHaveBeenCalledWith(
      'income-and-spending',
      '2025-09',
      '2026-08',
      undefined,
    );
    expect(reports.csv).toHaveBeenCalledWith(
      'spending-by-category',
      '2026-08',
      '2026-08',
      undefined,
    );
    expect(click).toHaveBeenCalled();
    // Clicked while attached, then gone; the URL is revoked after the click's task, not in it.
    expect(attachedWhenClicked).toBe(true);
    expect(document.querySelector('a[download]')).toBeNull();
    await vi.waitFor(() => expect(revoked).toHaveBeenCalledWith('blob:report'));
    click.mockRestore();
    vi.unstubAllGlobals();
  });

  it('offers a retry when the reports cannot be read', async () => {
    const fixture = await render({
      failWith: new ApiError(500, 'internal-error'),
    });

    expect(buttonNamed(root(fixture), /Try again/)).toBeTruthy();
  });

  describe('Tag (#96)', () => {
    const VACATION: Tag = { id: 'g1', name: 'Vacation', transactionCount: 4 };

    async function chooseTag(fixture: ComponentFixture<InsightsPage>, value: string) {
      const select = root(fixture).querySelector<HTMLSelectElement>('#insights-tag')!;
      select.value = value;
      select.dispatchEvent(new Event('change'));
      await settle(fixture);
    }

    it('is not offered when the household has no tags', async () => {
      const fixture = await render();

      expect(root(fixture).querySelector('#insights-tag')).toBeNull();
    });

    it('asks every report again with the tag, and says only its rows count', async () => {
      const fixture = await render({ tags: [VACATION] });

      await chooseTag(fixture, 'g1');

      expect(reports.incomeAndSpending).toHaveBeenLastCalledWith('2025-09', '2026-08', 'g1');
      expect(reports.spendingByCategory).toHaveBeenCalledWith('2026-08', '2026-08', 'g1');
      expect(reports.spendingByCategory).toHaveBeenLastCalledWith('2026-07', '2026-07', 'g1');
      expect(text(fixture)).toContain('Only transactions tagged Vacation.');
      expect(text(fixture)).toContain('Showing transactions tagged Vacation.');
    });

    it('keeps the tag as the range changes, and drops it for All transactions', async () => {
      const fixture = await render({ tags: [VACATION] });
      await chooseTag(fixture, 'g1');

      buttonNamed(root(fixture), /^6 months$/).click();
      await settle(fixture);
      expect(reports.incomeAndSpending).toHaveBeenLastCalledWith('2026-03', '2026-08', 'g1');

      await chooseTag(fixture, '');
      expect(reports.incomeAndSpending).toHaveBeenLastCalledWith('2026-03', '2026-08', undefined);
      expect(reports.spendingByCategory).toHaveBeenLastCalledWith('2026-07', '2026-07', undefined);
      expect(text(fixture)).not.toContain('Only transactions tagged');
    });

    it('keeps the figures and the choice that were showing when the tagged reports fail', async () => {
      const fixture = await render({ tags: [VACATION] });
      reports.incomeAndSpending.mockReturnValue(
        throwError(() => new ApiError(500, 'internal-error')),
      );

      await chooseTag(fixture, 'g1');

      expect(text(fixture)).not.toContain('Only transactions tagged');
      expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
    });
  });
});
