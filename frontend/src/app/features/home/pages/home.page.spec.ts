import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { HouseholdRole } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { OWNER, OWNER_MEMBERSHIP, apiError, fakeAuth, settle } from '../../../testing/helpers';
import { AccountsService } from '../../accounts/data/accounts.service';
import { AssetsService } from '../../assets/data/assets.service';
import { NetWorthHistory } from '../../assets/data/net-worth-history.models';
import { NetWorthHistoryService } from '../../assets/data/net-worth-history.service';
import { BillsService } from '../../bills/data/bills.service';
import { PeriodSummaryService } from '../../bills/data/summary.service';
import { AdviceService } from '../../advice/data/advice.service';
import { CheckInService } from '../../check-in/data/check-in.service';
import { DebtPlanService } from '../../debt/data/debt-plan.service';
import { EnvelopesService } from '../../envelopes/data/envelopes.service';
import { GoalsService } from '../../goals/data/goals.service';
import { ReportsService } from '../../insights/data/reports.service';
import {
  SUMMARY,
  WEEK,
  account,
  bill,
  billsPage,
  envelope,
  envelopePage,
  goal,
  goalPage,
  occurrence,
  pageOf,
  plan,
  categoryRow,
  spendingGroup,
  spendingReport,
} from '../testing/home-fixtures';
import { ReleaseNotesService } from '../../whats-new/data/release-notes.service';
import { HomePage } from './home.page';

