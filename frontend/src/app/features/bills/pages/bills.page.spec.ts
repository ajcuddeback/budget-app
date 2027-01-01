import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BankService } from '../../bank/data/bank.service';
import { BankLeg, BankRowCandidate } from '../../bank/data/bank.models';
import { LastAccountService } from '../../../core/last-account.service';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { HouseholdRole, Page } from '../../../core/auth.models';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  FakeAuth,
  OWNER,
  OWNER_MEMBERSHIP,
  apiError,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { DebtsService } from '../../debt/data/debts.service';
import { DebtPlanService } from '../../debt/data/debt-plan.service';
import { PlannedExtrasService } from '../../debt/data/planned-extras.service';
import { extra } from '../../../testing/planned-extras';
import { currentDate, currentPeriod, shiftDate, shiftPeriod } from '../../../core/period';
import { CheckInService } from '../../check-in/data/check-in.service';
import { CategoriesService } from '../../categories/data/categories.service';
import {
  Bill,
  BillOccurrence,
  BillsPage,
  BillSuggestion,
  BillTermsRow,
  IncomeList,
  IncomeSource,
  Paycheck,
  PeriodSummary,
} from '../data/bills.models';
import { PlanLinkService } from '../../transactions/data/plan-link.service';
import { Transaction } from '../../transactions/data/transaction.models';
import { RecordedCandidates, TransactionCandidate } from '../../transactions/data/plan-link.models';
import { BillsService } from '../data/bills.service';
import { IncomeService } from '../data/income.service';
import { Schedule } from '../data/schedule.models';
import { PeriodSummaryService } from '../data/summary.service';
import { AdviceService } from '../../advice/data/advice.service';
import { MoneyAdvice } from '../../advice/data/advice.models';
import { BillsPage as BillsPageComponent } from './bills.page';

const MONTHLY: Schedule = {
  kind: 'MONTHLY',
  dayOfMonth: 15,
  month: null,
  dayOfWeek: null,
  anchorDate: null,
};

const WEEKLY: Schedule = {
  kind: 'WEEKLY',
  dayOfMonth: null,
  month: null,
  dayOfWeek: 'FRIDAY',
  anchorDate: null,
};

const IRREGULAR: Schedule = {
  kind: 'IRREGULAR',
  dayOfMonth: null,
  month: null,
  dayOfWeek: null,
  anchorDate: null,
};

const due = (overrides: Partial<BillOccurrence> = {}): BillOccurrence => ({
  billId: 'b1',
  dueDate: '2026-08-15',
  expectedAmount: '1200.0000',
  status: 'DUE',
  actualAmount: null,
  paidDate: null,
  transactionId: null,
  statusSource: 'MANUAL',
  recorded: false,
  overdue: false,
  surprising: false,
  version: null,
  ...overrides,
});

const RENT: Bill = {
  id: 'b1',
  name: 'Rent',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  expectedAmount: '1200.0000',
  currency: 'GBP',
  schedule: MONTHLY,
  amountVaries: false,
  tolerance: null,
  active: true,
  occurrences: [due()],
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 1,
};

/** Four Fridays in August 2026 — four separate payments, each ticked off on its own. */
const CLEANER: Bill = {
  ...RENT,
  id: 'b2',
  name: 'Cleaner',
  expectedAmount: '45.0000',
  schedule: WEEKLY,
  occurrences: ['2026-08-07', '2026-08-14', '2026-08-21', '2026-08-28'].map((dueDate) =>
    due({ billId: 'b2', dueDate, expectedAmount: '45.0000' }),
  ),
};

const VET: Bill = {
  ...RENT,
  id: 'b3',
  name: 'Vet',
  expectedAmount: '80.0000',
  schedule: IRREGULAR,
  occurrences: [],
};

const CURRENT: Account = {
  id: 'a1',
  name: 'Current',
  lastFour: '4412',
  type: 'CHECKING',
  currency: 'GBP',
  openingBalance: '100.0000',
  balance: '57.5000',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-11T09:00:00Z',
  version: 1,
  empty: false,
};

/** A bill that remembers where it is paid from, so Mark paid is one tap. */
const REMEMBERED = { paidFromAccountId: 'a1', paidFromAccountName: 'Current' };

const paycheck = (payDate: string, overrides: Partial<Paycheck> = {}): Paycheck => ({
  incomeSourceId: 'i1',
  payDate,
  plannedAmount: '1100.0000',
  receivedAmount: null,
  currency: 'GBP',
  transactionId: null,
  received: false,
  ...overrides,
});

const SALARY: IncomeSource = {
  id: 'i1',
  name: 'Salary',
  amount: '1100.0000',
  currency: 'GBP',
  payKind: 'FIXED',
  hourlyRate: null,
  minHours: null,
  maxHours: null,
  maxAmount: null,
  schedule: {
    kind: 'FORTNIGHTLY',
    dayOfMonth: null,
    month: null,
    dayOfWeek: 'WEDNESDAY',
    anchorDate: '2026-08-05',
  },
  accountId: null,
  accountName: null,
  sourceOfTruth: 'MANUAL_ESTIMATE',
  active: true,
  startDate: null,
  endDate: null,
  dates: ['2026-08-05', '2026-08-19'],
  paychecks: [paycheck('2026-08-05'), paycheck('2026-08-19')],
  expectedForPeriod: '2200.0000',
  createdAt: '2026-08-01T09:00:00Z',
  updatedAt: '2026-08-01T09:00:00Z',
  version: 1,
};

const billsPage = (bills: readonly Bill[]): BillsPage => ({
  content: [...bills],
  total: '1200.0000',
  outstanding: '340.0000',
  overdue: '0.0000',
  currency: 'GBP',
});

const suggestionsPage = (content: readonly BillSuggestion[]): Page<BillSuggestion> => ({
  content: [...content],
  page: 0,
  size: 20,
  totalElements: content.length,
  totalPages: content.length > 0 ? 1 : 0,
});

const incomeList = (sources: readonly IncomeSource[]): IncomeList => ({
  content: [...sources],
  total: '2200.0000',
  currency: 'GBP',
});

/** A month that does not add up: £2,200 in, £2,000 of bills, £380 set aside. */
const SHORT: PeriodSummary = {
  period: '2026-08',
  income: '2200.0000',
  bills: '2000.0000',
  billsOutstanding: '340.0000',
  billsOverdue: '0.0000',
  envelopesAllocated: '380.0000',
  owed: '26480.0000',
  debtCount: 3,
  debtMinimums: '645.0000',
  debtMinimumsNotInBills: '303.0000',
  goalsSetAside: '0.0000',
  goalsCounted: 0,
  debtPlanExtra: null,
  debtPlanExtraExceedsLeft: false,
  left: '-180.0000',
  currency: 'GBP',
};

/** The amount history of RENT: £1,200 from the start, £1,250 from 1 January 2027. */
const START: BillTermsRow = {
  id: 't0',
  effectiveFrom: null,
  expectedAmount: '1200.0000',
  currency: 'GBP',
  amountVaries: false,
  tolerance: null,
};
const RAISE: BillTermsRow = {
  ...START,
  id: 't1',
  effectiveFrom: '2027-01-01',
  expectedAmount: '1250.0000',
};

/** Three £15.49 charges to the same payee from Current, a month apart, with no bill for them. */
const NETFLIX: BillSuggestion = {
  payeeId: 'p1',
  payeeName: 'NETFLIX.COM',
  accountId: 'a1',
  accountName: 'Current',
  amount: '15.4900',
  amountVaries: false,
  tolerance: null,
  cadence: 'MONTHLY',
  occurrences: 3,
  lastDate: '2026-09-03',
  nextDate: '2026-10-03',
  categoryId: null,
  schedule: { ...MONTHLY, dayOfMonth: 3 },
};