describe('HomePage', () => {
  const summary = { get: vi.fn() };
  const bills = { list: vi.fn() };
  const envelopes = { list: vi.fn() };
  const accounts = { list: vi.fn() };
  const goals = { list: vi.fn() };
  const debtPlan = { get: vi.fn() };
  const reports = { spendingByCategory: vi.fn() };
  const checkIns = { current: vi.fn() };
  const assets = { netWorth: vi.fn() };
  const releaseNotes = { list: vi.fn() };
  const adviceService = { get: vi.fn(), dismiss: vi.fn() };
  const history = { history: vi.fn() };
  const point = (day: string, netWorth: string) => ({
    day,
    netWorth,
    assets: '0.0000',
    accounts: '0.0000',
    debts: '0.0000',
  });
  const historyOf = (points: NetWorthHistory['points']): NetWorthHistory => ({
    currency: 'GBP',
    startsOn: null,
    startsWith: null,
    points,
    parts: [],
  });
  const worth = (assetCount: number) => ({
    currency: 'GBP',
    netWorth: '141800.0000',
    assets: '410000.0000',
    accounts: '-200.0000',
    debts: '268000.0000',
    assetsByKind: [],
    notInTotal: [],
    trend: [],
    assetCount,
  });

  beforeEach(() => {
    assets.netWorth.mockReturnValue(of(worth(0)));
    history.history.mockReturnValue(of(historyOf([])));
    releaseNotes.list.mockReturnValue(of([]));
    adviceService.get.mockReturnValue(
      of({ period: '2026-11', currency: 'GBP', today: '2026-11-29', overBy: null, tips: [] }),
    );
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 29, 9, 0));
    summary.get.mockReturnValue(of(SUMMARY));
    bills.list.mockImplementation((period: string) =>
      of(
        billsPage([
          bill(`rent-${period}`, `Rent ${period}`, [
            occurrence(`${period}-01`, { status: 'PAID' }),
          ]),
          ...(period === '2026-12' ? [bill('water', 'Water', [occurrence('2026-12-02')])] : []),
        ]),
      ),
    );
    envelopes.list.mockReturnValue(
      of(envelopePage([envelope('Groceries', '750.0000', '42.1000')])),
    );
    accounts.list.mockReturnValue(of(pageOf([account('Current', '57.5000')])));
    goals.list.mockReturnValue(of(goalPage([goal('Japan', '890.0000', '3500.0000')])));
    debtPlan.get.mockReturnValue(of(plan()));
    reports.spendingByCategory.mockReturnValue(
      of(
        spendingReport(
          spendingGroup('GBP', '780.0000', [categoryRow('c1', 'Groceries', '400.0000')]),
        ),
      ),
    );
    checkIns.current.mockReturnValue(of(WEEK));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.clearAllMocks();
  });

  async function render(role: HouseholdRole | null = 'OWNER'): Promise<ComponentFixture<HomePage>> {
    const user = role
      ? { ...OWNER, household: { ...OWNER_MEMBERSHIP, role } }
      : { ...OWNER, household: null };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: fakeAuth(user) },
        { provide: PeriodSummaryService, useValue: summary },
        { provide: AdviceService, useValue: adviceService },
        { provide: BillsService, useValue: bills },
        { provide: EnvelopesService, useValue: envelopes },
        { provide: AccountsService, useValue: accounts },
        { provide: GoalsService, useValue: goals },
        { provide: DebtPlanService, useValue: debtPlan },
        { provide: ReportsService, useValue: reports },
        { provide: CheckInService, useValue: checkIns },
        { provide: AssetsService, useValue: assets },
        { provide: NetWorthHistoryService, useValue: history },
        { provide: ReleaseNotesService, useValue: releaseNotes },
      ],
    });
    const fixture = TestBed.createComponent(HomePage);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<HomePage>): HTMLElement => fixture.nativeElement;
  const card = (fixture: ComponentFixture<HomePage>, heading: string): HTMLElement | null =>
    Array.from(root(fixture).querySelectorAll<HTMLElement>('section')).find(
      (section) => section.querySelector('h2')?.textContent?.trim() === heading,
    ) ?? null;
  const headings = (fixture: ComponentFixture<HomePage>): string[] =>
    Array.from(root(fixture).querySelectorAll('h2')).map((h) => h.textContent?.trim() ?? '');

  it('names the device’s month and day, and reads every card for that month', async () => {
    const fixture = await render();

    expect(root(fixture).querySelector('h1')?.textContent).toContain(
      'November 2026 · day 29 of 30',
    );
    expect(headings(fixture)).toEqual([
      "What's left",
      'Spending by category',
      'Coming up',
      'Envelopes',
      'Accounts',
      'Goals',
      'Debt',
    ]);
    expect(summary.get).toHaveBeenCalledWith('2026-11');
    expect(envelopes.list).toHaveBeenCalledWith('2026-11', false);
    expect(accounts.list).toHaveBeenCalledWith(false);
    expect(goals.list).toHaveBeenCalledWith(false);
    expect(reports.spendingByCategory).toHaveBeenCalledWith('2026-11', '2026-11');
    expect(card(fixture, 'Spending by category')?.textContent).toContain(
      '£780.00 spent so far in November 2026',
    );
    expect(card(fixture, "What's left")?.textContent).toContain('£837.00');
    expect(card(fixture, 'Accounts')?.textContent).toContain('£57.50');
    // The prompt says what the server counted, and opens the check-in.
    expect(root(fixture).querySelector('aside')?.textContent).toContain(
      '3 charges waiting on a category.',
    );
  });

  it('reads next month’s bills too when the two weeks ahead cross month end', async () => {
    const fixture = await render();

    expect(bills.list.mock.calls).toEqual([
      ['2026-11', false],
      ['2026-12', false],
    ]);
    expect(card(fixture, 'Coming up')?.textContent).toContain('Water');
  });

  it('reads only this month’s bills when the window stays inside it', async () => {
    vi.setSystemTime(new Date(2026, 10, 10, 9, 0));
    await render();

    expect(bills.list.mock.calls).toEqual([['2026-11', false]]);
  });

  it('fails one card alone, and Try again reads only that card', async () => {
    goals.list.mockReturnValueOnce(throwError(() => apiError(500)));
    const fixture = await render();

    const failed = card(fixture, 'Goals');
    expect(failed?.textContent).toContain("Couldn't load this.");
    expect(card(fixture, 'Accounts')?.textContent).toContain('Current');
    expect(card(fixture, "What's left")?.textContent).not.toContain("Couldn't load this.");

    failed?.querySelector('button')?.click();
    await settle(fixture);

    expect(card(fixture, 'Goals')?.textContent).toContain('Japan');
    expect(goals.list).toHaveBeenCalledTimes(2);
    expect(accounts.list).toHaveBeenCalledTimes(1);
  });

  it('fails the spending card alone, and Try again reads only that card', async () => {
    reports.spendingByCategory.mockReturnValueOnce(throwError(() => apiError(500)));
    const fixture = await render();

    const failed = card(fixture, 'Spending by category');
    expect(failed?.textContent).toContain("Couldn't load this.");
    expect(card(fixture, 'Goals')?.textContent).toContain('Japan');

    failed?.querySelector('button')?.click();
    await settle(fixture);

    expect(card(fixture, 'Spending by category')?.textContent).toContain('Groceries');
    expect(reports.spendingByCategory).toHaveBeenCalledTimes(2);
    expect(goals.list).toHaveBeenCalledTimes(1);
  });

  it('hides the debt card for a household with no debts', async () => {
    debtPlan.get.mockReturnValue(of(plan({ debtCount: 0, currencies: [] })));
    const fixture = await render();

    expect(headings(fixture)).not.toContain('Debt');
  });

  it('adds a net worth card, last, once the household has an asset, restating the server', async () => {
    assets.netWorth.mockReturnValue(of(worth(1)));
    const fixture = await render();

    expect(headings(fixture).at(-1)).toBe('Net worth');
    expect(card(fixture, 'Net worth')?.textContent).toContain('£141,800.00');
    expect(card(fixture, 'Net worth')?.textContent).toContain(
      'Assets £410,000.00 · accounts -£200.00 · debts £268,000.00',
    );
  });

  it('draws a one-year sparkline named by its two ends when there are two month ends', async () => {
    assets.netWorth.mockReturnValue(of(worth(1)));
    history.history.mockReturnValue(
      of(historyOf([point('2026-10-31', '130000.0000'), point('2026-11-29', '141800.0000')])),
    );
    const fixture = await render();

    expect(history.history).toHaveBeenCalledWith('1y');
    const spark = card(fixture, 'Net worth')?.querySelector('svg[role="img"]');
    expect(spark?.getAttribute('aria-label')).toBe(
      'Net worth over the past year: £130,000.00 in October 2026 to £141,800.00 in November 2026',
    );
    expect(card(fixture, 'Net worth')?.querySelector('a[href="/net-worth"]')).not.toBeNull();
  });

  it('draws no sparkline with fewer than two points, or when history is not offered', async () => {
    assets.netWorth.mockReturnValue(of(worth(1)));
    history.history.mockReturnValue(of(historyOf([point('2026-11-29', '141800.0000')])));
    const one = await render();
    expect(card(one, 'Net worth')?.querySelector('svg')).toBeNull();
    TestBed.resetTestingModule();

    history.history.mockReturnValue(throwError(() => apiError(404)));
    const behind = await render();
    expect(card(behind, 'Net worth')?.textContent).toContain('£141,800.00');
    expect(card(behind, 'Net worth')?.querySelector('svg')).toBeNull();
  });

  it('shows no net worth card when it cannot be read', async () => {
    assets.netWorth.mockReturnValue(throwError(() => apiError(500)));
    const fixture = await render();

    expect(headings(fixture)).not.toContain('Net worth');
  });

  it('hides the check-in prompt on a completed week and when it cannot be read', async () => {
    checkIns.current.mockReturnValue(throwError(() => apiError(500)));
    const fixture = await render();

    expect(root(fixture).querySelector('aside')).toBeNull();
    expect(headings(fixture)).toContain("What's left");
  });

  it('shows a VIEWER every card and no write control; the check-in opens', async () => {
    const fixture = await render('VIEWER');

    expect(headings(fixture)).toEqual([
      "What's left",
      'Spending by category',
      'Coming up',
      'Envelopes',
      'Accounts',
      'Goals',
      'Debt',
    ]);
    expect(root(fixture).querySelector('aside a')?.textContent?.trim()).toBe('Open');
    expect(root(fixture).querySelectorAll('button')).toHaveLength(0);
  });

  it('asks nothing and shows the invitation to someone with no household', async () => {
    const fixture = await render(null);

    expect(root(fixture).querySelector('app-no-household')).not.toBeNull();
    expect(summary.get).not.toHaveBeenCalled();
    expect(accounts.list).not.toHaveBeenCalled();
  });
  it('shows the tips beside What is left, with Pay for a member and no Dismiss (#31)', async () => {
    adviceService.get.mockReturnValue(
      of({
        period: '2026-11',
        currency: 'GBP',
        today: '2026-11-29',
        overBy: {
          amount: '90.0000',
          fromSpending: '90.0000',
          planned: '0.0000',
          notFromAnAccount: '0.0000',
          accounts: [
            {
              accountId: 'acc-amex',
              accountName: 'AMEX',
              accountType: 'CREDIT_CARD',
              amount: '90.0000',
              coverFrom: null,
              dueDate: null,
              owed: '90.0000',
              incomeCovers: null,
            },
          ],
        },
        tips: [
          {
            key: 'card-interest:acc-amex:2026-12-15',
            kind: 'PAY_CARD_TO_AVOID_INTEREST',
            accountId: 'acc-amex',
            accountName: 'AMEX',
            fromAccountId: 'acc-current',
            fromAccountName: 'Current',
            amount: '1240.0000',
            dueDate: '2026-12-15',
            interest: '34.0000',
            apr: '24.990',
            days: 40,
            fromBalance: '3000.0000',
            billsBefore: '0.0000',
            incomeBefore: '0.0000',
            lowestBalance: '1760.0000',
            left: null,
            cards: [],
          },
        ],
      }),
    );
    const fixture = await render();
    const tips = card(fixture, 'Tips');

    expect(root(fixture).textContent).toContain('£90.00 more than planned is on AMEX.');
    expect(tips?.textContent).toContain('Pay AMEX £1,240.00 from Current');
    expect(tips?.querySelector('a[href="/accounts/acc-amex/card?pay=acc-current"]')).not.toBeNull();
    expect(tips?.querySelector('button.btn')).toBeNull();
  });
});