describe('BillsPage', () => {
  let auth: FakeAuth;
  const bills = {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    record: vi.fn(),
    forget: vi.fn(),
    termsHistory: vi.fn(),
    removeTerms: vi.fn(),
    suggestions: vi.fn(),
    dismissSuggestion: vi.fn(),
    undismissSuggestion: vi.fn(),
    linkSuggestion: vi.fn(),
    setAside: vi.fn(),
    moveFromSavings: vi.fn(),
  };
  const income = {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    receive: vi.fn(),
    undo: vi.fn(),
  };
  const planLinks = { attach: vi.fn(), billTransactions: vi.fn(), deposits: vi.fn() };
  const bankCandidates = vi.fn();
  const summaries = { get: vi.fn() };
  const adviceService = { get: vi.fn(), dismiss: vi.fn() };
  const debtPlan = { get: vi.fn(() => throwError(() => ({ status: 404 }))) };
  const plannedExtras = { create: vi.fn(), list: vi.fn(), update: vi.fn(), remove: vi.fn() };
  const categoriesService = { list: vi.fn() };
  const accountsService = { list: vi.fn() };
  const debtsService = {
    list: vi.fn(() =>
      of({
        debts: [],
        strategy: 'AVALANCHE',
        currency: 'GBP',
        owed: '0',
        debtMinimums: '0',
        debtCount: 0,
      }),
    ),
  };

  async function render(
    options: {
      role?: HouseholdRole;
      bills?: readonly Bill[];
      income?: readonly IncomeSource[];
      summary?: PeriodSummary;
      /** The household's accounts, for "Paid from". None is the cash household. */
      accounts?: readonly Account[];
      /** What `GET /api/bills/{id}/terms` answers; `null` is a server a release behind (404). */
      terms?: readonly BillTermsRow[] | null;
      /** Open Paid's Show all, for tests about paid rows past the latest three. */
      paidOpen?: boolean;
      /** Over by and tips; none by default. `'fails'` is a server that cannot answer. */
      advice?: MoneyAdvice | 'fails';
      /** A bank connection, and the synced rows it offers for any action (rule 30). */
      bankRows?: readonly BankRowCandidate[];
      /** "Looks like a bill"; none by default. `'fails'` is a server a release behind (404). */
      suggestions?: readonly BillSuggestion[] | 'fails';
      /** The bills response's own figures, over the defaults. */
      billTotals?: Partial<Pick<BillsPage, 'total' | 'outstanding' | 'overdue' | 'saveUpOffered'>>;
      /** The month's reads that answer 500, each failing its own section. */
      fails?: readonly ('bills' | 'income' | 'summary')[];
    } = {},
  ): Promise<ComponentFixture<BillsPageComponent>> {
    // The account last paid from is remembered per browser; one test's choice is not the next's.
    localStorage.clear();
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
    });
    for (const fn of [
      ...Object.values(bills),
      ...Object.values(income),
      summaries.get,
      categoriesService.list,
      accountsService.list,
      planLinks.attach,
      planLinks.billTransactions,
      planLinks.deposits,
    ]) {
      fn.mockReset();
    }

    const fails = (read: 'bills' | 'income' | 'summary') => options.fails?.includes(read) ?? false;
    bills.list.mockReturnValue(
      fails('bills')
        ? throwError(() => apiError(500))
        : of({ ...billsPage(options.bills ?? [RENT]), ...options.billTotals }),
    );
    bills.termsHistory.mockReturnValue(
      options.terms === null
        ? throwError(() => apiError(404, 'not-found'))
        : of(options.terms ?? [START]),
    );
    bills.suggestions.mockReturnValue(
      options.suggestions === 'fails'
        ? throwError(() => apiError(404, 'not-found'))
        : of(suggestionsPage(options.suggestions ?? [])),
    );
    income.list.mockReturnValue(
      fails('income')
        ? throwError(() => apiError(500))
        : of(incomeList(options.income ?? [SALARY])),
    );
    summaries.get.mockReturnValue(
      fails('summary') ? throwError(() => apiError(500)) : of(options.summary ?? SHORT),
    );
    adviceService.get.mockReset();
    adviceService.dismiss.mockReset();
    adviceService.get.mockReturnValue(
      options.advice === 'fails'
        ? throwError(() => apiError(404, 'not-found'))
        : of(
            options.advice ?? {
              period: '2026-08',
              currency: 'GBP',
              today: '2026-08-15',
              overBy: null,
              tips: [],
            },
          ),
    );
    categoriesService.list.mockReturnValue(
      of({ content: [], page: 0, size: 200, totalElements: 0, totalPages: 0 }),
    );
    accountsService.list.mockReturnValue(
      of({
        content: [...(options.accounts ?? [])],
        page: 0,
        size: 200,
        totalElements: 0,
        totalPages: 0,
      }),
    );
    planLinks.deposits.mockReturnValue(of([]));
    planLinks.billTransactions.mockReturnValue(
      of({ currency: 'GBP', transactions: [], truncated: false }),
    );
    bankCandidates.mockReset();
    bankCandidates.mockImplementation((legs: readonly BankLeg[]) =>
      of({ legs: legs.map((one) => ({ accountId: one.accountId, candidates: options.bankRows })) }),
    );
    const bank = options.bankRows
      ? { hasConnection: () => Promise.resolve(true), candidates: bankCandidates }
      : { hasConnection: () => Promise.resolve(false) };

    // Reset first: a couple of these tests render twice, to compare two shapes of the same row.
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: BillsService, useValue: bills },
        { provide: PlanLinkService, useValue: planLinks },
        { provide: IncomeService, useValue: income },
        { provide: PeriodSummaryService, useValue: summaries },
        { provide: AdviceService, useValue: adviceService },
        { provide: CategoriesService, useValue: categoriesService },
        { provide: AccountsService, useValue: accountsService },
        { provide: DebtsService, useValue: debtsService },
        { provide: DebtPlanService, useValue: debtPlan },
        { provide: PlannedExtrasService, useValue: plannedExtras },
        // No bank connection unless asked: Mark paid is one tap, and no sheet looks for the bank's row.
        { provide: BankService, useValue: bank },
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(BillsPageComponent);
    await settle(fixture);
    if (options.paidOpen) {
      buttonNamedOrNull(root(fixture), /^\s*Show all/)?.click();
      await settle(fixture);
    }
    return fixture;
  }

  const root = (fixture: ComponentFixture<BillsPageComponent>): HTMLElement =>
    fixture.nativeElement;
  const text = (fixture: ComponentFixture<BillsPageComponent>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** The month switcher's step, found by its accessible name (an icon button, named by aria-label). */
  function monthStep(host: HTMLElement, name: 'Previous month' | 'Next month'): HTMLButtonElement {
    const nav = host.querySelector('nav[aria-label="Choose a month"]');
    const step = nav?.querySelector<HTMLButtonElement>(`button[aria-label="${name}"]`);
    if (!step) {
      throw new Error(`no ${name} button in the month switcher`);
    }
    return step;
  }

  function buttonNamedOrNull(host: HTMLElement, name: RegExp): HTMLButtonElement | null {
    return (
      Array.from(host.querySelectorAll('button')).find((button) =>
        name.test(button.textContent ?? ''),
      ) ?? null
    );
  }

  /** Picks "Paid from" in whichever dialog is open: the select is required, never defaulted. */
  async function chooseAccount(
    fixture: ComponentFixture<BillsPageComponent>,
    accountId: string,
  ): Promise<void> {
    const select = root(fixture).querySelector<HTMLSelectElement>(
      '#record-paid-from, #mark-paid-account',
    )!;
    select.value = accountId;
    select.dispatchEvent(new Event('change'));
    await settle(fixture);
  }

  function occurrenceRows(fixture: ComponentFixture<BillsPageComponent>): HTMLElement[] {
    return Array.from(root(fixture).querySelectorAll<HTMLElement>('.occurrence'));
  }

  // ------------------------------------------------------------------------ 1. what's left

  it('tells two one-time sources with the same name apart by their dates (#129)', async () => {
    const bonus = (id: string, anchorDate: string): IncomeSource => ({
      ...SALARY,
      id,
      name: 'Bonus',
      schedule: { kind: 'ONE_TIME', dayOfMonth: null, month: null, dayOfWeek: null, anchorDate },
      dates: [anchorDate],
      paychecks: [],
    });
    const fixture = await render({
      income: [SALARY, bonus('i2', '2027-03-03'), bonus('i3', '2027-06-10')],
    });

    const titles = Array.from(root(fixture).querySelectorAll<HTMLElement>('.row-title'))
      .map((el) => el.textContent?.replace(/\s+/g, ' ').trim() ?? '')
      .filter((t) => t.startsWith('Bonus'));
    expect(titles).toEqual(['Bonus · 3 Mar 2027', 'Bonus · 10 Jun 2027']);
    // A recurring source is unchanged: no date beside its name.
    const salary = Array.from(root(fixture).querySelectorAll<HTMLElement>('.row-title')).find(
      (el) => el.textContent?.includes('Salary'),
    );
    expect(salary?.querySelector('.row-date')).toBeNull();
  });

  it('leads with what is left, and renders it negative rather than clamping it', async () => {
    const fixture = await render();

    // "You are £180 short this month" is the information. Clamping to zero would hide exactly
    // what somebody needs to see.
    const headline = root(fixture).querySelector('.headline');
    expect(headline?.textContent).toContain('-£180.00');
    expect(headline?.textContent).toContain('short');
    expect(headline?.classList.contains('is-short')).toBe(true);
  });

  it('says "left" and drops the bad-news styling when the month does add up', async () => {
    const fixture = await render({
      summary: { ...SHORT, left: '420.0000' },
    });

    const headline = root(fixture).querySelector('.headline');
    expect(headline?.textContent).toContain('£420.00');
    expect(headline?.textContent).toContain('left');
    expect(headline?.classList.contains('is-short')).toBe(false);
  });

  describe('the AutoFin loan (0.8.2)', () => {
    const LOAN: Bill = {
      ...RENT,
      id: 'autofin',
      name: 'AutoFin Loan',
      expectedAmount: '418.2000',
      debtId: 'd1',
      debtName: 'AutoFin Loan',
      startDate: '2026-12-24',
    };
    it('says a date skipped before the bill started in one plain chip', async () => {
      const fixture = await render({
        bills: [
          {
            ...LOAN,
            occurrences: [
              due({
                billId: 'autofin',
                dueDate: '2026-12-10',
                expectedAmount: '418.2000',
                status: 'SKIPPED',
                recorded: true,
                version: 0,
                beforeStart: true,
              }),
              due({ billId: 'autofin', dueDate: '2026-12-24', expectedAmount: '418.2000' }),
            ],
          },
        ],
        paidOpen: true,
      });

      expect(text(fixture)).toContain('Before this bill started · not counted');
      expect(text(fixture)).not.toContain('Recorded before it starts');
      expect(text(fixture)).not.toContain('not counted this month');
    });
  });

  describe('the note under a short month (#108)', () => {
    const note = (fixture: ComponentFixture<BillsPageComponent>) => root(fixture).textContent ?? '';

    it('says the plan was fine and the spending was not, when the plan itself fit', async () => {
      // Plan 2,000 of 2,200 income fits; the 400 spent past it does not.
      const fixture = await render({
        summary: {
          ...SHORT,
          income: '2200.0000',
          committed: '2400.0000',
          overPlan: '150.0000',
          notInPlan: '250.0000',
          left: '-200.0000',
        },
      });

      expect(note(fixture)).toContain("You've spent past your plan this month.");
      expect(note(fixture)).not.toContain("Income doesn't cover your bills");
    });

    it('keeps the usual note when the plan alone was short', async () => {
      const fixture = await render({
        summary: {
          ...SHORT,
          committed: '2600.0000',
          overPlan: '100.0000',
          notInPlan: '100.0000',
          left: '-400.0000',
        },
      });

      expect(note(fixture)).toContain("Income doesn't cover your bills");
      expect(note(fixture)).not.toContain("You've spent past your plan");
    });

    it('keeps the usual note from a server without the fields', async () => {
      const fixture = await render();

      expect(note(fixture)).toContain("Income doesn't cover your bills");
    });
  });

  it('shows the four terms the subtraction is made of', async () => {
    const fixture = await render();

    // So that a plan counted twice — rent as a bill *and* as an envelope — is visible. The
    // fourth term is the debt minimums no bill row already carries (debt-plan.md, decision 2).
    const terms = root(fixture).querySelector('.terms');
    expect(terms?.textContent).toContain('£2,200.00');
    expect(terms?.textContent).toContain('£2,000.00');
    expect(terms?.textContent).toContain('£380.00');
    expect(terms?.textContent).toContain('£303.00');
  });

  it('shows the part of the minimums that comes off, not the whole of them', async () => {
    const fixture = await render();

    // 303, not 645: the car payment's 342 is already one of the bill rows, and subtracting it
    // again would understate what is left by a figure nobody could tell apart from the right one.
    const terms = root(fixture).querySelector('.terms');
    expect(terms?.textContent).toContain('£303.00');
    expect(terms?.textContent).not.toContain('£645.00');
  });

  // --------------------------------------------------------------------------------- 4. owed

  it('shows what is owed as a balance, and says it is not part of the subtraction', async () => {
    const fixture = await render();

    const owed = root(fixture).querySelector('section[aria-labelledby="owed-heading"]');
    expect(owed?.textContent).toContain('£26,480.00');
    expect(owed?.textContent).toContain('£645.00');
    expect(owed?.textContent).toContain('not taken off what is left');
    // And the headline is still the subtraction, which never loses the balance.
    expect(root(fixture).querySelector('.headline-amount')?.textContent).toContain('-£180.00');
  });

  it('says the count spans every currency while the totals do not', async () => {
    const fixture = await render();

    // A household with a foreign-currency debt gets a count and a total that do not describe the
    // same debts (ADR-0022). The card says so rather than letting them look like a pair.
    const owed = root(fixture).querySelector('section[aria-labelledby="owed-heading"]');
    expect(owed?.textContent).toContain('Across 3 debts');
    expect(owed?.textContent).toContain('Count covers every currency');
    expect(owed?.textContent).toContain('GBP only');
  });

  it('says plainly that no debts means nothing comes off, rather than showing zeroes', async () => {
    const fixture = await render({
      summary: {
        ...SHORT,
        owed: '0.0000',
        debtCount: 0,
        debtMinimums: '0.0000',
        debtMinimumsNotInBills: '0.0000',
      },
    });

    const owed = root(fixture).querySelector('section[aria-labelledby="owed-heading"]');
    expect(owed?.textContent).toContain('No debts recorded');
    expect(owed?.textContent).not.toContain('£0.00');
  });

  it('shows the goals as the fifth term of what is left, from the server and not summed here', async () => {
    const fixture = await render({
      summary: { ...SHORT, goalsSetAside: '275.0000', goalsCounted: 2 },
    });

    const left = root(fixture).querySelector('section[aria-labelledby="left-heading"]');
    expect(left?.textContent).toContain('Goals');
    expect(left?.textContent).toContain('£275.00');
    // The headline is the server's own figure; nothing on the page recomputes it.
    expect(left?.textContent).toContain('-£180.00');
  });

  it('reports what is still to pay without leading with it', async () => {
    const fixture = await render();

    const secondary = root(fixture).querySelector('.secondary-figure');
    expect(secondary?.textContent).toContain('£340.00');
    // Bills count whether or not they are paid, so the headline is not the outstanding figure.
    expect(root(fixture).querySelector('.headline-amount')?.textContent).toContain('-£180.00');
  });

  it('asks the server for the subtraction rather than adding up its own blocks', async () => {
    const fixture = await render();

    // One request for the headline, for the month every other block was asked for: a page that
    // assembled the figure itself could show a headline its own blocks disagree with.
    expect(summaries.get).toHaveBeenCalledTimes(1);
    expect(summaries.get.mock.lastCall?.[0]).toBe(bills.list.mock.lastCall?.[0]);
    expect(text(fixture)).toContain('-£180.00');
  });

  // ---------------------------------------------------------------------------- 2. income

  it('says how many times a fortnightly source arrives this month', async () => {
    const fixture = await render();

    // Two or three arrivals is the month the household actually has, not a figure averaged flat.
    expect(text(fixture)).toContain('2 arrivals this month');
    expect(text(fixture)).toContain('Every other Wednesday');
    // The month's figure and what arrives each time are both shown, and are not the same number.
    expect(text(fixture)).toContain('£2,200.00');
    expect(text(fixture)).toContain('£1,100.00');
  });

  it('gives each paycheck a row of its own with Received, pre-filled with the plan', async () => {
    const fixture = await render({
      income: [{ ...SALARY, accountId: 'a1', accountName: 'Riverbank' }],
    });
    income.receive.mockReturnValue(of(paycheck('2026-08-19', { received: true })));

    const rows = Array.from(root(fixture).querySelectorAll<HTMLElement>('.paycheck'));
    expect(rows).toHaveLength(2);
    buttonNamed(rows[1], /Received/).click();
    await settle(fixture);

    const amount = root(fixture).querySelector<HTMLInputElement>('#paycheck-amount')!;
    expect(amount.value).toBe('1100');
    amount.value = '1062.40';
    amount.dispatchEvent(new Event('input'));
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('dialog')!, /Received/).click();
    await settle(fixture);

    // The tapped date and no other; what arrived, as a string; and a deposit recorded, never a tick.
    expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-19', {
      receivedAmount: '1062.40',
      recordDeposit: true,
      requireDeposit: true,
    });
  });

  describe('receiving records a deposit or links one (#115)', () => {
    const withAccount = { ...SALARY, accountId: 'a1', accountName: 'Riverbank' };

    async function openDialog(
      source: IncomeSource,
      deposits: readonly TransactionCandidate[] = [],
    ) {
      const fixture = await render({ income: [source] });
      planLinks.deposits.mockReturnValue(of(deposits));
      income.receive.mockReturnValue(of(paycheck('2026-08-19', { received: true })));
      buttonNamed(root(fixture).querySelectorAll<HTMLElement>('.paycheck')[1], /Received/).click();
      await settle(fixture);
      return fixture;
    }

    async function submit(fixture: ComponentFixture<BillsPageComponent>) {
      buttonNamed(root(fixture).querySelector('dialog')!, /Received/).click();
      await settle(fixture);
    }

    const useDeposit = async (fixture: ComponentFixture<BillsPageComponent>) => {
      root(fixture).querySelector<HTMLInputElement>('input[type=radio][value=link]')!.click();
      await settle(fixture);
    };

    it('offers Add to the account, chosen, and sends recordDeposit with requireDeposit', async () => {
      const fixture = await openDialog(withAccount);

      const record = root(fixture).querySelector<HTMLInputElement>('input[value=record]')!;
      expect(record.checked).toBe(true);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain('Add to Riverbank');
      await submit(fixture);

      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-19', {
        receivedAmount: '1100',
        recordDeposit: true,
        requireDeposit: true,
      });
    });

    const DEPOSIT: TransactionCandidate = {
      id: 'dep1',
      accountId: 'a1',
      accountName: 'Riverbank',
      date: '2026-08-19',
      amount: '1062.4000',
      currency: 'GBP',
      payeeName: 'Acme',
      daysFromDue: 0,
    };

    it('lists the deposits near the pay date and links the one chosen, by id alone', async () => {
      const fixture = await openDialog(withAccount, [DEPOSIT]);

      await useDeposit(fixture);
      expect(planLinks.deposits).toHaveBeenCalledWith(
        expect.objectContaining({ incomeSourceId: 'i1', payDate: '2026-08-19' }),
        'a1',
      );
      expect(root(fixture).querySelector('#paycheck-amount')).toBeNull();
      const select = root(fixture).querySelector<HTMLSelectElement>('#paycheck-deposit')!;
      expect(select.textContent).toContain('Acme');
      select.value = 'dep1';
      select.dispatchEvent(new Event('change'));
      await settle(fixture);
      await submit(fixture);

      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-19', {
        transactionId: 'dep1',
        requireDeposit: true,
      });
    });

    it('reads the deposits as it opens and links the suggested one with one confirm', async () => {
      const fixture = await openDialog(withAccount, [
        { ...DEPOSIT, id: 'dep0', date: '2026-08-18', daysFromDue: -1 },
        { ...DEPOSIT, suggestedBy: 'RULE_MATCH' },
      ]);

      expect(planLinks.deposits).toHaveBeenCalledTimes(1);
      expect(root(fixture).querySelector<HTMLInputElement>('input[value=link]')!.checked).toBe(
        true,
      );
      expect(root(fixture).querySelector<HTMLSelectElement>('#paycheck-deposit')!.value).toBe(
        'dep1',
      );
      expect(text(fixture)).toContain('Suggested: you linked this payee before');
      await submit(fixture);

      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-19', {
        transactionId: 'dep1',
        requireDeposit: true,
      });
    });

    it('drops a deposit list that answers after the dialog moved to another paycheck', async () => {
      const fixture = await render({ income: [withAccount] });
      const first = new Subject<TransactionCandidate[]>();
      planLinks.deposits.mockReturnValueOnce(first).mockReturnValue(of([]));
      const paychecks = () => root(fixture).querySelectorAll<HTMLElement>('.paycheck');

      buttonNamed(paychecks()[0], /Received/).click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('dialog')!, /Cancel/).click();
      await settle(fixture);
      buttonNamed(paychecks()[1], /Received/).click();
      await settle(fixture);
      // The first paycheck's list, with its suggested deposit, lands now.
      first.next([{ ...DEPOSIT, suggestedBy: 'RULE_MATCH' }]);
      first.complete();
      await settle(fixture);

      expect(root(fixture).querySelector<HTMLInputElement>('input[value=record]')!.checked).toBe(
        true,
      );
      expect(root(fixture).querySelector('#paycheck-deposit')).toBeNull();
    });

    it('says when no deposit is near, and sends nothing without one chosen', async () => {
      const fixture = await openDialog(withAccount);

      await useDeposit(fixture);
      expect(text(fixture)).toContain('No unlinked deposit near this date');
      await submit(fixture);

      expect(income.receive).not.toHaveBeenCalled();
    });

    it('offers only a deposit already recorded when the source has no account', async () => {
      const fixture = await openDialog(SALARY);

      expect(root(fixture).querySelector('input[value=record]')).toBeNull();
      expect(root(fixture).querySelector('dialog')?.textContent).toContain(
        'This income has no account',
      );
      expect(planLinks.deposits).toHaveBeenCalled();
    });

    it('says plainly when the server refuses a bare receipt', async () => {
      const fixture = await openDialog(withAccount);
      income.receive.mockReturnValue(throwError(() => apiError(422, 'paycheck-needs-deposit')));

      await submit(fixture);

      expect(root(fixture).querySelector('dialog')?.textContent).toContain('needs a deposit');
    });

    it('notes where a recorded deposit went, and nothing for a plain receipt', async () => {
      const fixture = await render({
        income: [
          {
            ...withAccount,
            paychecks: [
              paycheck('2026-08-05', { received: true, recordedTransaction: true }),
              paycheck('2026-08-19', { received: true }),
            ],
          },
        ],
      });

      const rows = Array.from(root(fixture).querySelectorAll<HTMLElement>('.paycheck'));
      expect(rows[0].textContent).toContain('In Riverbank');
      expect(rows[1].textContent).not.toContain('In Riverbank');
    });
  });

  it('tags a paycheck received with no deposit, and no other (#116)', async () => {
    const fixture = await render({
      income: [
        {
          ...SALARY,
          paychecks: [
            paycheck('2026-08-05', { received: true, receivedWithoutDeposit: true }),
            paycheck('2026-08-19', { received: true, transactionId: 't1' }),
          ],
        },
      ],
    });

    const rows = Array.from(root(fixture).querySelectorAll<HTMLElement>('.paycheck'));
    expect(rows[0].textContent).toContain('No deposit');
    expect(rows[1].textContent).not.toContain('No deposit');
  });

  it('shows what arrived beside the plan, with Undo', async () => {
    const received = {
      ...SALARY,
      paychecks: [
        paycheck('2026-08-05', { received: true, receivedAmount: '1062.4000' }),
        paycheck('2026-08-19'),
      ],
    };
    const fixture = await render({ income: [received] });
    income.undo.mockReturnValue(of(undefined));

    const first = root(fixture).querySelector<HTMLElement>('.paycheck')!;
    expect(first.textContent).toContain('£1,062.40');
    expect(first.textContent).toContain('£1,100.00');
    buttonNamed(first, /Undo/).click();
    await settle(fixture);

    expect(income.undo).toHaveBeenCalledWith('i1', '2026-08-05');
  });

  describe("one paycheck's own figures (0.9.2)", () => {
    // Aug 5 plans its own £1,180 while the source's usual amount is £1,100: what a dated change
    // of pay leaves (ADR-0044).
    const ownPlan = (overrides: Partial<Paycheck> = {}): IncomeSource => ({
      ...SALARY,
      accountId: 'a1',
      accountName: 'Riverbank',
      paychecks: [
        paycheck('2026-08-05', { plannedAmount: '1180.0000', ...overrides }),
        paycheck('2026-08-19'),
      ],
    });
    const firstMore = (fixture: ComponentFixture<BillsPageComponent>) =>
      root(fixture).querySelector<HTMLElement>('.paycheck details.row-more')!;

    it("says that date's planned amount, and changes it opened on that figure", async () => {
      const fixture = await render({ income: [ownPlan()] });
      income.update.mockReturnValue(of({ ...SALARY, version: 2 }));

      const more = firstMore(fixture);
      expect(more.textContent).toContain('Planned £1,180.00');
      // The source's own amount is still there, and Edit says it is the whole source.
      expect(more.textContent?.replace(/\s+/g, ' ')).toContain('Each time £1,100.00');
      expect(buttonNamedOrNull(more, /Edit the whole schedule/)).not.toBeNull();
      expect(buttonNamedOrNull(more, /Change the amount received/)).toBeNull();
      buttonNamed(more, /Change the planned amount/).click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Any later pay change is replaced. No money moves.');
      const amount = dialog.querySelector<HTMLInputElement>('#paycheck-plan-amount')!;
      // The date's figure, not the source's £1,100 (the 0.9.0 regression).
      expect(amount.value).toBe('1180');
      amount.value = '1200.50';
      amount.dispatchEvent(new Event('input'));
      await settle(fixture);
      buttonNamed(dialog, /Save/).click();
      await settle(fixture);

      // No payKind: the amount alone, so the server's guard keeps later hourly pay from being
      // turned fixed (income-pay-kind-required).
      expect(income.update).toHaveBeenCalledWith('i1', {
        version: 1,
        amount: '1200.50',
        effectiveFrom: '2026-08-05',
      });
      expect(text(fixture)).toContain('Planned amount saved.');
    });

    it('sends nothing for an unchanged planned amount', async () => {
      const fixture = await render({ income: [ownPlan()] });

      buttonNamed(firstMore(fixture), /Change the planned amount/).click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      const amount = dialog.querySelector<HTMLInputElement>('#paycheck-plan-amount')!;
      amount.value = '1180.00';
      amount.dispatchEvent(new Event('input'));
      await settle(fixture);
      buttonNamed(dialog, /Save/).click();
      await settle(fixture);

      expect(income.update).not.toHaveBeenCalled();
      expect(root(fixture).querySelector('dialog')).toBeNull();
    });

    it('changes what arrived on a received paycheck, opened on what was recorded', async () => {
      const fixture = await render({
        income: [
          ownPlan({
            received: true,
            receivedAmount: '1179.9800',
            transactionId: 't1',
            recordedTransaction: true,
          }),
        ],
      });
      income.receive.mockReturnValue(of(paycheck('2026-08-05', { received: true })));

      const more = firstMore(fixture);
      expect(more.textContent).toContain('Planned £1,180.00');
      expect(more.textContent).toContain('Received £1,179.98');
      expect(buttonNamedOrNull(more, /Change the planned amount/)).toBeNull();
      buttonNamed(more, /Change the amount received/).click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      const amount = dialog.querySelector<HTMLInputElement>('#paycheck-amount')!;
      expect(amount.value).toBe('1179.98');
      expect(dialog.textContent).toContain('Prefilled with what you recorded.');
      // Its deposit is the one this receipt recorded: no other is offered beside it.
      expect(dialog.querySelector('input[type=radio][value=link]')).toBeNull();
      expect(dialog.textContent).toContain('The deposit stays in its account.');
      amount.value = '1181.50';
      amount.dispatchEvent(new Event('input'));
      await settle(fixture);
      buttonNamed(dialog, /Received/).click();
      await settle(fixture);

      // The amount alone: the server amends the deposit in its own account. recordDeposit would
      // re-record it in the source's current one (IncomeDepositIT asserts both balances).
      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-05', {
        receivedAmount: '1181.50',
        requireDeposit: true,
      });
    });

    async function changeReceived(source: IncomeSource, typed: string) {
      const fixture = await render({ income: [source] });
      income.receive.mockReturnValue(of(paycheck('2026-08-05', { received: true })));
      buttonNamed(firstMore(fixture), /Change the amount received/).click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      const amount = dialog.querySelector<HTMLInputElement>('#paycheck-amount')!;
      amount.value = typed;
      amount.dispatchEvent(new Event('input'));
      await settle(fixture);
      return { fixture, dialog };
    }

    it('keeps a recorded deposit when the source has no account now', async () => {
      const { fixture, dialog } = await changeReceived(
        {
          ...ownPlan({
            received: true,
            receivedAmount: '1179.9800',
            transactionId: 't1',
            recordedTransaction: true,
          }),
          accountId: null,
          accountName: null,
        },
        '1181.50',
      );

      buttonNamed(dialog, /Received/).click();
      await settle(fixture);

      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-05', {
        receivedAmount: '1181.50',
        requireDeposit: true,
      });
    });

    it('sends a linked deposit back with the amount, so the link stays', async () => {
      const { fixture, dialog } = await changeReceived(
        ownPlan({ received: true, receivedAmount: '1179.9800', transactionId: 't9' }),
        '1181.50',
      );
      expect(dialog.textContent).toContain("The linked transaction isn't changed.");

      buttonNamed(dialog, /Received/).click();
      await settle(fixture);

      // Without the transaction the server would read no deposit and refuse it (422).
      expect(income.receive).toHaveBeenCalledWith('i1', '2026-08-05', {
        receivedAmount: '1181.50',
        transactionId: 't9',
        requireDeposit: true,
      });
    });

    it('says plainly when a planned amount would replace later hourly pay', async () => {
      const fixture = await render({ income: [ownPlan()] });
      income.update.mockReturnValue(throwError(() => apiError(409, 'income-pay-kind-required')));

      buttonNamed(firstMore(fixture), /Change the planned amount/).click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      const amount = dialog.querySelector<HTMLInputElement>('#paycheck-plan-amount')!;
      amount.value = '1200';
      amount.dispatchEvent(new Event('input'));
      await settle(fixture);
      buttonNamed(dialog, /Save/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')?.textContent).toContain(
        "That pay is hourly, so a single amount can't replace it.",
      );
      expect(text(fixture)).not.toContain('Planned amount saved.');
    });

    it("gives a viewer's paycheck More neither change", async () => {
      const fixture = await render({
        role: 'VIEWER',
        income: [
          {
            ...ownPlan({ received: true, receivedAmount: '1179.9800', recordedTransaction: true }),
          },
        ],
      });

      for (const more of Array.from(
        root(fixture).querySelectorAll<HTMLElement>('.paycheck details.row-more'),
      )) {
        expect(buttonNamedOrNull(more, /Change the amount received/)).toBeNull();
        expect(buttonNamedOrNull(more, /Change the planned amount/)).toBeNull();
      }
      expect(firstMore(fixture).textContent).toContain('Received £1,179.98');
    });
  });

  it('shows hourly pay as its rate, its hours and the range a paycheck falls in', async () => {
    const hourly: IncomeSource = {
      ...SALARY,
      payKind: 'HOURLY',
      amount: '740.0000',
      maxAmount: '1480.0000',
      hourlyRate: '18.5000',
      minHours: '20.00',
      maxHours: '40.00',
    };
    const fixture = await render({ income: [hourly] });

    expect(text(fixture)).toContain('£18.50 an hour · 20–40 hours a week');
    expect(text(fixture)).toContain('£740.00 to £1,480.00');
  });

  it('asks for the last day when retiring a source, and sends it', async () => {
    const fixture = await render();
    income.update.mockReturnValue(of({ ...SALARY, active: false }));
    const section = root(fixture).querySelector<HTMLElement>('[aria-labelledby="income-heading"]')!;

    buttonNamed(section, /Retire/).click();
    await settle(fixture);
    const date = root(fixture).querySelector<HTMLInputElement>('#retire-end-date')!;
    date.value = '2026-08-10';
    date.dispatchEvent(new Event('input'));
    await settle(fixture);
    buttonNamed(root(fixture).querySelector('dialog')!, /Retire/).click();
    await settle(fixture);

    expect(income.update).toHaveBeenCalledWith('i1', {
      version: 1,
      active: false,
      endDate: '2026-08-10',
    });
  });

  it('explains what an income source is when there are none', async () => {
    const fixture = await render({ income: [] });

    expect(text(fixture)).toContain('Money arriving on a schedule');
    expect(buttonNamedOrNull(root(fixture), /Add your first income source/)).not.toBeNull();
  });

  // ----------------------------------------------------------------------------- 3. bills

  describe('a bill end date (#85)', () => {
    it('says when a bill ends, and keeps it listed while it still falls due', async () => {
      const fixture = await render({ bills: [{ ...RENT, endDate: '2027-06-30', ended: false }] });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(text).toContain('Ends ');
      expect(text).not.toContain('Ended bills');
      expect(occurrenceRows(fixture)).toHaveLength(1);
    });

    it('lists an ended bill with nothing this month under Ended bills, with Edit', async () => {
      const fixture = await render({
        bills: [RENT, { ...CLEANER, endDate: '2026-07-31', ended: true, occurrences: [] }],
      });
      const page = fixture.nativeElement as HTMLElement;

      expect(page.textContent).toContain('Ended bills');
      const ended = page.querySelector('#bill-b2') as HTMLElement;
      expect(ended.textContent).toContain('Ended ');
      expect(buttonNamedOrNull(ended, /Edit/)).not.toBeNull();
      // Not retiring: nothing offers to restore it.
      expect(buttonNamedOrNull(ended, /Restore/)).toBeNull();
      // Rent is still the one bill with something this month.
      expect(occurrenceRows(fixture)).toHaveLength(1);
    });

    it('keeps an ended bill in the list for a month it still fell due in, marked', async () => {
      const fixture = await render({
        bills: [
          {
            ...RENT,
            endDate: '2026-08-10',
            ended: true,
            occurrences: [due({ dueDate: '2026-08-15', recorded: true, afterEnd: true })],
          },
        ],
      });
      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

      expect(text).not.toContain('Ended bills');
      expect(text).toContain('Recorded after it ends on');
    });
  });

  it('gives a weekly bill one row per date, each markable on its own', async () => {
    const fixture = await render({
      bills: [{ ...CLEANER, ...REMEMBERED }],
      accounts: [CURRENT],
    });

    const rows = occurrenceRows(fixture);
    expect(rows).toHaveLength(4);
    // Each row carries its own one-tap action, keyed on its own date.
    for (const row of rows) {
      expect(buttonNamedOrNull(row, /Mark paid/)).not.toBeNull();
    }

    bills.record.mockReturnValue(of(due({ billId: 'b2', status: 'PAID' })));
    buttonNamed(rows[2], /Mark paid/).click();
    await settle(fixture);

    // The third Friday, and no other: a month is how occurrences are listed, a date is what one is.
    expect(bills.record).toHaveBeenCalledTimes(1);
    expect(bills.record).toHaveBeenCalledWith('b2', '2026-08-21', {
      status: 'PAID',
      today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      paidFromAccountId: 'a1',
      requireTransaction: true,
    });
  });

  it('marks a bill paid for what was budgeted, with nothing else to fill in', async () => {
    const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
    bills.record.mockReturnValue(of(due({ status: 'PAID' })));
    // The morning of the 1st in the viewer's calendar, read at the tap.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 8, 1, 7, 30));

    try {
      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
    } finally {
      vi.useRealTimers();
    }

    // No amount and no paid date: "I paid it" means what was budgeted, today — the device's today,
    // which the server cannot know. One tap is the whole point of the action.
    expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', {
      status: 'PAID',
      today: '2026-09-01',
      paidFromAccountId: 'a1',
      requireTransaction: true,
    });
  });

  it('pays from the bill’s own account, and says which on the row', async () => {
    const fixture = await render({
      bills: [{ ...RENT, paidFromAccountId: 'citi', paidFromAccountName: 'CITI' }],
      accounts: [{ ...CURRENT, id: 'citi', name: 'CITI' }],
    });
    bills.record.mockReturnValue(of(due({ status: 'PAID' })));

    expect(text(fixture)).toContain('Paid from CITI');
    buttonNamed(root(fixture), /Mark paid/).click();
    await settle(fixture);

    expect(bills.record).toHaveBeenCalledWith(
      'b1',
      '2026-08-15',
      expect.objectContaining({
        status: 'PAID',
        paidFromAccountId: 'citi',
        requireTransaction: true,
      }),
    );
  });

  it('asks for another account when the bill’s own is archived, rather than using it', async () => {
    const fixture = await render({
      bills: [
        {
          ...RENT,
          paidFromAccountId: 'citi',
          paidFromAccountName: 'CITI',
          paidFromAccountArchived: true,
        },
      ],
    });

    expect(text(fixture)).toContain('Paid from CITI · archived');
    buttonNamed(root(fixture), /Mark paid/).click();
    await settle(fixture);

    expect(bills.record).not.toHaveBeenCalled();
    expect(root(fixture).querySelector('dialog')).not.toBeNull();
  });

  describe('Mark paid always records or links (#115)', () => {
    it('asks where it was paid from when nothing is remembered, and records from that account', async () => {
      const fixture = await render({ accounts: [CURRENT] });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      expect(bills.record).not.toHaveBeenCalled();
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Mark Rent paid');
      expect(dialog.textContent).toContain('Use a transaction already recorded');
      // One account: it is chosen, but the person still presses the button.
      await chooseAccount(fixture, 'a1');
      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', {
        status: 'PAID',
        today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
        paidFromAccountId: 'a1',
        requireTransaction: true,
      });
      expect(text(fixture)).toContain('Marked paid');
    });

    it('opens with the last-used account chosen when the bill names none, and never records silently', async () => {
      const fixture = await render({
        accounts: [CURRENT, { ...CURRENT, id: 'a2', name: 'Savings' }],
      });
      TestBed.inject(LastAccountService).remember('bill-payment', 'a2');
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      expect(bills.record).not.toHaveBeenCalled();
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.querySelector<HTMLSelectElement>('#mark-paid-account')!.value).toBe('a2');
      // One more tap confirms it.
      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ paidFromAccountId: 'a2' }),
      );
    });

    it('says to add an account when there is none, and never offers a bare tick', async () => {
      const fixture = await render();

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Add an account to record this payment');
      expect(dialog.querySelector('a[href="/accounts"]')).not.toBeNull();
      expect(buttonNamedOrNull(dialog, /Record it/)).toBeNull();
      expect(bills.record).not.toHaveBeenCalled();
    });

    it('goes to the transactions already recorded from the same choice', async () => {
      const fixture = await render({ accounts: [CURRENT] });
      planLinks.billTransactions.mockReturnValue(
        of({ currency: 'GBP', transactions: [], truncated: false }),
      );

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      buttonNamed(
        root(fixture).querySelector('dialog')!,
        /Use a transaction already recorded/,
      ).click();
      await settle(fixture);

      expect(planLinks.billTransactions).toHaveBeenCalledWith('b1', '2026-08-15', undefined);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain('No unlinked spending');
    });

    it('lets a remembered account be changed, from the row', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });

      buttonNamed(root(fixture), /Paid from another account/).click();
      await settle(fixture);

      const select = root(fixture).querySelector<HTMLSelectElement>('#mark-paid-account')!;
      expect(select.value).toBe('a1');
    });

    it('says what a refusal means in plain words', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
      bills.record.mockReturnValue(throwError(() => apiError(422, 'bill-paid-needs-transaction')));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('needs a payment');
    });
  });

  describe('Mark paid offers a transaction already recorded (#115)', () => {
    const LANDLORD: TransactionCandidate = {
      id: 'tx9',
      accountId: 'a1',
      accountName: 'Current',
      date: '2026-08-14',
      amount: '-1200.0000',
      currency: 'GBP',
      payeeName: 'Landlord Ltd',
      daysFromDue: -1,
      suggestedBy: 'RULE_MATCH',
    };
    const rows = (...transactions: TransactionCandidate[]) =>
      of({ currency: 'GBP', transactions, truncated: false });
    const recordedChoice = (dialog: HTMLElement) =>
      Array.from(dialog.querySelectorAll<HTMLLabelElement>('label')).find((label) =>
        label.textContent?.includes('already recorded'),
      );

    async function tap(fixture: ComponentFixture<BillsPageComponent>): Promise<HTMLElement> {
      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      return root(fixture).querySelector('dialog')!;
    }

    it('asks instead of recording when one is suggested, chosen, and links it on confirm', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
      planLinks.billTransactions.mockReturnValue(
        rows({ ...LANDLORD, id: 'tx8', suggestedBy: null }, LANDLORD),
      );
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      const dialog = await tap(fixture);
      // Read for the due date across every account, before anything is recorded.
      expect(planLinks.billTransactions).toHaveBeenCalledWith('b1', '2026-08-15');
      expect(bills.record).not.toHaveBeenCalled();
      const choice = recordedChoice(dialog)!;
      expect(choice.textContent).toContain(
        '£1,200.00 to Landlord Ltd on 14 Aug 2026, already recorded',
      );
      expect(choice.querySelector('input')!.checked).toBe(true);
      expect(dialog.querySelector('#mark-paid-account')).toBeNull();
      buttonNamed(dialog, /Mark bill paid/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledTimes(1);
      expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', {
        status: 'PAID',
        today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
        transactionId: 'tx9',
        requireTransaction: true,
      });
      expect(text(fixture)).toContain('Linked. The bill is marked paid.');
    });

    it('records a new one from Paid from when the person says so', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
      planLinks.billTransactions.mockReturnValue(rows(LANDLORD));
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      const dialog = await tap(fixture);
      const fresh = Array.from(dialog.querySelectorAll<HTMLLabelElement>('label')).find((label) =>
        label.textContent?.includes('Record a new one'),
      )!;
      fresh.querySelector('input')!.click();
      await settle(fixture);
      expect(dialog.querySelector<HTMLSelectElement>('#mark-paid-account')!.value).toBe('a1');
      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ paidFromAccountId: 'a1', requireTransaction: true }),
      );
      expect(bills.record.mock.calls[0][2]).not.toHaveProperty('transactionId');
    });

    it('still records with one tap when nothing is suggested, or the read fails', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
      planLinks.billTransactions.mockReturnValue(rows({ ...LANDLORD, suggestedBy: undefined }));
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')).toBeNull();
      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ paidFromAccountId: 'a1' }),
      );

      bills.record.mockClear();
      planLinks.billTransactions.mockReturnValue(
        throwError(() => apiError(404, 'request-rejected')),
      );
      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')).toBeNull();
      expect(bills.record).toHaveBeenCalledTimes(1);
    });

    it('offers it in "How was it paid?" too, and works with no account at all', async () => {
      const fixture = await render();
      planLinks.billTransactions.mockReturnValue(rows(LANDLORD));
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      const dialog = await tap(fixture);
      expect(recordedChoice(dialog)!.querySelector('input')!.checked).toBe(true);
      expect(dialog.textContent).not.toContain('Add an account to record this payment');
      buttonNamed(dialog, /Mark bill paid/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ transactionId: 'tx9' }),
      );
    });

    it("shows only the bank's offer when the bank's row is the same transaction", async () => {
      const fixture = await render({
        bills: [{ ...RENT, ...REMEMBERED }],
        accounts: [CURRENT],
        bankRows: [
          {
            token: 'tok1',
            transactionId: 'tx9',
            date: '2026-08-14',
            amount: '-1200.0000',
            currency: 'GBP',
            payeeName: 'Landlord Ltd',
            note: null,
          },
        ],
      });
      planLinks.billTransactions.mockReturnValue(rows(LANDLORD));
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      const dialog = await tap(fixture);
      await new Promise((resolve) => setTimeout(resolve, 0));
      await settle(fixture);
      expect(recordedChoice(dialog)).toBeUndefined();
      expect(dialog.textContent).toContain("Use the bank's row");
      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);
      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ bankMatchToken: 'tok1' }),
      );
    });

    it("says the loan already had the bank's row when the server logged none (0.8.2)", async () => {
      const fixture = await render({
        bills: [{ ...RENT, ...REMEMBERED }],
        accounts: [CURRENT],
        bankRows: [
          {
            token: 'tok1',
            transactionId: 'tx9',
            date: '2026-08-14',
            amount: '-1200.0000',
            currency: 'GBP',
            payeeName: 'Landlord Ltd',
            note: null,
          },
        ],
      });
      planLinks.billTransactions.mockReturnValue(rows(LANDLORD));
      bills.record.mockReturnValue(
        of(
          due({
            status: 'PAID',
            debtPaymentRecorded: false,
            debtPaymentSkipped: 'ALREADY_LOGGED',
          }),
        ),
      );

      const dialog = await tap(fixture);
      await new Promise((resolve) => setTimeout(resolve, 0));
      await settle(fixture);
      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('the loan already has this payment');
    });

    it("keeps its own offer beside the bank's when the bank's row is another transaction", async () => {
      const fixture = await render({
        bills: [{ ...RENT, ...REMEMBERED }],
        accounts: [CURRENT],
        bankRows: [
          {
            token: 'tok2',
            transactionId: 'tx-other',
            date: '2026-08-14',
            amount: '-1200.0000',
            currency: 'GBP',
            payeeName: null,
            note: null,
          },
        ],
      });
      planLinks.billTransactions.mockReturnValue(rows(LANDLORD));

      const dialog = await tap(fixture);
      await new Promise((resolve) => setTimeout(resolve, 0));
      await settle(fixture);
      expect(recordedChoice(dialog)!.querySelector('input')!.checked).toBe(true);
      // Chosen, so the bank's row waits behind "Record a new one".
      expect(dialog.textContent).not.toContain("Use the bank's row");
    });
  });

  describe('Mark paid reads what was recorded on every way in (#115 review)', () => {
    const SUGGESTED: TransactionCandidate = {
      id: 'tx9',
      accountId: 'a1',
      accountName: 'Current',
      date: '2026-08-14',
      amount: '-1200.0000',
      currency: 'GBP',
      payeeName: 'Landlord Ltd',
      daysFromDue: -1,
      suggestedBy: 'NAME_MATCH',
    };
    const answer = (extra: Partial<RecordedCandidates> = {}): RecordedCandidates => ({
      currency: 'GBP',
      transactions: [SUGGESTED],
      truncated: false,
      ...extra,
    });
    /** "Already recorded?" in Mark paid, with the suggested row. */
    const offered = (fixture: ComponentFixture<BillsPageComponent>) =>
      Array.from(root(fixture).querySelectorAll('dialog legend')).some((legend) =>
        legend.textContent?.includes('Already recorded?'),
      );
    const debtBox = (fixture: ComponentFixture<BillsPageComponent>) =>
      root(fixture).querySelector<HTMLInputElement>('#mark-paid-record-debt');

    it('offers it from "Paid from another account…" too', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
      planLinks.billTransactions.mockReturnValue(of(answer()));

      buttonNamed(root(fixture), /Paid from another account/).click();
      await settle(fixture);

      expect(planLinks.billTransactions).toHaveBeenCalledWith('b1', '2026-08-15');
      expect(offered(fixture)).toBe(true);
      // With the recorded row chosen there is no list to pick from, and the words say so.
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Pick the money out that paid Rent');
      expect(dialog.textContent).not.toContain('Pick where it came from');
      dialog.querySelectorAll<HTMLInputElement>('.row-offer input[type=radio]')[1].click();
      await settle(fixture);
      expect(dialog.textContent).toContain('Pick where it came from');
    });

    it('asks for the recorded rows and the bank rows at once on the one-tap path', async () => {
      const fixture = await render({
        bills: [{ ...RENT, ...REMEMBERED }],
        accounts: [CURRENT],
        bankRows: [],
      });
      const recorded = new Subject<RecordedCandidates>();
      planLinks.billTransactions.mockReturnValue(recorded);
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      // The bank was asked while the recorded rows were still on their way.
      expect(bankCandidates).toHaveBeenCalledTimes(1);
      expect(bills.record).not.toHaveBeenCalled();

      recorded.next(answer({ transactions: [{ ...SUGGESTED, suggestedBy: null }] }));
      recorded.complete();
      await settle(fixture);
      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ paidFromAccountId: 'a1' }),
      );
    });

    it("asks the debt question as the server's answer says, on the link path", async () => {
      const fixture = await render({
        bills: [{ ...RENT, debtId: 'd1', debtName: 'Car loan' }],
        accounts: [CURRENT],
      });
      planLinks.billTransactions.mockReturnValue(
        of(
          answer({
            debtPrompt: true,
            existingPayment: { amount: '300.0000', date: '2026-08-10' },
          }),
        ),
      );
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('£300.00 is already logged for this debt');
      expect(debtBox(fixture)!.checked).toBe(false);
      debtBox(fixture)!.click();
      await settle(fixture);
      buttonNamed(dialog, /Mark bill paid/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ transactionId: 'tx9', recordDebtPayment: true }),
      );
    });

    it('leaves the debt box out of the link when the server says not to ask', async () => {
      const fixture = await render({
        bills: [{ ...RENT, debtId: 'd1', debtName: 'Car loan' }],
        accounts: [CURRENT],
      });
      planLinks.billTransactions.mockReturnValue(of(answer({ debtPrompt: false })));
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      expect(debtBox(fixture)).toBeNull();
      buttonNamed(root(fixture).querySelector('dialog')!, /Mark bill paid/).click();
      await settle(fixture);

      expect(bills.record.mock.calls[0][2]).not.toHaveProperty('recordDebtPayment');
      expect(bills.record.mock.calls[0][2]).toMatchObject({ transactionId: 'tx9' });
    });

    it('turns the debt box off on "Record a new one" while no account is chosen', async () => {
      const SAVINGS: Account = { ...CURRENT, id: 'a2', name: 'Savings', lastFour: '0042' };
      const fixture = await render({
        bills: [{ ...RENT, debtId: 'd1', debtName: 'Car loan' }],
        accounts: [CURRENT, SAVINGS],
      });
      planLinks.billTransactions.mockReturnValue(of(answer({ debtPrompt: true })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      expect(debtBox(fixture)!.checked).toBe(true);
      expect(debtBox(fixture)!.disabled).toBe(false);

      root(fixture)
        .querySelectorAll<HTMLInputElement>('input[name="mark-paid-recorded"]')[1]
        .click();
      await settle(fixture);

      expect(debtBox(fixture)!.checked).toBe(false);
      expect(debtBox(fixture)!.disabled).toBe(true);
    });

    it('drops an answer that lands after another dialog opened', async () => {
      const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
      const recorded = new Subject<RecordedCandidates>();
      planLinks.billTransactions.mockReturnValue(recorded);

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelectorAll<HTMLElement>('.paycheck')[0], /Received/).click();
      await settle(fixture);
      recorded.next(answer());
      recorded.complete();
      await settle(fixture);

      expect(offered(fixture)).toBe(false);
      expect(root(fixture).querySelectorAll('dialog')).toHaveLength(1);
      expect(bills.record).not.toHaveBeenCalled();
    });

    it('ignores a second Mark paid while the first is still reading', async () => {
      const fixture = await render({
        bills: [
          { ...RENT, ...REMEMBERED },
          { ...CLEANER, ...REMEMBERED },
        ],
        accounts: [CURRENT],
      });
      const recorded = new Subject<RecordedCandidates>();
      planLinks.billTransactions.mockReturnValue(recorded);

      const taps = Array.from(root(fixture).querySelectorAll('button')).filter((button) =>
        /^\s*Mark paid\b/.test(button.textContent ?? ''),
      );
      taps[0].click();
      await settle(fixture);
      taps[taps.length - 1].click();
      await settle(fixture);
      expect(planLinks.billTransactions).toHaveBeenCalledTimes(1);

      recorded.next(answer());
      recorded.complete();
      await settle(fixture);
      // Still to pay is by date across bills, so the first tap was Cleaner's 7 August.
      expect(root(fixture).querySelector('dialog')?.textContent).toContain('Mark Cleaner paid');
    });
  });

  describe('Mark paid also records the debt payment (#127)', () => {
    const DEBT_BILL = { ...RENT, debtId: 'd1', debtName: 'Car loan' };
    const checkbox = (fixture: ComponentFixture<BillsPageComponent>): HTMLInputElement | null =>
      root(fixture).querySelector<HTMLInputElement>('dialog input[type=checkbox]');

    it('shows the box ticked for a debt bill, with its hint, and sends the flag', async () => {
      const fixture = await render({ bills: [DEBT_BILL], accounts: [CURRENT] });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Also record this against Car loan');
      expect(dialog.textContent).toContain('Logs the payment on Car loan');
      expect(checkbox(fixture)!.checked).toBe(true);

      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', {
        status: 'PAID',
        today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
        paidFromAccountId: 'a1',
        requireTransaction: true,
        recordDebtPayment: true,
      });
    });

    it('says the debt payment was recorded when the server recorded it, not only "Marked paid"', async () => {
      const fixture = await render({ bills: [DEBT_BILL], accounts: [CURRENT] });
      bills.record.mockReturnValue(of(due({ status: 'PAID', debtPaymentRecorded: true })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('dialog')!, /Record it/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('debt payment is recorded');
    });

    it('starts unticked, saying so, when a payment is already logged (#113)', async () => {
      const fixture = await render({
        bills: [{ ...DEBT_BILL, existingPayment: { amount: '445.0000', date: '2026-08-04' } }],
        accounts: [CURRENT],
      });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('£445.00 is already logged for this debt on');
      expect(checkbox(fixture)!.checked).toBe(false);

      buttonNamed(dialog, /Record it/).click();
      await settle(fixture);

      expect(bills.record.mock.calls[0][2]).not.toHaveProperty('recordDebtPayment');
    });

    it('asks even with a remembered account, rather than deciding on one tap', async () => {
      const fixture = await render({
        bills: [{ ...DEBT_BILL, ...REMEMBERED }],
        accounts: [CURRENT],
      });

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      expect(bills.record).not.toHaveBeenCalled();
      expect(checkbox(fixture)!.checked).toBe(true);
    });

    it('sends nothing about the debt when unticked', async () => {
      const fixture = await render({ bills: [DEBT_BILL], accounts: [CURRENT] });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      checkbox(fixture)!.click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('dialog')!, /Record it/).click();
      await settle(fixture);

      expect(bills.record.mock.calls[0][2].recordDebtPayment).toBeUndefined();
    });

    it('disables and unticks the box until an account is chosen', async () => {
      const fixture = await render({
        bills: [DEBT_BILL],
        accounts: [CURRENT, { ...CURRENT, id: 'a2', name: 'Savings' }],
      });

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);
      expect(checkbox(fixture)!.disabled).toBe(true);
      expect(checkbox(fixture)!.checked).toBe(false);

      await chooseAccount(fixture, 'a2');
      expect(checkbox(fixture)!.disabled).toBe(false);
      expect(checkbox(fixture)!.checked).toBe(true);
    });

    it('shows no box for a bill with no debt', async () => {
      const fixture = await render({ accounts: [CURRENT] });

      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      expect(checkbox(fixture)).toBeNull();
      expect(text(fixture)).not.toContain('Also record this against');
    });

    it('offers the box on the "Paid a different amount" sheet and sends the flag', async () => {
      const fixture = await render({ bills: [DEBT_BILL], accounts: [CURRENT] });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Paid a different amount/).click();
      await settle(fixture);
      expect(checkbox(fixture)!.disabled).toBe(true);
      await chooseAccount(fixture, 'a1');
      expect(checkbox(fixture)!.checked).toBe(true);
      buttonNamed(root(fixture).querySelector('dialog')!, /Record it/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ paidFromAccountId: 'a1', recordDebtPayment: true }),
      );
    });
  });

  describe('Paid, no transaction (#115)', () => {
    const NO_TRANSACTION = {
      ...RENT,
      occurrences: [
        due({
          status: 'PAID',
          actualAmount: '1200.0000',
          paidDate: '2026-08-14',
          recorded: true,
          version: 0,
          paidWithoutTransaction: true,
        }),
      ],
    };

    it('says so, and links a transaction through the attach, which fills the occurrence', async () => {
      const fixture = await render({ bills: [NO_TRANSACTION], paidOpen: true });
      expect(text(fixture)).toContain('Paid, no transaction');
      planLinks.billTransactions.mockReturnValue(
        of({
          currency: 'GBP',
          transactions: [
            {
              id: 'tx1',
              accountId: 'a1',
              accountName: 'Current',
              date: '2026-08-14',
              amount: '-1200.0000',
              currency: 'GBP',
              payeeName: 'Landlord Ltd',
              daysFromDue: -1,
            },
          ],
          truncated: false,
        }),
      );
      planLinks.attach.mockReturnValue(of({ debtPaymentRecorded: false }));

      buttonNamed(root(fixture), /Link a transaction/).click();
      await settle(fixture);
      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      expect(planLinks.attach).toHaveBeenCalledWith('tx1', { billId: 'b1', dueDate: '2026-08-15' });
      expect(bills.record).not.toHaveBeenCalled();
    });

    async function openFill(found: Record<string, unknown>) {
      const fixture = await render({
        bills: [{ ...NO_TRANSACTION, debtId: 'd1', debtName: 'Car loan' }],
        paidOpen: true,
      });
      planLinks.billTransactions.mockReturnValue(
        of({ currency: 'GBP', transactions: [], truncated: false, ...found }),
      );
      buttonNamed(root(fixture), /Link a transaction/).click();
      await settle(fixture);
      return fixture;
    }

    const debtBox = (fixture: Parameters<typeof root>[0]) =>
      root(fixture).querySelector<HTMLInputElement>('dialog input[type="checkbox"]');

    it('ticks the debt box when the server asks and nothing is logged yet', async () => {
      const fixture = await openFill({ debtPrompt: true, existingPayment: null });
      expect(debtBox(fixture)?.checked).toBe(true);
    });

    it('unticks it and says so when a payment is already logged (#113)', async () => {
      const fixture = await openFill({
        debtPrompt: true,
        existingPayment: { amount: '445.0000', date: '2026-08-10' },
      });
      expect(debtBox(fixture)?.checked).toBe(false);
      expect(text(fixture)).toContain('£445.00 is already logged for this debt on');
    });

    it('asks nothing when the server says not to, or says nothing about a paid one', async () => {
      expect(debtBox(await openFill({ debtPrompt: false }))).toBeNull();
    });

    it('never asks an older server about a paid occurrence', async () => {
      expect(debtBox(await openFill({}))).toBeNull();
    });

    it('shows nothing extra for a paid occurrence with a transaction, or from an older server', async () => {
      const plain = {
        ...RENT,
        occurrences: [
          due({ status: 'PAID', actualAmount: '1200.0000', recorded: true, version: 0 }),
        ],
      };
      const fixture = await render({ bills: [plain], paidOpen: true });

      // An older server omits the field altogether: absent reads as false.
      expect(text(fixture)).not.toContain('Paid, no transaction');
      expect(buttonNamedOrNull(root(fixture), /Link a transaction/)).toBeNull();
    });
  });

  it('says an occurrence is overdue', async () => {
    const fixture = await render({
      bills: [{ ...RENT, occurrences: [due({ overdue: true })] }],
    });

    const row = occurrenceRows(fixture)[0];
    expect(row.textContent).toContain('Overdue');
    expect(row.classList.contains('is-overdue')).toBe(true);
  });

  it('shows both figures for a payment that surprised', async () => {
    const fixture = await render({
      paidOpen: true,
      bills: [
        {
          ...RENT,
          amountVaries: true,
          tolerance: '22.0000',
          occurrences: [
            due({
              status: 'PAID',
              actualAmount: '1300.5000',
              paidDate: '2026-08-14',
              recorded: true,
              surprising: true,
              version: 0,
            }),
          ],
        },
      ],
    });

    const row = occurrenceRows(fixture)[0];
    // The difference is the useful number, so neither figure is dropped.
    expect(row.textContent).toContain('£1,200.00');
    expect(row.textContent).toContain('£1,300.50');
    expect(row.textContent).toContain('Not what was budgeted');
  });

  it('shows one figure for a payment that did not surprise', async () => {
    const fixture = await render({
      paidOpen: true,
      bills: [
        {
          ...RENT,
          occurrences: [due({ status: 'PAID', recorded: true, surprising: false, version: 0 })],
        },
      ],
    });

    const row = occurrenceRows(fixture)[0];
    expect(row.textContent).not.toContain('Not what was budgeted');
  });

  it('offers Forget only on an occurrence that has something recorded', async () => {
    const projected = await render();
    const projectedRow = occurrenceRows(projected)[0];
    // Nothing is stored: the occurrence is due because the schedule says so, and there is
    // nothing to forget.
    expect(buttonNamedOrNull(projectedRow, /Forget/)).toBeNull();

    const recorded = await render({
      paidOpen: true,
      bills: [{ ...RENT, occurrences: [due({ status: 'SKIPPED', recorded: true, version: 0 })] }],
    });
    const recordedRow = occurrenceRows(recorded)[0];
    expect(buttonNamedOrNull(recordedRow, /Forget/)).not.toBeNull();
    // And it is not the same thing as marking it due, which is also on offer.
    expect(buttonNamedOrNull(recordedRow, /Mark as due/)).not.toBeNull();
  });

  it('does not offer to mark a skipped occurrence paid where the tag says it is skipped', async () => {
    const fixture = await render({
      paidOpen: true,
      bills: [{ ...RENT, occurrences: [due({ status: 'SKIPPED', recorded: true, version: 0 })] }],
    });
    const row = occurrenceRows(fixture)[0];

    // The loudest control on the row must not contradict the tag beside it. Writing the user
    // guide is what exposed this: the sentence "it says Skipped, and there is a Mark paid button"
    // could not be made to sound like anything but a bug.
    const open = row.querySelector<HTMLElement>('.occurrence-actions')!;
    expect(buttonNamedOrNull(open, /Mark paid/)).toBeNull();
    // Still reachable, because changing your mind is allowed.
    expect(buttonNamedOrNull(row, /Mark paid/)).not.toBeNull();
  });

  it('shows a skipped amount as not counting rather than silently', async () => {
    const fixture = await render({
      paidOpen: true,
      bills: [{ ...RENT, occurrences: [due({ status: 'SKIPPED', recorded: true, version: 0 })] }],
    });
    const row = occurrenceRows(fixture)[0];

    // The figure stays — it is worth seeing — but nothing about the row implied it had stopped
    // counting towards the month, and a line through it alone is invisible to a screen reader.
    expect(row.textContent).toContain('not counted this month');
    expect(row.querySelector('.row-amount.is-discounted')).not.toBeNull();
  });

  // ------------------------------------------------------------ the redesigned month (#180, A)

  describe('the month as tiles and rows (Redesign A)', () => {
    const tiles = (fixture: ComponentFixture<BillsPageComponent>): string[] =>
      Array.from(root(fixture).querySelectorAll<HTMLElement>('.tile')).map((tile) =>
        (tile.textContent ?? '').replace(/\s+/g, ' ').trim(),
      );
    const section = (fixture: ComponentFixture<BillsPageComponent>, heading: string) =>
      root(fixture).querySelector<HTMLElement>(`section[aria-labelledby="${heading}"]`);
    /** The names in a section's first list, in the order drawn. */
    const titles = (host: HTMLElement | null): string[] =>
      Array.from(host?.querySelector('ul')?.querySelectorAll<HTMLElement>(':scope > li') ?? []).map(
        (row) => row.querySelector('.row-title')?.textContent?.trim() ?? '',
      );
    const paidList = (fixture: ComponentFixture<BillsPageComponent>): string[] =>
      Array.from(root(fixture).querySelectorAll<HTMLElement>('#paid-rows > li .row-title')).map(
        (title) => title.textContent?.trim() ?? '',
      );
    const bill = (id: string, name: string, occurrences: BillOccurrence[]): Bill => ({
      ...RENT,
      id,
      name,
      occurrences: occurrences.map((one) => ({ ...one, billId: id })),
    });
    const paid = (paidDate: string, overrides: Partial<BillOccurrence> = {}) =>
      due({ status: 'PAID', actualAmount: '30.0000', paidDate, recorded: true, ...overrides });

    it('shows the three server figures and nothing summed here', async () => {
      // The rows add up to £1,200 of rent; the tiles say what the server said, not that.
      const fixture = await render({
        billTotals: { total: '999.0000', outstanding: '321.0000', overdue: '0.0000' },
      });

      const [comingIn, billsTile, stillToPay] = tiles(fixture);
      expect(comingIn).toContain('Coming in');
      expect(comingIn).toContain('£2,200.00');
      expect(billsTile).toContain('Bills this month');
      expect(billsTile).toContain('£999.00');
      expect(stillToPay).toContain('Still to pay');
      expect(stillToPay).toContain('£321.00');
      // Left out at zero.
      expect(stillToPay).not.toContain('overdue');
    });

    it('says what is overdue under Still to pay, in words and not colour alone', async () => {
      const fixture = await render({ billTotals: { overdue: '186.0000' } });

      const overdue = root(fixture).querySelector<HTMLElement>('.tile-overdue');
      expect(overdue?.textContent).toContain('£186.00 overdue');
      expect(overdue?.textContent).toContain('⚠');
    });

    describe('Paid so far (0.9.1)', () => {
      const parts = (fixture: ComponentFixture<BillsPageComponent>): string[] =>
        Array.from(root(fixture).querySelectorAll<HTMLElement>('.paid-part')).map(
          (part) => part.style.width,
        );

      it('draws paid, overdue and still to pay as shares of the server total', async () => {
        const fixture = await render({
          billTotals: { total: '1000.0000', outstanding: '400.0000', overdue: '100.0000' },
        });

        const chart = section(fixture, 'paid-chart-heading');
        expect(chart?.querySelector('h2')?.textContent).toContain('Paid so far');
        // Paid is 60%, overdue 10%, the rest of what is still to pay 30%: ratios, no sums of money.
        expect(parts(fixture)).toEqual(['60%', '10%', '30%']);
        const img = chart?.querySelector('[role="img"]');
        expect(img?.getAttribute('aria-label')).toContain('£400.00 still to pay.');
        expect(chart?.textContent).toContain('Overdue: £100.00');
        expect(chart?.textContent).toContain('Still to pay: £400.00');
      });

      it('leaves overdue out of the key at zero, and sits at the top of the right column', async () => {
        const fixture = await render({
          billTotals: { total: '1000.0000', outstanding: '0.0000', overdue: '0.0000' },
        });

        const chart = section(fixture, 'paid-chart-heading');
        expect(parts(fixture)).toEqual(['100%', '0%', '0%']);
        expect(chart?.textContent).not.toContain('Overdue');
        expect(chart?.parentElement?.firstElementChild).toBe(chart);
      });
    });

    it('counts paychecks received and occurrences paid, leaving skipped out of both', async () => {
      const fixture = await render({
        bills: [
          bill('b2', 'Cleaner', [
            paid('2026-08-07', { dueDate: '2026-08-07' }),
            paid('2026-08-14', { dueDate: '2026-08-14' }),
            due({ dueDate: '2026-08-21' }),
            due({ dueDate: '2026-08-28', status: 'SKIPPED', recorded: true }),
          ]),
        ],
        income: [
          {
            ...SALARY,
            paychecks: [
              paycheck('2026-08-05', { received: true, receivedAmount: '1100.0000' }),
              paycheck('2026-08-19'),
            ],
          },
        ],
      });

      const [comingIn, billsTile] = tiles(fixture);
      expect(comingIn).toContain('1 of 2 paychecks received');
      expect(billsTile).toContain('2 of 3 paid');
    });

    it('says one paycheck in the singular', async () => {
      const fixture = await render({
        income: [{ ...SALARY, dates: ['2026-08-05'], paychecks: [paycheck('2026-08-05')] }],
      });

      expect(tiles(fixture)[0]).toContain('0 of 1 paycheck received');
    });

    it('lists what is still to pay across bills, overdue first, then by date', async () => {
      const today = currentDate();
      const fixture = await render({
        bills: [
          bill('b1', 'Later', [due({ dueDate: shiftDate(today, 20) })]),
          bill('b2', 'Late', [due({ dueDate: shiftDate(today, -3), overdue: true })]),
          bill('b3', 'Latest', [due({ dueDate: shiftDate(today, -10), overdue: true })]),
          bill('b4', 'Soon', [due({ dueDate: shiftDate(today, 5) })]),
        ],
      });

      const stillToPay = section(fixture, 'due-heading');
      expect(stillToPay?.querySelector('h2')?.textContent).toContain('Still to pay');
      expect(stillToPay?.textContent).toContain('4 bills');
      expect(titles(stillToPay)).toEqual(['Latest', 'Late', 'Soon', 'Later']);
      const rows = occurrenceRows(fixture);
      // One fact on the row: how late, from the date.
      expect(rows[0].textContent).toContain('10 days late');
      expect(rows[0].textContent).toContain('Overdue');
      expect(rows[1].textContent).toContain('3 days late');
      expect(rows[2].textContent).not.toContain('Overdue');
    });

    it('says how often and when, or which debt a bill pays and from where', async () => {
      const tomorrow = shiftDate(currentDate(), 1);
      const fixture = await render({
        bills: [
          { ...CLEANER, occurrences: [due({ billId: 'b2', dueDate: tomorrow })] },
          {
            ...RENT,
            id: 'b5',
            name: 'Car payment',
            debtId: 'd1',
            debtName: 'Car loan',
            ...REMEMBERED,
            occurrences: [due({ billId: 'b5', dueDate: shiftDate(tomorrow, 1) })],
          },
        ],
      });

      const rows = occurrenceRows(fixture);
      expect(rows[0].querySelector('.row-sub')?.textContent).toContain('Every Friday · tomorrow');
      expect(rows[1].querySelector('.row-sub')?.textContent).toContain(
        'Pays the Car loan · from Current',
      );
    });

    it('marks a row paid through the same request as before, from its own row', async () => {
      const fixture = await render({
        bills: [
          { ...RENT, ...REMEMBERED },
          {
            ...CLEANER,
            ...REMEMBERED,
            occurrences: [due({ billId: 'b2', dueDate: '2026-08-07' })],
          },
        ],
        accounts: [CURRENT],
      });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      // Cleaner falls first, so it is the first row; its Mark paid is its own.
      const rows = occurrenceRows(fixture);
      expect(rows[0].textContent).toContain('Cleaner');
      buttonNamed(rows[1].querySelector<HTMLElement>('.occurrence-actions')!, /Mark paid/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', {
        status: 'PAID',
        today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
        paidFromAccountId: 'a1',
        requireTransaction: true,
      });
    });

    it('says a bank match came from the bank, and a hand record that it was recorded', async () => {
      const fixture = await render({
        bills: [
          bill('b1', 'Water', [
            paid('2026-08-03', {
              statusSource: 'AUTO_MATCHED',
              paidFromAccountName: 'Everyday Checking',
            }),
          ]),
          bill('b2', 'Phone', [paid('2026-08-07')]),
        ],
      });

      const rows = occurrenceRows(fixture);
      expect(rows[0].textContent).toContain('You recorded this · 7 Aug');
      expect(rows[1].textContent).toContain('Matched from your bank · 3 Aug · Everyday Checking');
      // The check chip says Paid in words and with its check, never by colour alone.
      const chip = rows[0].querySelector<HTMLElement>('app-chip[data-tone="positive"]');
      expect(chip?.textContent?.trim()).toBe('Paid');
      expect(chip?.querySelector('app-icon')).not.toBeNull();
    });

    it('shows the latest three paid, and the rest after Show all', async () => {
      const fixture = await render({
        bills: [
          bill('p1', 'Water', [paid('2026-08-01')]),
          bill('p2', 'Gym', [paid('2026-08-09')]),
          bill('p3', 'Phone', [paid('2026-08-04')]),
          bill('p4', 'Power', [paid('2026-08-12')]),
          bill('p5', 'Broadband', [paid('2026-08-02')]),
        ],
      });

      expect(paidList(fixture)).toEqual(['Power', 'Gym', 'Phone']);
      const toggle = buttonNamed(root(fixture), /Show all 5/);
      expect(toggle.getAttribute('aria-expanded')).toBe('false');

      toggle.click();
      await settle(fixture);
      expect(paidList(fixture)).toEqual(['Power', 'Gym', 'Phone', 'Broadband', 'Water']);
      expect(toggle.getAttribute('aria-expanded')).toBe('true');

      buttonNamed(root(fixture), /Show fewer/).click();
      await settle(fixture);
      expect(paidList(fixture)).toHaveLength(3);
    });

    it('offers no Show all for three paid or fewer', async () => {
      const fixture = await render({ bills: [bill('p1', 'Water', [paid('2026-08-01')])] });

      expect(paidList(fixture)).toEqual(['Water']);
      expect(buttonNamedOrNull(root(fixture), /Show all/)).toBeNull();
    });

    it('lists the bills not due this month with their schedule, or no set date', async () => {
      const yearly: Bill = {
        ...RENT,
        id: 'b6',
        name: 'Car tax',
        schedule: { ...MONTHLY, kind: 'YEARLY', month: 4, dayOfMonth: 30 },
        occurrences: [],
      };
      const fixture = await render({ bills: [RENT, yearly, VET] });

      const notDue = section(fixture, 'not-due-heading');
      expect(notDue?.querySelector('h2')?.textContent).toContain('Not due this month');
      expect(titles(notDue)).toEqual(['Car tax']);
      expect(notDue?.textContent).toContain('Every year on 30 April');
      // An irregular bill is listed with the bills to pay, so it is never out of sight (#210).
      const toPay = section(fixture, 'due-heading');
      expect(titles(toPay)).toEqual(['Rent']);
      const noDate = toPay?.querySelector<HTMLElement>('[data-testid="no-date-bills"]') ?? null;
      expect(noDate?.querySelector('.row-title')?.textContent?.trim()).toBe('Vet');
      expect(noDate?.textContent).toContain('No set date · Not counted until paid');
    });

    it('lists a skipped occurrence under Not due, chipped Skipped, and not under Paid', async () => {
      const fixture = await render({
        bills: [bill('b1', 'Gym', [due({ status: 'SKIPPED', recorded: true })])],
      });

      const notDue = section(fixture, 'not-due-heading');
      expect(titles(notDue)).toEqual(['Gym']);
      expect(notDue?.querySelector('app-chip')?.textContent?.trim()).toBe('Skipped');
      expect(paidList(fixture)).toEqual([]);
    });

    it('lists each paycheck under Coming in, received or expected', async () => {
      const fixture = await render({
        income: [
          {
            ...SALARY,
            accountId: 'a1',
            accountName: 'Riverbank',
            paychecks: [
              paycheck('2026-08-05', { received: true, receivedAmount: '1062.4000' }),
              paycheck('2026-08-19'),
            ],
          },
        ],
      });

      const comingIn = section(fixture, 'income-heading');
      expect(comingIn?.querySelector('h2')?.textContent).toContain('Coming in');
      const rows = Array.from(root(fixture).querySelectorAll<HTMLElement>('.paycheck'));
      expect(rows[0].textContent).toContain('Received 5 Aug');
      expect(rows[0].textContent).toContain('£1,062.40');
      expect(buttonNamedOrNull(rows[0], /^\s*Received/)).toBeNull();
      expect(rows[1].textContent).toContain('Expected 19 Aug · Riverbank');
      expect(rows[1].textContent).toContain('£1,100.00');
      expect(buttonNamedOrNull(rows[1], /^\s*Received/)).not.toBeNull();
    });

    it('says the month is empty, with a way to add a bill and a paycheck', async () => {
      const fixture = await render({ bills: [], income: [] });

      expect(text(fixture)).toMatch(/Nothing planned for \w+ \d{4} yet\./);
      expect(buttonNamedOrNull(root(fixture), /Add a bill/)).not.toBeNull();
      buttonNamed(root(fixture), /Add a paycheck/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('dialog')?.textContent).toContain('Add an income source');
    });

    it('gives a viewer the empty month with nothing to add', async () => {
      const fixture = await render({ role: 'VIEWER', bills: [], income: [] });

      expect(text(fixture)).toContain('Nothing planned for');
      expect(buttonNamedOrNull(root(fixture), /Add a/)).toBeNull();
    });

    it('says a failed read in its own section and keeps the rest', async () => {
      const noBills = await render({ fails: ['bills'] });
      const left = root(noBills).querySelector<HTMLElement>(
        'section[aria-labelledby="bills-heading"]',
      );
      expect(left?.querySelector('[role="alert"]')).not.toBeNull();
      expect(section(noBills, 'due-heading')).toBeNull();
      // Coming in and What's left still read.
      expect(noBills.nativeElement.querySelectorAll('.paycheck')).toHaveLength(2);
      expect(text(noBills)).toContain('-£180.00');

      const noIncome = await render({ fails: ['income'] });
      expect(section(noIncome, 'income-heading')?.querySelector('[role="alert"]')).not.toBeNull();
      expect(occurrenceRows(noIncome)).toHaveLength(1);

      const noSummary = await render({ fails: ['summary'] });
      expect(section(noSummary, 'plan-heading')?.querySelector('[role="alert"]')).not.toBeNull();
      expect(occurrenceRows(noSummary)).toHaveLength(1);
      expect(noSummary.nativeElement.querySelectorAll('.paycheck')).toHaveLength(2);
    });

    it('reads a failed section again on Try again', async () => {
      const fixture = await render({ fails: ['bills'] });
      bills.list.mockReturnValue(of(billsPage([RENT])));

      const left = root(fixture).querySelector<HTMLElement>(
        'section[aria-labelledby="bills-heading"]',
      )!;
      buttonNamed(left, /Try again/).click();
      await settle(fixture);

      expect(occurrenceRows(fixture)).toHaveLength(1);
    });

    it('shows three charges that look like bills and links to Needs you for the rest', async () => {
      const charge = (payeeId: string, payeeName: string): BillSuggestion => ({
        ...NETFLIX,
        payeeId,
        payeeName,
      });
      const fixture = await render({
        suggestions: [
          charge('p1', 'NETFLIX.COM'),
          charge('p2', 'SPOTIFY'),
          charge('p3', 'GYM'),
          charge('p4', 'CLOUD'),
        ],
      });

      const looks = section(fixture, 'suggest-heading');
      // Each is the shared inbox card, named by its payee.
      const cards = looks?.querySelectorAll<HTMLLIElement>('ul > li[app-inbox-item]');
      expect(cards).toHaveLength(3);
      expect(cards?.[0].getAttribute('aria-labelledby')).toBeTruthy();
      expect(cards?.[0].textContent).toContain('NETFLIX.COM');
      expect(looks?.textContent).not.toContain('CLOUD');
      const seeAll = looks?.querySelector<HTMLAnchorElement>('a');
      expect(seeAll?.getAttribute('href')).toBe('/bank-connections/questions');
      expect(seeAll?.textContent).toContain('See all in Needs you');
    });

    it('keeps every correction one More away from the row', async () => {
      const fixture = await render({
        bills: [{ ...RENT, occurrences: [due({ recorded: true, version: 0 })] }],
      });

      const row = occurrenceRows(fixture)[0];
      const more = row.querySelector<HTMLDetailsElement>('details.row-more')!;
      expect(more.querySelector('summary')?.textContent).toContain('More for Rent');
      for (const control of [
        /Paid a different amount/,
        /Paid from another account/,
        /Use a transaction already recorded/,
        /Skip/,
        /Forget/,
        /^\s*Edit\s*$/,
        /Retire/,
        /Delete/,
      ]) {
        expect(buttonNamedOrNull(more, control)).not.toBeNull();
      }
      // Only Mark paid is in the open.
      const open = Array.from(row.querySelectorAll('button')).filter(
        (button) => !more.contains(button),
      );
      expect(open.map((button) => button.textContent?.trim())).toEqual(['Mark paid Rent']);
    });
  });

  it('keeps the one-tap action in the open for an occurrence that is actually due', async () => {
    const fixture = await render({ bills: [{ ...RENT, occurrences: [due()] }] });
    const open = occurrenceRows(fixture)[0].querySelector<HTMLElement>('.occurrence-actions')!;

    expect(buttonNamedOrNull(open, /Mark paid/)).not.toBeNull();
  });

  it('says what the two bill figures are rather than printing them as a fraction', async () => {
    const fixture = await render();

    // "$266.00 / $1,959.10" with a label beside it reads as a ratio, and took a paragraph of the
    // user guide to explain. A sentence needs none.
    expect(text(fixture)).toMatch(/still to pay/i);
    expect(text(fixture)).not.toMatch(/\s\/\s\$/);
  });

  it('says on the card that bills count whether or not they are paid', async () => {
    const fixture = await render();

    // The one thing people get wrong about this figure. Left to the guide, it was two sections.
    expect(text(fixture)).toMatch(/whether or not they're paid/i);
  });

  it('says what forgetting is, and is not, before doing it', async () => {
    const fixture = await render({
      paidOpen: true,
      bills: [{ ...RENT, occurrences: [due({ status: 'PAID', recorded: true, version: 0 })] }],
    });
    bills.forget.mockReturnValue(of(undefined));

    buttonNamed(occurrenceRows(fixture)[0], /Forget/).click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog');
    expect(dialog?.textContent).toContain('reads as planned again');

    root(fixture).querySelector<HTMLButtonElement>('dialog .btn-danger')!.click();
    await settle(fixture);

    expect(bills.forget).toHaveBeenCalledWith('b1', '2026-08-15');
  });

  it('says the debt payment goes too, on a bill that pays a debt', async () => {
    const fixture = await render({
      paidOpen: true,
      bills: [
        {
          ...RENT,
          debtId: 'd1',
          debtName: 'Car loan',
          occurrences: [due({ status: 'PAID', recorded: true, version: 0 })],
        },
      ],
    });

    buttonNamed(occurrenceRows(fixture)[0], /Forget/).click();
    await settle(fixture);

    expect(root(fixture).querySelector('dialog')?.textContent).toContain(
      'Any debt payment recorded with it on Car loan is removed too.',
    );
  });

  it('lists an irregular bill that has no occurrence, and explains why', async () => {
    const fixture = await render({ bills: [VET] });

    // A bill nobody can predict is still a bill they want listed, with the bills to pay (#210).
    const toPay = root(fixture).querySelector('[data-testid="no-date-bills"]');
    expect(toPay?.textContent).toContain('Vet');
    expect(toPay?.textContent).toContain('No set date · Not counted until paid');
    expect(occurrenceRows(fixture)).toHaveLength(0);
    // Not a row the month counts: nothing to pay, and no count beside the heading.
    expect(text(fixture)).not.toContain('1 bill');
    // Marking it paid on the date chosen is what brings its occurrence into being.
    expect(buttonNamedOrNull(toPay as HTMLElement, /Mark paid/)).not.toBeNull();
    expect(root(fixture).querySelector('section[aria-labelledby="not-due-heading"]')).toBeNull();
  });

  it('lists an irregular bill paid this month under Paid and no longer with the bills to pay', async () => {
    const fixture = await render({
      bills: [
        {
          ...VET,
          occurrences: [
            due({
              billId: VET.id,
              dueDate: '2026-08-09',
              status: 'PAID',
              actualAmount: '96.4000',
              paidDate: '2026-08-09',
              recorded: true,
            }),
          ],
        },
      ],
    });

    const paid = root(fixture).querySelector('section[aria-labelledby="paid-heading"]');
    expect(paid?.textContent).toContain('Vet');
    expect(root(fixture).querySelector('[data-testid="no-date-bills"]')).toBeNull();
  });

  it('records an irregular payment against the date somebody chose', async () => {
    const fixture = await render({ bills: [VET], accounts: [CURRENT] });
    bills.record.mockReturnValue(of(due({ billId: 'b3', dueDate: '2026-08-09' })));

    buttonNamed(root(fixture), /Mark paid/).click();
    await settle(fixture);

    const dueDate = root(fixture).querySelector<HTMLInputElement>('#record-due-date')!;
    dueDate.value = '2026-08-09';
    dueDate.dispatchEvent(new Event('input'));
    const amount = root(fixture).querySelector<HTMLInputElement>('#record-amount')!;
    amount.value = '96.40';
    amount.dispatchEvent(new Event('input'));
    await chooseAccount(fixture, 'a1');
    buttonNamed(root(fixture), /Record it/).click();
    await settle(fixture);

    expect(bills.record).toHaveBeenCalledWith(
      'b3',
      '2026-08-09',
      expect.objectContaining({
        status: 'PAID',
        actualAmount: '96.40',
        paidFromAccountId: 'a1',
        requireTransaction: true,
      }),
    );
  });

  it('hands the server an amount as a string, from a keypad-friendly text input', async () => {
    const fixture = await render({ accounts: [CURRENT] });
    bills.record.mockReturnValue(of(due({ status: 'PAID' })));

    buttonNamed(occurrenceRows(fixture)[0], /Paid a different amount/).click();
    await settle(fixture);

    const amount = root(fixture).querySelector<HTMLInputElement>('#record-amount')!;
    expect(amount.getAttribute('inputmode')).toBe('decimal');
    // Deliberately not type="number": that hands back a double (ADR-0006).
    expect(amount.getAttribute('type')).toBe('text');

    amount.value = '1300.50';
    amount.dispatchEvent(new Event('input'));
    await chooseAccount(fixture, 'a1');
    buttonNamed(root(fixture), /Record it/).click();
    await settle(fixture);

    const [, , body] = bills.record.mock.lastCall as [string, string, { actualAmount: string }];
    expect(body.actualAmount).toBe('1300.50');
    expect(typeof body.actualAmount).toBe('string');
  });

  it('skips a month a bill does not apply to, without deleting the bill', async () => {
    const fixture = await render();
    bills.record.mockReturnValue(of(due({ status: 'SKIPPED', recorded: true, version: 0 })));

    buttonNamed(occurrenceRows(fixture)[0], /Skip/).click();
    await settle(fixture);

    expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', { status: 'SKIPPED' });
    expect(bills.remove).not.toHaveBeenCalled();
  });

  it('says a retired bill keeps what was recorded against it', async () => {
    const fixture = await render();
    bills.update.mockReturnValue(of({ ...RENT, active: false, version: 2 }));

    const section = root(fixture).querySelector<HTMLElement>(
      'section[aria-labelledby="bills-heading"]',
    )!;
    buttonNamed(section, /Retire/).click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('dialog');
    expect(dialog?.textContent).toContain('Recorded payments are kept');

    root(fixture).querySelector<HTMLButtonElement>('dialog .btn-primary')!.click();
    await settle(fixture);

    // Retired, not erased: a PATCH, with the version it read.
    expect(bills.update).toHaveBeenCalledWith('b1', { version: 1, active: false });
  });

  it('lists a retired bill separately, with a way back', async () => {
    const fixture = await render({ bills: [{ ...RENT, active: false }] });

    expect(text(fixture)).toContain('Retired bills');
    expect(buttonNamedOrNull(root(fixture), /Restore/)).not.toBeNull();
    // And it is not offered as something to record against: the server refuses that.
    expect(buttonNamedOrNull(root(fixture), /Mark paid/)).toBeNull();
  });

  it('adds an income source with the amount as a string', async () => {
    const fixture = await render();
    income.create.mockReturnValue(of(SALARY));

    buttonNamed(root(fixture), /Add a paycheck/).click();
    await settle(fixture);

    const fill = (selector: string, value: string) => {
      const field = root(fixture).querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
      field.value = value;
      field.dispatchEvent(new Event('input'));
      field.dispatchEvent(new Event('change'));
    };
    fill('#income-name', 'Salary');
    fill('#income-amount', '1100.50');
    fill('#income-day-of-month', '15');
    await settle(fixture);
    buttonNamed(root(fixture), /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(income.create).toHaveBeenCalledWith({
      name: 'Salary',
      payKind: 'FIXED',
      amount: '1100.50',
      schedule: { kind: 'MONTHLY', dayOfMonth: 15 },
    });
  });

  it('adds hourly pay as a take-home rate and a range of hours', async () => {
    const fixture = await render();
    income.create.mockReturnValue(of(SALARY));

    buttonNamed(root(fixture), /Add a paycheck/).click();
    await settle(fixture);
    const fill = (selector: string, value: string) => {
      const field = root(fixture).querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
      field.value = value;
      field.dispatchEvent(new Event('input'));
      field.dispatchEvent(new Event('change'));
    };
    root(fixture).querySelector<HTMLInputElement>('input[value="HOURLY"]')!.click();
    await settle(fixture);
    expect(root(fixture).querySelector('#income-amount')).toBeNull();
    expect(text(fixture)).toContain('Take-home per hour');
    fill('#income-name', 'Weekend shifts');
    fill('#income-rate', '18.50');
    fill('#income-min-hours', '20');
    fill('#income-max-hours', '40');
    fill('#income-day-of-month', '15');
    await settle(fixture);
    buttonNamed(root(fixture), /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(income.create).toHaveBeenCalledWith({
      name: 'Weekend shifts',
      payKind: 'HOURLY',
      hourlyRate: '18.50',
      minHours: '20',
      maxHours: '40',
      schedule: { kind: 'MONTHLY', dayOfMonth: 15 },
    });
  });

  it('asks from when a pay change applies, and sends the date chosen', async () => {
    const fixture = await render();
    income.update.mockReturnValue(of(SALARY));

    // The source's Edit sits in its row's More, in Coming in, named as the whole schedule.
    const comingIn = root(fixture).querySelector<HTMLElement>(
      '[aria-labelledby="income-heading"]',
    )!;
    buttonNamed(comingIn, /Edit the whole schedule/).click();
    await settle(fixture);
    expect(text(fixture)).not.toContain('From when?');
    const amount = root(fixture).querySelector<HTMLInputElement>('#income-amount')!;
    amount.value = '1150';
    amount.dispatchEvent(new Event('input'));
    await settle(fixture);
    expect(text(fixture)).toContain('From when?');
    root(fixture).querySelector<HTMLInputElement>('input[value="date"]')!.click();
    await settle(fixture);
    const from = root(fixture).querySelector<HTMLInputElement>('#income-effective-from')!;
    from.value = '2026-09-01';
    from.dispatchEvent(new Event('input'));
    await settle(fixture);
    buttonNamed(root(fixture), /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(income.update).toHaveBeenCalledWith('i1', {
      version: 1,
      payKind: 'FIXED',
      amount: '1150',
      effectiveFrom: '2026-09-01',
    });
  });

  it('explains what a bill is when there are none', async () => {
    const fixture = await render({ bills: [] });

    expect(text(fixture)).toContain('A bill leaves on a date');
    expect(buttonNamedOrNull(root(fixture), /Add your first bill/)).not.toBeNull();
  });

  it('keeps the page and explains itself when a write is refused', async () => {
    const fixture = await render({ bills: [{ ...RENT, ...REMEMBERED }], accounts: [CURRENT] });
    bills.record.mockReturnValue(throwError(() => apiError(409, 'bill-inactive')));

    buttonNamed(root(fixture), /Mark paid/).click();
    await settle(fixture);

    // A refused write must not empty a screen full of money.
    expect(text(fixture)).toContain('Rent');
    expect(text(fixture)).toContain('-£180.00');
    expect(text(fixture)).toContain('retired');
  });

  // -------------------------------------------------------------------- the schedule editor

  it('clears the parameters that stopped applying when the schedule kind changes', async () => {
    const fixture = await render();
    bills.create.mockReturnValue(of(RENT));

    buttonNamed(root(fixture), /Add a bill/).click();
    await settle(fixture);

    const typeInto = (selector: string, value: string) => {
      const field = root(fixture).querySelector<HTMLInputElement | HTMLSelectElement>(selector)!;
      field.value = value;
      field.dispatchEvent(new Event('input'));
      field.dispatchEvent(new Event('change'));
    };

    typeInto('#bill-name', 'Cleaner');
    typeInto('#bill-amount', '45');
    typeInto('#bill-day-of-month', '15');
    await settle(fixture);

    typeInto('#bill-kind', 'WEEKLY');
    await settle(fixture);

    // The day of the month is gone from the form, not merely hidden: a weekly bill does not have
    // one, and sending a parameter the kind has no use for is a 400.
    expect(root(fixture).querySelector('#bill-day-of-month')).toBeNull();
    typeInto('#bill-day-of-week', 'FRIDAY');
    await settle(fixture);

    buttonNamed(root(fixture), /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(bills.create).toHaveBeenCalledWith(
      expect.objectContaining({ schedule: { kind: 'WEEKLY', dayOfWeek: 'FRIDAY' } }),
    );
  });

  it('asks for a tolerance only when the amount varies', async () => {
    const fixture = await render();

    buttonNamed(root(fixture), /Add a bill/).click();
    await settle(fixture);
    expect(root(fixture).querySelector('#bill-tolerance')).toBeNull();

    const varies = root(fixture).querySelector<HTMLInputElement>('#bill-varies')!;
    varies.click();
    await settle(fixture);

    expect(root(fixture).querySelector('#bill-tolerance')).not.toBeNull();
  });

  it('opens an edit with the schedule the bill actually has', async () => {
    const fixture = await render({ bills: [CLEANER] });

    const section = root(fixture).querySelector<HTMLElement>(
      'section[aria-labelledby="bills-heading"]',
    )!;
    buttonNamed(section, /Edit/).click();
    await settle(fixture);

    // A weekly bill opens on its weekday, with no day-of-the-month field anywhere.
    const weekday = root(fixture).querySelector<HTMLSelectElement>('#bill-day-of-week');
    expect(weekday?.value).toBe('FRIDAY');
    expect(root(fixture).querySelector('#bill-day-of-month')).toBeNull();
  });

  // ------------------------------------------------------------------------------ the month

  it('moves between months and asks the server for the one it moved to', async () => {
    const fixture = await render();
    const asked = bills.list.mock.lastCall?.[0] as string;

    monthStep(root(fixture), 'Previous month').click();
    await settle(fixture);

    const now = bills.list.mock.lastCall?.[0] as string;
    expect(now).not.toBe(asked);
    expect(now).toMatch(/^\d{4}-\d{2}$/);
    // Every block follows the month, so the headline cannot describe a different one.
    expect(income.list.mock.lastCall?.[0]).toBe(now);
    expect(summaries.get.mock.lastCall?.[0]).toBe(now);
  });

  // --------------------------------------------------------------------------------- roles

  it('offers a viewer every figure and no write control at all', async () => {
    const fixture = await render({ role: 'VIEWER', bills: [CLEANER] });

    expect(text(fixture)).toContain('-£180.00');
    expect(text(fixture)).toContain('£45.00');
    expect(text(fixture)).toContain('2 arrivals this month');
    expect(occurrenceRows(fixture)).toHaveLength(4);
    expect(root(fixture).querySelectorAll('.paycheck')).toHaveLength(2);

    expect(buttonNamedOrNull(root(fixture), /Mark paid/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Received/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Undo/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Paid a different amount/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Skip/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Forget/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Add a bill/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Add a paycheck/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Edit/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Delete/)).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Retire/)).toBeNull();
    expect(
      buttonNamedOrNull(root(fixture), /Record a payment|Paid from another|Use a transaction/),
    ).toBeNull();
    // The facts and the amount history stay, read-only, behind each row's More.
    expect(root(fixture).querySelectorAll('details.row-more').length).toBeGreaterThan(0);
    expect(buttonNamedOrNull(root(fixture), /Amount history/)).not.toBeNull();
  });

  // ------------------------------------------------------------------------- 4. envelopes

  it('links to the envelopes screen rather than rebuilding it', async () => {
    const fixture = await render();

    const link = Array.from(root(fixture).querySelectorAll('a')).find((anchor) =>
      /Open envelopes/.test(anchor.textContent ?? ''),
    );
    expect(link?.getAttribute('href')).toBe('/budget');
    // The figure comes from the summary, so it cannot disagree with the headline's third term.
    expect(text(fixture)).toContain('£380.00');
  });

  // ---- mappings a weekly check-in remembered (slice 14) ---------------------------------------

  const MAPPED: Bill = {
    ...RENT,
    mappings: [
      {
        ruleId: 'rule-1',
        payeeName: 'COMCAST XFINITY',
        accountId: 'acc-1',
        accountName: 'Northbank',
        accountLastFour: '4412',
      },
    ],
  };

  it('shows a bill’s mapping, its payee in its own dir="auto" element, and unmaps it', async () => {
    const fixture = await render({ bills: [MAPPED] });
    const checkIns = TestBed.inject(CheckInService);
    const remove = vi.spyOn(checkIns, 'removeChargeRule').mockReturnValue(of(undefined));

    expect(text(fixture)).toContain('Mapped');
    expect(text(fixture)).toContain('Northbank •4412');
    expect(text(fixture)).toContain('exact match');
    const payee = Array.from(root(fixture).querySelectorAll('.mapping [dir="auto"]')).find(
      (node) => node.textContent?.trim() === 'COMCAST XFINITY',
    );
    expect(payee).toBeDefined();

    buttonNamedOrNull(root(fixture), /Unmap/)?.click();
    await settle(fixture);

    expect(remove).toHaveBeenCalledWith('rule-1');
    expect(text(fixture)).toContain('Mapping removed.');
  });

  it('gives a viewer the mapping with no Unmap', async () => {
    const fixture = await render({ bills: [MAPPED], role: 'VIEWER' });

    expect(text(fixture)).toContain('Mapped');
    expect(buttonNamedOrNull(root(fixture), /Unmap/)).toBeNull();
  });

  // ---- effective-dated amounts (#61, ADR-0056) ---------------------------------------------------

  async function openEdit(fixture: ComponentFixture<BillsPageComponent>): Promise<void> {
    const section = root(fixture).querySelector<HTMLElement>(
      'section[aria-labelledby="bills-heading"]',
    )!;
    buttonNamed(section, /Edit/).click();
    await settle(fixture);
  }

  const field = (fixture: ComponentFixture<BillsPageComponent>, selector: string) =>
    root(fixture).querySelector<HTMLInputElement>(selector);

  function enter(
    fixture: ComponentFixture<BillsPageComponent>,
    selector: string,
    value: string,
  ): void {
    const input = field(fixture, selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
  }

  it('asks "From when?" only once the amount has changed, and puts the date in the patch', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 11, 2, 9, 0));
    try {
      const fixture = await render();
      bills.update.mockReturnValue(of({ ...RENT, version: 2 }));
      await openEdit(fixture);

      // Nothing dated has changed, so there is nothing to ask.
      expect(field(fixture, '#bill-effective-from')).toBeNull();

      enter(fixture, '#bill-amount', '1250');
      await settle(fixture);
      const from = field(fixture, '#bill-effective-from');
      expect(from).not.toBeNull();
      // Defaults to today, which an earlier date may replace.
      expect(from?.value).toBe('2026-12-02');
      expect(text(fixture)).toContain('From when?');

      // Changing it back takes the question away again.
      enter(fixture, '#bill-amount', '1200');
      await settle(fixture);
      expect(field(fixture, '#bill-effective-from')).toBeNull();

      enter(fixture, '#bill-amount', '1250');
      await settle(fixture);
      enter(fixture, '#bill-effective-from', '2026-06-01');
      await settle(fixture);
      buttonNamed(root(fixture), /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(bills.update).toHaveBeenCalledWith('b1', {
        version: 1,
        expectedAmount: '1250',
        effectiveFrom: '2026-06-01',
      });
    } finally {
      vi.useRealTimers();
    }
  });

  it('sends no date for an edit that changes nothing a bill dates', async () => {
    const fixture = await render();
    bills.update.mockReturnValue(of({ ...RENT, name: 'Flat rent', version: 2 }));
    await openEdit(fixture);

    enter(fixture, '#bill-name', 'Flat rent');
    await settle(fixture);
    buttonNamed(root(fixture), /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(bills.update).toHaveBeenCalledWith('b1', { version: 1, name: 'Flat rent' });
  });

  it('refuses a date before 1900 rather than sending it', async () => {
    const fixture = await render();
    await openEdit(fixture);

    enter(fixture, '#bill-amount', '1250');
    await settle(fixture);
    enter(fixture, '#bill-effective-from', '1899-12-31');
    await settle(fixture);
    buttonNamed(root(fixture), /^\s*Save\s*$/).click();
    await settle(fixture);

    expect(bills.update).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('Choose a date from 1900 on.');
  });

  it('lists the amount history newest first, each row saying only what changed', async () => {
    const later: BillTermsRow = {
      ...RAISE,
      id: 't2',
      effectiveFrom: '2028-01-01',
      expectedAmount: '1300.0000',
    };
    const fixture = await render({ terms: [START, RAISE, later] });
    await openEdit(fixture);

    const rows = Array.from(root(fixture).querySelectorAll('app-terms-history .row'));
    expect(rows.map((row) => row.querySelector('.row-title')?.textContent?.trim())).toEqual([
      'From 1 Jan 2028',
      'From 1 Jan 2027',
      'From the start',
    ]);
    expect(rows[0].textContent).toContain('£1,250.00 → £1,300.00');
    expect(rows[1].textContent).toContain('£1,200.00 → £1,250.00');
    expect(rows[2].textContent).toContain('£1,200.00');
    // The first row has always applied: nothing to remove.
    expect(rows[2].querySelector('button')).toBeNull();
    expect(rows[0].querySelector('button')).not.toBeNull();
  });

  it('removes a change only after a confirmation, then re-reads the bill and its history', async () => {
    const fixture = await render({ terms: [START, RAISE] });
    bills.removeTerms.mockReturnValue(of(undefined));
    await openEdit(fixture);
    bills.termsHistory.mockReturnValue(of([START]));

    buttonNamed(root(fixture), /^\s*Remove\s*$/).click();
    await settle(fixture);
    expect(bills.removeTerms).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('Remove this change?');

    const confirm = Array.from(root(fixture).querySelectorAll('app-confirm-dialog button')).find(
      (button) => /Remove/.test(button.textContent ?? ''),
    ) as HTMLButtonElement;
    confirm.click();
    await settle(fixture);

    expect(bills.removeTerms).toHaveBeenCalledWith('b1', 't1');
    // The list is read again, and with one row left the section goes.
    expect(bills.termsHistory).toHaveBeenCalledTimes(2);
    expect(root(fixture).querySelector('app-terms-history')).toBeNull();
  });

  it('says a refused removal inside the dialog', async () => {
    const fixture = await render({ terms: [START, RAISE] });
    bills.removeTerms.mockReturnValue(throwError(() => apiError(409, 'terms-first-row-required')));
    await openEdit(fixture);

    buttonNamed(root(fixture), /^\s*Remove\s*$/).click();
    await settle(fixture);
    (
      Array.from(root(fixture).querySelectorAll('app-confirm-dialog button')).find((button) =>
        /Remove/.test(button.textContent ?? ''),
      ) as HTMLButtonElement
    ).click();
    await settle(fixture);

    expect(text(fixture)).toContain('The first terms have always applied');
  });

  it('shows no history when the server is a release behind (404)', async () => {
    const fixture = await render({ terms: null });
    await openEdit(fixture);

    expect(root(fixture).querySelector('app-terms-history')).toBeNull();
    expect(text(fixture)).not.toContain('Amount history');
    // The form itself is untouched by the missing history.
    expect(field(fixture, '#bill-amount')?.value).toBe('1200');
  });

  it('says when a change of amount is already scheduled, and says nothing without one', async () => {
    const fixture = await render({
      bills: [
        { ...RENT, nextTermsChange: '2027-01-01' },
        { ...CLEANER, nextTermsChange: null },
      ],
    });
    expect(text(fixture)).toContain('Changes from 1 Jan 2027');
    expect(text(fixture).match(/Changes from/g)?.length).toBe(1);

    const older = await render({ bills: [RENT] });
    expect(text(older)).not.toContain('Changes from');
  });

  it('gives a viewer the history to read, with no form and no Remove', async () => {
    const fixture = await render({ role: 'VIEWER', terms: [START, RAISE] });

    buttonNamed(root(fixture), /Amount history/).click();
    await settle(fixture);

    const dialog = root(fixture).querySelector('app-bill-history-dialog')!;
    expect(dialog.textContent).toContain('£1,200.00 → £1,250.00');
    expect(dialog.querySelector('button.btn-small')).toBeNull();
    expect(field(fixture, '#bill-amount')).toBeNull();
    expect(buttonNamedOrNull(root(fixture), /Edit/)).toBeNull();
  });

  describe('planned extra debt payments (#68)', () => {
    /** A month's summary that reaches the breakdown, as a server that has planned extras sends it. */
    const withBreakdown = (plannedExtras?: unknown[]): PeriodSummary =>
      ({
        ...SHORT,
        period: currentPeriod(),
        committed: '2380.0000',
        breakdown: {
          bills: { amount: '2000.0000', items: [], notCounted: [] },
          envelopes: { amount: '380.0000', items: [], notCounted: [] },
          debtPayments: {
            amount: '0.0000',
            items: [],
            notCounted: [],
            ...(plannedExtras === undefined ? {} : { plannedExtras }),
          },
          goals: { amount: '0.0000', items: [], notCounted: [] },
        },
      }) as unknown as PeriodSummary;

    const addButton = (fixture: ComponentFixture<BillsPageComponent>) =>
      buttonNamedOrNull(root(fixture), /Add a planned extra debt payment/);

    it('offers to add one for the month on screen, to a member', async () => {
      const fixture = await render({ summary: withBreakdown([]) });

      expect(addButton(fixture)).not.toBeNull();
    });

    it('offers it to nobody who cannot write, and not for a month that has passed', async () => {
      const viewer = await render({ role: 'VIEWER', summary: withBreakdown([]) });
      expect(addButton(viewer)).toBeNull();

      const fixture = await render({ summary: withBreakdown([]) });
      monthStep(root(fixture), 'Previous month').click();
      await settle(fixture);
      expect(addButton(fixture)).toBeNull();
    });

    it('offers it only to a server that has them', async () => {
      const fixture = await render({ summary: withBreakdown() });

      expect(addButton(fixture)).toBeNull();
    });

    it('lists the month’s planned extras as their own rows under Debt payments', async () => {
      const fixture = await render({
        summary: withBreakdown([
          {
            id: 'pe-1',
            debtId: 'd1',
            debtName: 'Visa',
            target: { debtId: 'd1', name: 'Visa', reason: null },
            amount: '500.0000',
            counted: '500.0000',
          },
          {
            id: 'pe-2',
            debtId: null,
            debtName: null,
            target: { debtId: 'd2', name: 'Car loan', reason: null },
            amount: '300.0000',
            counted: '300.0000',
          },
        ]),
      });

      buttonNamedOrNull(root(fixture), /Debt payments/)!.click();
      await settle(fixture);

      const detail = root(fixture).querySelector('#committed-debtPayments')!;
      const rows = Array.from(detail.querySelectorAll('.item')).map((row) =>
        row.textContent?.replace(/\s+/g, ' ').trim(),
      );
      expect(rows).toEqual([
        'Planned extra: Visa £500.00 Edit Delete',
        'Planned extra: let the plan decide (Car loan now) £300.00 Edit Delete',
      ]);
    });

    it('adds one for the viewed month, with the amount as typed and Let the plan decide chosen', async () => {
      const fixture = await render({ summary: withBreakdown([]) });
      plannedExtras.create.mockReturnValue(of({}));

      addButton(fixture)!.click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      expect(dialog.textContent).toContain('Let the plan decide');
      expect(dialog.querySelector('#planned-extra-month')).toBeNull();

      const amount = dialog.querySelector<HTMLInputElement>('#planned-extra-amount')!;
      amount.value = '2000.00';
      amount.dispatchEvent(new Event('input', { bubbles: true }));
      await settle(fixture);
      buttonNamedOrNull(dialog as HTMLElement, /^\s*Save\s*$/)!.click();
      await settle(fixture);

      expect(plannedExtras.create).toHaveBeenCalledWith({
        month: currentPeriod(),
        amount: '2000.00',
      });
      expect(root(fixture).querySelector('dialog')).toBeNull();
      expect(text(fixture)).toContain('Planned extra added.');
      expect(summaries.get).toHaveBeenCalledTimes(2);
    });

    it('says why a past month was refused, in the sheet', async () => {
      const fixture = await render({ summary: withBreakdown([]) });
      plannedExtras.create.mockReturnValue(
        throwError(() => apiError(422, 'planned-extra-month-past')),
      );

      addButton(fixture)!.click();
      await settle(fixture);
      const dialog = root(fixture).querySelector('dialog')!;
      const amount = dialog.querySelector<HTMLInputElement>('#planned-extra-amount')!;
      amount.value = '50';
      amount.dispatchEvent(new Event('input', { bubbles: true }));
      await settle(fixture);
      buttonNamedOrNull(dialog as HTMLElement, /^\s*Save\s*$/)!.click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog [role="alert"]')?.textContent).toContain(
        'this month or a later one',
      );
    });
    describe('changing and deleting a planned extra (#124)', () => {
      const breakdownRow = (over: Record<string, unknown> = {}) => ({
        id: 'pe-1',
        debtId: null,
        debtName: null,
        target: { debtId: 'd1', name: 'Visa', reason: null },
        amount: '300.0000',
        counted: '300.0000',
        ...over,
      });
      const fullRow = (over: Parameters<typeof extra>[0] = {}) =>
        extra({
          id: 'pe-1',
          debtId: null,
          debtName: null,
          currency: 'GBP',
          month: currentPeriod(),
          amount: '300.0000',
          remaining: '300.0000',
          ...over,
        });
      const open = async (fixture: ComponentFixture<BillsPageComponent>) => {
        buttonNamedOrNull(root(fixture), /Debt payments/)!.click();
        await settle(fixture);
      };
      const rowButton = (fixture: ComponentFixture<BillsPageComponent>, label: RegExp) =>
        Array.from(
          root(fixture).querySelectorAll<HTMLButtonElement>('#committed-debtPayments button'),
        ).find((one) => label.test(one.getAttribute('aria-label') ?? '')) ?? null;

      beforeEach(() => {
        plannedExtras.list.mockReset();
        plannedExtras.update.mockReset();
        plannedExtras.remove.mockReset();
      });

      it('shows a member Edit and Delete on a row, a viewer none', async () => {
        const member = await render({ summary: withBreakdown([breakdownRow()]) });
        await open(member);
        expect(rowButton(member, /^Edit\./)).not.toBeNull();
        expect(rowButton(member, /^Delete\./)).not.toBeNull();

        const viewer = await render({ role: 'VIEWER', summary: withBreakdown([breakdownRow()]) });
        await open(viewer);
        expect(root(viewer).querySelectorAll('#committed-debtPayments button')).toHaveLength(0);
      });

      it('offers only Delete for a month that has passed', async () => {
        const fixture = await render({ summary: withBreakdown([breakdownRow()]) });
        summaries.get.mockReturnValue(
          of({ ...withBreakdown([breakdownRow()]), period: shiftPeriod(currentPeriod(), -1) }),
        );
        monthStep(root(fixture), 'Previous month').click();
        await settle(fixture);
        await open(fixture);

        expect(rowButton(fixture, /^Edit\./)).toBeNull();
        expect(rowButton(fixture, /^Delete\./)).not.toBeNull();
      });

      it('edits a Let the plan decide row: reads it by month, prefilled, then saves the change', async () => {
        const fixture = await render({ summary: withBreakdown([breakdownRow()]) });
        plannedExtras.list.mockReturnValue(
          of({ content: [fullRow()], page: 0, size: 100, totalElements: 1, totalPages: 1 }),
        );
        plannedExtras.update.mockReturnValue(of({}));
        await open(fixture);

        rowButton(fixture, /^Edit\./)!.click();
        await settle(fixture);

        expect(plannedExtras.list).toHaveBeenCalledWith({ month: currentPeriod() });
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        expect(dialog.querySelector<HTMLInputElement>('#planned-extra-amount')!.value).toBe('300');
        expect(dialog.querySelector<HTMLSelectElement>('#planned-extra-debt')!.value).toBe('');

        type(dialog, '#planned-extra-amount', '350');
        await settle(fixture);
        buttonNamed(dialog, /^\s*Save\s*$/).click();
        await settle(fixture);

        expect(plannedExtras.update).toHaveBeenCalledWith('pe-1', { version: 3, amount: '350' });
        expect(summaries.get).toHaveBeenCalledTimes(2);
        expect(text(fixture)).toContain('Planned extra saved.');
      });

      it('locks the month and debt of a row with payments counted toward it', async () => {
        const fixture = await render({ summary: withBreakdown([breakdownRow()]) });
        plannedExtras.list.mockReturnValue(
          of({
            content: [fullRow({ paid: '100.0000', remaining: '200.0000' })],
            page: 0,
            size: 100,
            totalElements: 1,
            totalPages: 1,
          }),
        );
        await open(fixture);

        rowButton(fixture, /^Edit\./)!.click();
        await settle(fixture);

        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        expect(dialog.querySelector<HTMLSelectElement>('#planned-extra-debt')!.disabled).toBe(true);
        expect(dialog.querySelector<HTMLInputElement>('#planned-extra-month')!.disabled).toBe(true);
      });

      it('confirms before deleting, then re-reads the month', async () => {
        const fixture = await render({ summary: withBreakdown([breakdownRow()]) });
        plannedExtras.remove.mockReturnValue(of(undefined));
        await open(fixture);

        rowButton(fixture, /^Delete\./)!.click();
        await settle(fixture);
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        expect(dialog.textContent).toContain('Delete this planned extra?');
        expect(plannedExtras.remove).not.toHaveBeenCalled();

        buttonNamed(dialog, /^\s*Delete\s*$/).click();
        await settle(fixture);

        expect(plannedExtras.remove).toHaveBeenCalledWith('pe-1');
        expect(summaries.get).toHaveBeenCalledTimes(2);
        expect(root(fixture).querySelector('dialog')).toBeNull();
        expect(text(fixture)).toContain('Planned extra deleted.');
      });

      it('says the server’s refusal when a delete is refused', async () => {
        const fixture = await render({ summary: withBreakdown([breakdownRow()]) });
        plannedExtras.remove.mockReturnValue(
          throwError(() => apiError(422, 'planned-extra-has-payments', { reason: 'has-payments' })),
        );
        await open(fixture);

        rowButton(fixture, /^Delete\./)!.click();
        await settle(fixture);
        buttonNamed(root(fixture).querySelector('dialog')!, /^\s*Delete\s*$/).click();
        await settle(fixture);

        expect(root(fixture).querySelector('[role="alert"]')).not.toBeNull();
        expect(summaries.get).toHaveBeenCalledTimes(1);
      });
    });
  });
  describe('Use a transaction already recorded (#112)', () => {
    const pick = (overrides: Partial<TransactionCandidate> = {}): TransactionCandidate => ({
      id: 'tx1',
      accountId: 'a1',
      accountName: 'Current',
      date: '2026-08-14',
      amount: '-1200.0000',
      currency: 'GBP',
      payeeName: 'Landlord Ltd',
      daysFromDue: -1,
      ...overrides,
    });
    async function open(rows: readonly TransactionCandidate[], truncated = false, bill = RENT) {
      const fixture = await render({ bills: [bill] });
      planLinks.billTransactions.mockReturnValue(
        of({ currency: 'GBP', transactions: [...rows], truncated }),
      );
      buttonNamed(root(fixture), /Use a transaction already recorded/).click();
      await settle(fixture);
      return fixture;
    }

    it("asks the server for this occurrence's candidates, not the whole ledger", async () => {
      await open([]);

      expect(planLinks.billTransactions).toHaveBeenCalledWith('b1', '2026-08-15', undefined);
    });

    it('lists what the server sent, and says when it cut the list', async () => {
      const fixture = await open([pick()], true);

      expect(text(fixture)).toContain('Landlord Ltd');
      expect(text(fixture)).toContain('Showing the 50 nearest');
    });

    it('links the chosen transaction to this occurrence and marks it paid', async () => {
      const fixture = await open([pick()]);
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      // Mark paid's own request, naming the transaction and nothing else about the payment.
      expect(bills.record).toHaveBeenCalledWith('b1', '2026-08-15', {
        status: 'PAID',
        today: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
        transactionId: 'tx1',
        requireTransaction: true,
      });
      expect(planLinks.attach).not.toHaveBeenCalled();
      expect(text(fixture)).toContain('The bill is marked paid');
    });

    it('asks the debt question for a debt bill, ticked, and sends recordDebtPayment on the PUT', async () => {
      const fixture = await open([pick()], false, {
        ...RENT,
        debtId: 'd1',
        debtName: 'Car loan',
      });
      bills.record.mockReturnValue(of(due({ status: 'PAID', debtPaymentRecorded: true })));
      expect(text(fixture)).toContain('Also record this against Car loan');
      const box = root(fixture).querySelector<HTMLInputElement>('dialog input[type=checkbox]')!;
      expect(box.checked).toBe(true);

      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      expect(bills.record).toHaveBeenCalledWith(
        'b1',
        '2026-08-15',
        expect.objectContaining({ transactionId: 'tx1', recordDebtPayment: true }),
      );
      expect(planLinks.attach).not.toHaveBeenCalled();
      expect(text(fixture)).toContain('debt payment is recorded');
    });

    it('says what the server did on the loan, never the box as it was sent (0.8.2)', async () => {
      const fixture = await open([pick()], false, { ...RENT, debtId: 'd1', debtName: 'Car loan' });
      bills.record.mockReturnValue(
        of(
          due({
            status: 'PAID',
            debtPaymentRecorded: false,
            debtPaymentSkipped: 'ALREADY_LOGGED',
          }),
        ),
      );

      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      expect(bills.record.mock.calls[0][2]).toMatchObject({ recordDebtPayment: true });
      expect(bills.record.mock.calls[0][2]).not.toHaveProperty('secondDebtPayment');
      expect(text(fixture)).toContain('the loan already has this payment');
      expect(text(fixture)).not.toContain('debt payment is recorded');
    });

    it('claims no debt payment when an older server says nothing about the loan', async () => {
      const fixture = await open([pick()], false, { ...RENT, debtId: 'd1', debtName: 'Car loan' });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('The bill is marked paid');
      expect(text(fixture)).not.toContain('debt payment is recorded');
    });

    it('starts the box unticked beside the row the loan already has, and ticking it sends a second', async () => {
      const already = pick({
        suggestedBy: 'NAME_MATCH',
        existingPayment: { amount: '1200.0000', date: '2026-08-14' },
      });
      const fixture = await open([already], false, { ...RENT, debtId: 'd1', debtName: 'Car loan' });
      bills.record.mockReturnValue(of(due({ status: 'PAID', debtPaymentRecorded: true })));
      const box = root(fixture).querySelector<HTMLInputElement>('dialog input[type=checkbox]')!;

      expect(box.checked).toBe(false);
      expect(text(fixture)).toContain('is already logged for this debt');

      box.click();
      await settle(fixture);
      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      expect(bills.record.mock.calls[0][2]).toMatchObject({
        recordDebtPayment: true,
        secondDebtPayment: true,
      });
      expect(text(fixture)).toContain('debt payment is recorded');
    });

    it('leaves the debt alone when the box is unticked', async () => {
      const fixture = await open([pick()], false, { ...RENT, debtId: 'd1', debtName: 'Car loan' });
      bills.record.mockReturnValue(of(due({ status: 'PAID' })));

      root(fixture).querySelector<HTMLInputElement>('dialog input[type=checkbox]')!.click();
      await settle(fixture);
      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      const sent = bills.record.mock.calls[0][2];
      // Said out loud (0.8.2): an absent box now pays the loan down when that is certain.
      expect(sent.recordDebtPayment).toBe(false);
    });

    it('says why when the transaction was taken meanwhile', async () => {
      const fixture = await open([pick()]);
      bills.record.mockReturnValue(throwError(() => apiError(409, 'transaction-already-planned')));

      buttonNamed(root(fixture), /Use this one/).click();
      await settle(fixture);

      expect(text(fixture)).toContain('already counts this transaction');
    });

    it('says nothing is near, and offers no link, for a viewer', async () => {
      const empty = await open([]);
      expect(text(empty)).toContain('No unlinked spending');

      const viewer = await render({ role: 'VIEWER' });
      expect(text(viewer)).not.toContain('Use a transaction already recorded');
    });
  });
  describe('Over by and tips (#30, #31)', () => {
    const ADVICE: MoneyAdvice = {
      period: '2026-08',
      currency: 'GBP',
      today: '2026-08-15',
      overBy: {
        amount: '180.0000',
        fromSpending: '140.0000',
        planned: '40.0000',
        notFromAnAccount: '0.0000',
        accounts: [
          {
            accountId: 'acc-1',
            accountName: 'Riverbank Checking',
            accountType: 'CHECKING',
            amount: '140.0000',
            coverFrom: { accountId: 'acc-2', accountName: 'Ally Savings', balance: '5000.0000' },
            dueDate: null,
            owed: null,
            incomeCovers: null,
          },
        ],
      },
      tips: [
        {
          key: 'card-spending:2026-08',
          kind: 'CARD_SPENDING_PAST_LEFT',
          accountId: null,
          accountName: null,
          fromAccountId: null,
          fromAccountName: null,
          amount: '250.0000',
          dueDate: null,
          interest: null,
          apr: null,
          days: null,
          fromBalance: null,
          billsBefore: null,
          incomeBefore: null,
          lowestBalance: null,
          left: '50.0000',
          cards: [{ accountId: 'acc-3', accountName: 'CITI', amount: '250.0000' }],
        },
      ],
    };

    it('says where the shortfall came from, by account, and that it moves no money', async () => {
      const fixture = await render({ advice: ADVICE });

      expect(text(fixture)).toContain('£140.00 more than planned came out of Riverbank Checking.');
      expect(text(fixture)).toContain('You could cover it from Ally Savings');
      expect(text(fixture)).toContain('No money has moved for it.');
      expect(text(fixture)).toContain('Nothing here moves money.');
    });

    it('lists the tips and dismisses one for the household', async () => {
      const fixture = await render({ advice: ADVICE });
      adviceService.dismiss.mockReturnValue(of(undefined));

      expect(text(fixture)).toContain('Your card spending outside your plan (£250.00)');
      buttonNamedOrNull(root(fixture), /^\s*Dismiss\s*$/)?.click();
      await settle(fixture);

      expect(adviceService.dismiss).toHaveBeenCalledWith('card-spending:2026-08');
      expect(text(fixture)).toContain('Tip dismissed.');
    });

    it('offers a viewer the tips and no Dismiss', async () => {
      const fixture = await render({ advice: ADVICE, role: 'VIEWER' });

      expect(text(fixture)).toContain('Your card spending outside your plan');
      expect(buttonNamedOrNull(root(fixture), /Dismiss/)).toBeNull();
    });

    it('reads the page as before when the tips cannot be read', async () => {
      const fixture = await render({ advice: 'fails' });

      expect(root(fixture).querySelector('#tips-heading')).toBeNull();
      expect(text(fixture)).toContain('short this month');
    });
  });

  describe('Needs you’s bill question under Still to pay (kind 1)', () => {
    const ask = (billId: string, dueDate: string | null) => ({
      id: 'q1',
      reason: 'OUT_OF_RANGE',
      transactionId: 't1',
      date: '2026-08-14',
      amount: '-1250.0000',
      payeeName: 'LANDLORD LTD',
      accountName: 'Current',
      choices: [
        {
          billId,
          billName: 'Rent',
          dueDate,
          low: '1200.0000',
          high: '1200.0000',
          amountVaries: false,
        },
      ],
    });
    const inbox = (asks: object[]) => ({
      marked: [],
      asks,
      asksTotal: asks.length,
      currency: 'GBP',
    });
    const http = () => TestBed.inject(HttpTestingController);
    const asked = (fixture: ComponentFixture<BillsPageComponent>): HTMLElement | null =>
      root(fixture).querySelector('[data-testid="bill-asks"]');

    it('asks about a bill still to pay under the list, and marks it paid with the bank’s charge', async () => {
      const fixture = await render({ bills: [RENT] });
      http()
        .expectOne('/api/bill-matches')
        .flush(inbox([ask('b1', '2026-08-15')]));
      await settle(fixture);

      const card = asked(fixture);
      expect(card?.textContent).toContain('Rent');
      expect(card?.textContent).toContain('£1,250.00');
      buttonNamed(card!, /^\s*Mark paid/).click();
      await settle(fixture);

      const write = http().expectOne('/api/bill-matches/q1/mark-paid');
      expect(write.request.method).toBe('POST');
      expect(write.request.body).toEqual(
        expect.objectContaining({ billId: 'b1', dueDate: '2026-08-15' }),
      );
      write.flush(null);
      await settle(fixture);
      http().expectOne('/api/bill-matches').flush(inbox([]));
      await settle(fixture);
      // The month is read again, so a paid Rent leaves Still to pay.
      expect(bills.list).toHaveBeenCalledTimes(2);
      expect(asked(fixture)).toBeNull();
    });

    it('leaves a question about any other bill to Needs you', async () => {
      const fixture = await render({ bills: [RENT] });
      http()
        .expectOne('/api/bill-matches')
        .flush(inbox([ask('b9', '2026-08-15'), ask('b1', null)]));
      await settle(fixture);

      expect(asked(fixture)).toBeNull();
    });

    it('shows a viewer the question and no answer', async () => {
      const fixture = await render({ bills: [RENT], role: 'VIEWER' });
      http()
        .expectOne('/api/bill-matches')
        .flush(inbox([ask('b1', '2026-08-15')]));
      await settle(fixture);

      expect(asked(fixture)?.textContent).toContain('Rent');
      expect(asked(fixture)?.querySelector('button')).toBeNull();
    });

    it('reads the page as before when the questions cannot be read', async () => {
      const fixture = await render({ bills: [RENT] });
      http().expectOne('/api/bill-matches').flush(null, { status: 404, statusText: 'Not Found' });
      await settle(fixture);

      expect(asked(fixture)).toBeNull();
      expect(text(fixture)).toContain('Rent');
    });
  });

  describe('Looks like a bill (#98)', () => {
    const card = (fixture: ComponentFixture<BillsPageComponent>): HTMLElement | null =>
      root(fixture).querySelector('section[aria-labelledby="suggest-heading"]');

    it('says adding it plans money and moves none, tied to the primary answer', async () => {
      const fixture = await render({ suggestions: [NETFLIX] });

      const note = card(fixture)?.querySelector('.inbox-note');
      expect(note?.textContent?.trim()).toBe('Adding it plans £15.49 monthly. No money moves.');
      const primary = buttonNamed(card(fixture)!, /Add it/);
      expect(primary.getAttribute('aria-describedby')).toContain(note!.id);
    });

    it('offers a steady charge with its amount, cadence, next date and where it was seen', async () => {
      const fixture = await render({ suggestions: [NETFLIX] });

      const offered = card(fixture)?.textContent ?? '';
      expect(offered).toContain('NETFLIX.COM');
      expect(offered).toContain('£15.49 monthly, next about 3 Oct 2026');
      expect(offered).toContain('Seen 3 times in Current');
    });

    it('shows no card when nothing looks like a bill', async () => {
      const fixture = await render({ suggestions: [] });

      expect(card(fixture)).toBeNull();
      expect(text(fixture)).not.toContain('Looks like a bill');
    });

    it('reads the page as before when the server has no suggestions to give', async () => {
      const fixture = await render({ suggestions: 'fails' });

      expect(card(fixture)).toBeNull();
      expect(text(fixture)).toContain('Rent');
      expect(text(fixture)).toContain('-£180.00');
      expect(text(fixture)).not.toContain('Something went wrong');
    });

    it('opens the bill form filled in from the charge, and saves nothing until Save', async () => {
      const fixture = await render({ suggestions: [NETFLIX], accounts: [CURRENT] });

      buttonNamed(card(fixture)!, /Add it/).click();
      await settle(fixture);

      expect(field(fixture, '#bill-name')?.value).toBe('NETFLIX.COM');
      expect(field(fixture, '#bill-amount')?.value).toBe('15.49');
      expect(field(fixture, '#bill-paid-from')?.value).toBe('a1');
      expect(field(fixture, '#bill-day-of-month')?.value).toBe('3');
      expect(bills.create).not.toHaveBeenCalled();
      expect(bills.linkSuggestion).not.toHaveBeenCalled();
    });

    it('links the charge to the bill it saves, so it is not offered again', async () => {
      const fixture = await render({ suggestions: [NETFLIX], accounts: [CURRENT] });
      bills.create.mockReturnValue(of({ ...RENT, id: 'b9', name: 'NETFLIX.COM' }));
      bills.linkSuggestion.mockReturnValue(of(undefined));
      buttonNamed(card(fixture)!, /Add it/).click();
      await settle(fixture);

      buttonNamed(root(fixture).querySelector('dialog')!, /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(bills.create).toHaveBeenCalledWith(
        expect.objectContaining({
          name: 'NETFLIX.COM',
          expectedAmount: '15.49',
          paidFromAccountId: 'a1',
          schedule: { kind: 'MONTHLY', dayOfMonth: 3 },
        }),
      );
      expect(bills.linkSuggestion).toHaveBeenCalledWith('p1', 'a1', 'b9');
    });

    it('saves what the person typed over the filled-in values', async () => {
      const fixture = await render({ suggestions: [NETFLIX], accounts: [CURRENT] });
      bills.create.mockReturnValue(of({ ...RENT, id: 'b9', name: 'Netflix' }));
      bills.linkSuggestion.mockReturnValue(of(undefined));
      buttonNamed(card(fixture)!, /Add it/).click();
      await settle(fixture);

      enter(fixture, '#bill-name', 'Netflix');
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('dialog')!, /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(bills.create).toHaveBeenCalledWith(expect.objectContaining({ name: 'Netflix' }));
    });

    it('keeps the saved bill when linking the charge to it is refused', async () => {
      const fixture = await render({ suggestions: [NETFLIX], accounts: [CURRENT] });
      bills.create.mockReturnValue(of({ ...RENT, id: 'b9', name: 'NETFLIX.COM' }));
      bills.linkSuggestion.mockReturnValue(throwError(() => apiError(409, 'conflict')));
      buttonNamed(card(fixture)!, /Add it/).click();
      await settle(fixture);

      buttonNamed(root(fixture).querySelector('dialog')!, /^\s*Save\s*$/).click();
      await settle(fixture);

      expect(root(fixture).querySelector('dialog')).toBeNull();
      expect(text(fixture)).toContain('Bill added.');
    });

    it('remembers Not a bill for the payee and says it will not be suggested again', async () => {
      const fixture = await render({ suggestions: [NETFLIX] });
      bills.dismissSuggestion.mockReturnValue(of(undefined));
      bills.suggestions.mockReturnValue(of(suggestionsPage([])));

      buttonNamed(card(fixture)!, /Not a bill/).click();
      await settle(fixture);

      expect(bills.dismissSuggestion).toHaveBeenCalledWith('p1');
      expect(card(fixture)?.textContent).toContain("NETFLIX.COM won't be suggested again.");
      expect(buttonNamedOrNull(card(fixture)!, /Add it/)).toBeNull();
    });

    it('offers the charge again after Undo on Not a bill', async () => {
      const fixture = await render({ suggestions: [NETFLIX] });
      bills.dismissSuggestion.mockReturnValue(of(undefined));
      bills.suggestions.mockReturnValue(of(suggestionsPage([])));
      buttonNamed(card(fixture)!, /Not a bill/).click();
      await settle(fixture);
      bills.undismissSuggestion.mockReturnValue(of(undefined));
      bills.suggestions.mockReturnValue(of(suggestionsPage([NETFLIX])));

      buttonNamed(card(fixture)!, /Undo/).click();
      await settle(fixture);

      expect(bills.undismissSuggestion).toHaveBeenCalledWith('p1');
      expect(card(fixture)?.textContent).not.toContain("won't be suggested again");
      expect(buttonNamedOrNull(card(fixture)!, /Add it/)).not.toBeNull();
    });

    it('links the charge to a bill the household already has', async () => {
      const fixture = await render({ suggestions: [NETFLIX], bills: [RENT] });
      bills.linkSuggestion.mockReturnValue(of(undefined));
      buttonNamed(card(fixture)!, /Already have it/).click();
      await settle(fixture);
      const which = root(fixture).querySelector<HTMLSelectElement>('#suggest-link-bill')!;
      which.value = 'b1';
      which.dispatchEvent(new Event('change'));
      await settle(fixture);

      buttonNamed(card(fixture)!, /Link it/).click();
      await settle(fixture);

      expect(bills.linkSuggestion).toHaveBeenCalledWith('p1', 'a1', 'b1');
      expect(text(fixture)).toContain('Linked. Its charges now count toward that bill.');
    });

    it('answers as the inbox card does: two answers, then Not a bill as a text button', async () => {
      const fixture = await render({ suggestions: [NETFLIX], bills: [RENT] });
      const item = card(fixture)!.querySelector<HTMLElement>('li[app-inbox-item]')!;

      const answers = Array.from(item.querySelectorAll('.cluster button')).map((b) =>
        b.textContent?.trim(),
      );
      expect(answers).toEqual(['Add it', 'Already have it']);
      expect(buttonNamed(item, /Add it/).classList).toContain('btn-primary');
      expect(buttonNamed(item, /Not a bill/).classList).toContain('btn-ghost');
    });

    it('offers no Already have it while there is no bill to have', async () => {
      const fixture = await render({ suggestions: [NETFLIX], bills: [] });

      expect(buttonNamedOrNull(card(fixture)!, /Add it/)).not.toBeNull();
      expect(buttonNamedOrNull(card(fixture)!, /Already have it/)).toBeNull();
    });

    it('shows a viewer the suggestion and no way to answer it', async () => {
      const fixture = await render({ suggestions: [NETFLIX], role: 'VIEWER' });

      expect(card(fixture)?.textContent).toContain('NETFLIX.COM');
      expect(buttonNamedOrNull(card(fixture)!, /Add it|Already have it|Not a bill/)).toBeNull();
    });
  });

  // ------------------------------------------------------------ Save up for a bill (#212)

  describe('saving up for a bill (#212)', () => {
    const SAVINGS: Account = { ...CURRENT, id: 'a2', name: 'Savings', type: 'SAVINGS' };
    const CARD: Account = { ...CURRENT, id: 'a3', name: 'Visa', type: 'CREDIT_CARD' };
    const SIX_MONTHS: Schedule = {
      kind: 'EVERY_N_MONTHS',
      dayOfMonth: null,
      month: null,
      dayOfWeek: null,
      anchorDate: '2026-12-15',
      everyMonths: 6,
    };
    const SAVING = {
      accountId: 'a2',
      accountName: 'Savings',
      accountArchived: false,
      monthly: '100.0000',
      setAside: '0.0000',
      toSetAside: '100.0000',
      saved: '300.0000',
      target: '600.0000',
      dueOn: '2026-12-15',
      behind: '0.0000',
      paidThisCycle: false,
      dueThisMonth: false,
      counts: '100.0000',
      covered: '300.0000',
      open: true,
    };
    const INSURANCE: Bill = {
      ...RENT,
      ...REMEMBERED,
      id: 'b9',
      name: 'Car insurance',
      expectedAmount: '600.0000',
      schedule: SIX_MONTHS,
      occurrences: [],
      saveUp: SAVING,
    };

    const savingCard = (fixture: ComponentFixture<BillsPageComponent>) =>
      root(fixture).querySelector<HTMLElement>('[data-testid="saving-up"]');

    it('reads exactly as before on an older server: no card, no switch', async () => {
      const older: Bill = { ...INSURANCE };
      delete older.saveUp;
      const fixture = await render({ bills: [older], accounts: [CURRENT, SAVINGS] });

      expect(savingCard(fixture)).toBeNull();
      expect(text(fixture)).not.toContain('Saving up');
      buttonNamed(root(fixture), /Add a bill/).click();
      await settle(fixture);
      expect(root(fixture).querySelector('#bill-save-up')).toBeNull();
    });

    it('lists the bill once, in Saving up, with one short line and Set aside', async () => {
      const fixture = await render({ bills: [INSURANCE], accounts: [CURRENT, SAVINGS] });

      const card = savingCard(fixture)!;
      expect(card.textContent).toContain('Car insurance');
      expect(card.textContent).toContain('Saving £100.00/mo · £300.00 of £600.00');
      expect(card.textContent).toContain('Due 15 Dec 2026');
      expect(buttonNamed(card, /Set aside/)).toBeTruthy();
      // Not listed a second time under Not due this month.
      const notDue = root(fixture).querySelector('[aria-labelledby="not-due-heading"]');
      expect(notDue?.textContent ?? '').not.toContain('Car insurance');
    });

    it('says when it is behind, and shows Set aside done once the share is moved', async () => {
      const behind = await render({
        bills: [{ ...INSURANCE, saveUp: { ...SAVING, behind: '45.0000' } }],
        accounts: [CURRENT, SAVINGS],
      });
      expect(savingCard(behind)!.textContent).toContain('£45.00 behind');

      const done = await render({
        bills: [{ ...INSURANCE, saveUp: { ...SAVING, setAside: '100.0000', toSetAside: '0' } }],
        accounts: [CURRENT, SAVINGS],
      });
      const card = savingCard(done)!;
      expect(buttonNamedOrNull(card, /Set aside/)).toBeNull();
      expect(card.querySelector('app-chip')?.textContent).toContain('Set aside');
    });

    it('reads Paid · saving again from the month after, once this cycle is paid', async () => {
      const fixture = await render({
        bills: [{ ...INSURANCE, saveUp: { ...SAVING, paidThisCycle: true, toSetAside: '0' } }],
        accounts: [CURRENT, SAVINGS],
      });
      expect(savingCard(fixture)!.textContent).toContain('Paid · saving again from January');
    });

    it('sets this month’s share aside from the bill’s own account', async () => {
      const fixture = await render({ bills: [INSURANCE], accounts: [CURRENT, SAVINGS, CARD] });
      bills.setAside.mockReturnValue(of({ id: 's1' }));
      buttonNamed(savingCard(fixture)!, /Set aside/).click();
      await settle(fixture);

      const amount = root(fixture).querySelector<HTMLInputElement>('#set-aside-amount')!;
      expect(amount.value).toBe('100');
      const from = Array.from(
        root(fixture).querySelectorAll<HTMLOptionElement>('#set-aside-from option'),
      ).map((option) => option.textContent?.trim());
      // Never a card.
      expect(from).toEqual(['Current', 'Savings']);
      root(fixture)
        .querySelector<HTMLFormElement>('app-set-aside-dialog form')!
        .dispatchEvent(new Event('submit'));
      await settle(fixture);

      expect(bills.setAside).toHaveBeenCalledWith(
        'b9',
        expect.objectContaining({ amount: '100', fromAccountId: 'a1' }),
      );
      expect(text(fixture)).toContain('Set aside.');
    });

    it('offers a viewer every figure and no Set aside', async () => {
      const fixture = await render({
        role: 'VIEWER',
        bills: [INSURANCE],
        accounts: [CURRENT, SAVINGS],
      });
      expect(savingCard(fixture)!.textContent).toContain('£300.00 of £600.00');
      expect(buttonNamedOrNull(savingCard(fixture)!, /Set aside/)).toBeNull();
    });

    it('offers Link it only money that came into Savings, never a row of zero', async () => {
      const fixture = await render({ bills: [INSURANCE], accounts: [CURRENT, SAVINGS] });
      buttonNamed(savingCard(fixture)!, /Set aside/).click();
      await settle(fixture);
      buttonNamed(root(fixture).querySelector('app-set-aside-dialog')!, /Link it/).click();
      await settle(fixture);

      const row = (id: string, payeeName: string, amount: string): Transaction => ({
        id,
        accountId: 'a2',
        accountName: 'Savings',
        date: '2026-08-10',
        amount,
        currency: 'GBP',
        payeeId: null,
        payeeName,
        categoryId: null,
        categoryParentName: null,
        categoryName: null,
        note: null,
        status: 'CLEARED',
        transfer: true,
        transferGroupId: `g-${id}`,
        createdAt: '2026-08-10T09:00:00Z',
        updatedAt: '2026-08-10T09:00:00Z',
        version: 0,
      });
      const ledger = TestBed.inject(HttpTestingController).expectOne(
        (one) => one.url === '/api/transactions',
      );
      expect(ledger.request.params.get('accountId')).toBe('a2');
      ledger.flush({
        content: [
          row('t1', 'Transfer from Current', '100.0000'),
          row('t2', 'Nothing at all', '0.0000'),
          row('t3', 'Transfer to Current', '-50.0000'),
        ],
        page: 0,
        size: 50,
        totalElements: 3,
        totalPages: 1,
      });
      await settle(fixture);

      const offered = Array.from(
        root(fixture).querySelectorAll<HTMLInputElement>('input[name="set-aside-row"]'),
      ).map((radio) => radio.value);
      expect(offered).toEqual(['t1']);
    });

    it('asks on Mark paid, with Also move what the fund covers, ticked', async () => {
      const dueNow: Bill = {
        ...INSURANCE,
        occurrences: [due({ billId: 'b9', dueDate: '2026-08-15', expectedAmount: '600.0000' })],
        saveUp: { ...SAVING, dueThisMonth: true, covered: '500.0000' },
      };
      const fixture = await render({ bills: [dueNow], accounts: [CURRENT, SAVINGS] });
      bills.record.mockReturnValue(of(due({ billId: 'b9', status: 'PAID' })));
      buttonNamed(root(fixture), /Mark paid/).click();
      await settle(fixture);

      const move = root(fixture).querySelector<HTMLInputElement>('#mark-paid-move')!;
      expect(move.checked).toBe(true);
      expect(move.closest('label')?.textContent).toContain('Also move £500.00 from Savings');
      root(fixture)
        .querySelector<HTMLFormElement>('app-mark-paid-dialog form')!
        .dispatchEvent(new Event('submit'));
      await settle(fixture);
      expect(bills.record).toHaveBeenCalledWith(
        'b9',
        '2026-08-15',
        expect.objectContaining({ paidFromAccountId: 'a1', moveFromSavings: true }),
      );
    });

    it('offers Move from Savings on a payment from another account that moved nothing', async () => {
      const paid: Bill = {
        ...INSURANCE,
        occurrences: [
          due({
            billId: 'b9',
            dueDate: '2026-08-15',
            expectedAmount: '600.0000',
            status: 'PAID',
            actualAmount: '600.0000',
            paidDate: '2026-08-15',
            paidFromAccountId: 'a1',
            paidFromAccountName: 'Current',
            recorded: true,
            version: 1,
            fundCovered: '600.0000',
          }),
        ],
        saveUp: { ...SAVING, paidThisCycle: true, toSetAside: '0' },
      };
      const fixture = await render({ bills: [paid], accounts: [CURRENT, SAVINGS] });
      bills.moveFromSavings.mockReturnValue(of(paid.occurrences[0]));
      buttonNamed(root(fixture), /Move £600.00 from Savings/).click();
      await settle(fixture);
      expect(bills.moveFromSavings).toHaveBeenCalledWith('b9', '2026-08-15');

      const moved = await render({
        bills: [
          {
            ...paid,
            occurrences: [{ ...paid.occurrences[0], fundMoveTransactionId: 't9' }],
          },
        ],
        accounts: [CURRENT, SAVINGS],
      });
      expect(buttonNamedOrNull(root(moved), /from Savings/)).toBeNull();
    });

    describe('the bank’s transfer to link (N8)', () => {
      const TRANSFER = { transactionId: 't5', date: '2026-08-14', amount: '500.0000' };
      const dueNow = (bankTransferToLink?: typeof TRANSFER): Bill => ({
        ...INSURANCE,
        occurrences: [
          {
            ...due({ billId: 'b9', dueDate: '2026-08-15', expectedAmount: '600.0000' }),
            ...(bankTransferToLink ? { bankTransferToLink } : {}),
          },
        ],
        saveUp: { ...SAVING, dueThisMonth: true, covered: '500.0000' },
      });
      const paidRow = (bankTransferToLink?: typeof TRANSFER): Bill => ({
        ...INSURANCE,
        occurrences: [
          {
            ...due({
              billId: 'b9',
              dueDate: '2026-08-15',
              expectedAmount: '600.0000',
              status: 'PAID',
              actualAmount: '600.0000',
              paidDate: '2026-08-15',
              paidFromAccountId: 'a1',
              paidFromAccountName: 'Current',
              recorded: true,
              version: 1,
              fundCovered: '500.0000',
            }),
            ...(bankTransferToLink ? { bankTransferToLink } : {}),
          },
        ],
        saveUp: { ...SAVING, paidThisCycle: true, toSetAside: '0' },
      });
      const moveLine = (fixture: ComponentFixture<BillsPageComponent>) =>
        root(fixture).querySelector('#mark-paid-move')?.closest('label')?.textContent?.trim();

      it('reads Link the bank’s transfer on Mark paid, from the bill’s own account', async () => {
        const fixture = await render({ bills: [dueNow(TRANSFER)], accounts: [CURRENT, SAVINGS] });
        bills.record.mockReturnValue(of(due({ billId: 'b9', status: 'PAID' })));
        buttonNamed(root(fixture), /Mark paid/).click();
        await settle(fixture);

        expect(moveLine(fixture)).toBe("Link the bank's transfer from Savings");
        root(fixture)
          .querySelector<HTMLFormElement>('app-mark-paid-dialog form')!
          .dispatchEvent(new Event('submit'));
        await settle(fixture);
        expect(bills.record).toHaveBeenCalledWith(
          'b9',
          '2026-08-15',
          expect.objectContaining({ paidFromAccountId: 'a1', moveFromSavings: true }),
        );
      });

      it('reads Also move on Mark paid with none to link', async () => {
        const fixture = await render({ bills: [dueNow()], accounts: [CURRENT, SAVINGS] });
        buttonNamed(root(fixture), /Mark paid/).click();
        await settle(fixture);
        expect(moveLine(fixture)).toBe('Also move £500.00 from Savings');
      });

      it('offers Link the bank’s transfer on a paid row, and links that one', async () => {
        const paid = paidRow(TRANSFER);
        const fixture = await render({ bills: [paid], accounts: [CURRENT, SAVINGS] });
        bills.moveFromSavings.mockReturnValue(of(paid.occurrences[0]));
        expect(buttonNamedOrNull(root(fixture), /Move £500.00 from Savings/)).toBeNull();
        buttonNamed(root(fixture), /Link the bank's transfer/).click();
        await settle(fixture);
        expect(bills.moveFromSavings).toHaveBeenCalledWith('b9', '2026-08-15', 't5');
        expect(text(fixture)).toContain("Linked the bank's transfer from savings.");
      });

      it('offers Move from Savings on a paid row with none to link', async () => {
        const fixture = await render({ bills: [paidRow()], accounts: [CURRENT, SAVINGS] });
        expect(buttonNamed(root(fixture), /Move £500.00 from Savings/)).toBeTruthy();
        expect(buttonNamedOrNull(root(fixture), /Link the bank's transfer/)).toBeNull();
      });

      it('offers a viewer neither Move nor Link on a paid row, whichever it would be', async () => {
        for (const paid of [paidRow(), paidRow(TRANSFER)]) {
          const fixture = await render({
            role: 'VIEWER',
            bills: [paid],
            accounts: [CURRENT, SAVINGS],
          });
          expect(text(fixture)).toContain('Car insurance');
          expect(buttonNamedOrNull(root(fixture), /from Savings/)).toBeNull();
          expect(buttonNamedOrNull(root(fixture), /Link the bank's transfer/)).toBeNull();
        }
      });
    });
  });
});
