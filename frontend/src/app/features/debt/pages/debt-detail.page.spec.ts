import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  Router,
  ParamMap,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { HouseholdRole } from '../../../core/auth.models';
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
import { AccountsService } from '../../accounts/data/accounts.service';
import { Asset } from '../../assets/data/asset.models';
import { AssetsService } from '../../assets/data/assets.service';
import { BillsService } from '../../bills/data/bills.service';
import { Debt, DebtDetail, DebtPayment, Schedule, SeriesPoint } from '../data/debt.models';
import { DebtTermsRow, KeptBalance } from '../data/debt-history.models';
import { DebtTabService } from '../data/debt-tab.service';
import { DebtsService } from '../data/debts.service';
import { PlannedExtra } from '../data/planned-extra.models';
import { currentPeriod, shiftPeriod } from '../../../core/period';
import { extra } from '../../../testing/planned-extras';
import { PlannedExtrasService } from '../data/planned-extras.service';
import { DebtDetailPage } from './debt-detail.page';

/** The designs' card: an entered rate, a solved horizon, and a payment the plan assigned. */
const VISA: Debt = {
  id: 'deb-0001',
  name: 'Visa',
  kind: 'CREDIT_CARD',
  type: 'CREDIT_CARD',
  servicer: 'Northbank',
  currency: 'GBP',
  balance: '6180.0000',
  balanceSource: 'CONFIRMED',
  balanceAsOf: '2026-08-20',
  estimatedMonths: 0,
  balanceStale: false,
  anchorBalance: '6180.0000',
  anchorDate: '2026-08-20',
  apr: '22.900',
  aprSource: 'ENTERED',
  aprDerivable: true,
  minimumPayment: '185.0000',
  originalBalance: '10650.0000',
  paidOffSoFar: '4470.0000',
  progressPercent: '42.0',
  payment: '445.0000',
  paymentSource: 'FROM_PLAN',
  monthsLeft: 17,
  payoffMonth: '2027-12',
  horizonSource: 'SOLVED',
  totalInterestLeft: '1069.3600',
  projectionReason: null,
  rung: 1,
  planMinimum: '185.0000',
  planExtra: '260.0000',
  accountId: null,
  billId: null,
  customOrder: null,
  archived: false,
  paidOffAt: null,
  paymentCount: 7,
  version: 1,
};

const CAR: Debt = { ...VISA, id: 'deb-0002', name: 'Car loan', rung: 2, paymentCount: 0 };

/**
 * A point is what is still owed at the **start** of that month, so the first point at zero is the
 * month *after* the debt cleared — which is why the pace line's last point is 2028-01 for a debt
 * whose `payoffMonth` is 2027-12. The fixtures from the real backend have exactly this shape.
 */
const PACE: SeriesPoint[] = [
  { month: '2026-08', balance: '6180.0000' },
  { month: '2027-04', balance: '3000.0000' },
  { month: '2028-01', balance: '0.0000' },
];

const AT_MINIMUM: SeriesPoint[] = [
  { month: '2026-08', balance: '6180.0000' },
  { month: '2028-11', balance: '4000.0000' },
  { month: '2031-02', balance: '0.0000' },
];

function detailOf(debt: Debt, over: Partial<DebtDetail> = {}): DebtDetail {
  return {
    debt,
    pace: PACE,
    atMinimum: AT_MINIMUM,
    seriesMonthStride: 1,
    atMinimumIsTheSameLine: false,
    ...over,
  };
}

/** A mortgage's escrow from the start, and a rise scheduled for January 2027. */
const FIRST_TERMS: DebtTermsRow = {
  id: 'tr0',
  effectiveMonth: null,
  apr: '22.900',
  minimumPayment: '185.0000',
  payment: null,
  monthsLeft: null,
  payoffMonth: null,
  originalTermMonths: null,
  escrowPerPayment: '600.0000',
  insurancePerPayment: null,
  feesPerPayment: null,
  extraPerMonth: null,
  currency: 'GBP',
};
const ESCROW_RISE: DebtTermsRow = {
  ...FIRST_TERMS,
  id: 'tr1',
  effectiveMonth: '2027-01',
  escrowPerPayment: '650.0000',
};

const LOGGED: DebtPayment = {
  id: 'pay-1',
  debtId: 'deb-0001',
  paidDate: '2026-08-20',
  currency: 'GBP',
  amount: '445.0000',
  interest: '123.7300',
  principal: '321.2700',
  balanceAfter: '6162.6200',
  provenance: 'USER_LOGGED',
  transactionId: null,
  billOccurrenceId: null,
  paidFromAccountId: 'acc-1',
  note: null,
  version: 0,
};

const CORRECTION: DebtPayment = {
  ...LOGGED,
  id: 'pay-2',
  amount: '23.9900',
  interest: '0.0000',
  principal: '23.9900',
  balanceAfter: '6180.0000',
  provenance: 'STATEMENT_CORRECTION',
  paidFromAccountId: null,
  note: 'Statement from Northbank',
};

/** What the server says $445 would record — built by the same code as logging. */
const PREVIEW = {
  currency: 'GBP',
  interest: '117.9400',
  principal: '327.0600',
  balanceBefore: '6180.0000',
  balanceAfter: '5852.9400',
};

const ACCOUNT = {
  id: 'acc-1',
  name: 'Everyday Checking',
  lastFour: null,
  type: 'CHECKING',
  currency: 'GBP',
  openingBalance: '0.0000',
  balance: '0.0000',
  archived: false,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  version: 0,
};

describe('DebtDetailPage', () => {
  let auth: FakeAuth;
  let tabs: BehaviorSubject<ParamMap>;
  let navigate: ReturnType<typeof vi.spyOn>;
  const debtsService = {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    archive: vi.fn(),
    unarchive: vi.fn(),
    confirmBalance: vi.fn(),
    payments: vi.fn(),
    schedule: vi.fn(),
    previewPayment: vi.fn(),
    logPayment: vi.fn(),
    correctPayment: vi.fn(),
    removePayment: vi.fn(),
    keptBalances: vi.fn(),
    addPastBalance: vi.fn(),
    removePastBalance: vi.fn(),
    termsHistory: vi.fn(),
    removeTerms: vi.fn(),
    followCard: vi.fn(),
  };
  const plannedExtrasService = { list: vi.fn(), create: vi.fn(), update: vi.fn(), remove: vi.fn() };
  const accountsService = { list: vi.fn() };
  const billsService = { list: vi.fn() };
  const assetsService = { securing: vi.fn() };

  async function render(
    options: {
      secured?: Asset;
      role?: HouseholdRole;
      detail?: DebtDetail;
      payments?: readonly DebtPayment[];
      schedule?: Schedule | null;
      siblings?: readonly Debt[];
      route?: { paramMap: BehaviorSubject<Map<string, string>> };
      tab?: string;
      /** The kept balances; absent is a server a release behind, which answers 404. */
      kept?: readonly KeptBalance[];
      /** The terms history, oldest first; absent is a server a release behind, which answers 404. */
      terms?: readonly DebtTermsRow[];
      /** The planned extras the server lists, for any filter; `null` is a server a release behind. */
      extras?: readonly PlannedExtra[] | null;
      /** The URL's query parameters besides `tab`. */
      query?: Record<string, string>;
      /** The household's accounts; one checking account when absent. */
      accounts?: readonly unknown[];
    } = {},
  ): Promise<ComponentFixture<DebtDetailPage>> {
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
    });
    for (const fn of [
      ...Object.values(debtsService),
      ...Object.values(plannedExtrasService),
      accountsService.list,
      billsService.list,
    ]) {
      fn.mockReset();
    }
    const extras = options.extras === undefined ? [] : options.extras;
    plannedExtrasService.list.mockImplementation(
      (filter: { debtId?: string; from?: string } = {}) =>
        extras === null
          ? throwError(() => ({ status: 404 }))
          : of({
              content: extras.filter(
                (row) =>
                  (filter.debtId === undefined || row.debtId === filter.debtId) &&
                  (filter.from === undefined || row.month >= filter.from),
              ),
              page: 0,
              size: 100,
              totalElements: extras.length,
              totalPages: 1,
            }),
    );

    const payments = options.payments ?? [LOGGED, CORRECTION];
    debtsService.previewPayment.mockReturnValue(of(PREVIEW));
    debtsService.keptBalances.mockReturnValue(
      options.kept
        ? of({
            content: [...options.kept],
            page: 0,
            size: 50,
            totalElements: options.kept.length,
            totalPages: 1,
          })
        : throwError(() => ({ status: 404 })),
    );
    debtsService.termsHistory.mockReturnValue(
      options.terms ? of([...options.terms]) : throwError(() => ({ status: 404 })),
    );
    debtsService.schedule.mockReturnValue(of(options.schedule ?? null));
    debtsService.get.mockReturnValue(of(options.detail ?? detailOf(VISA)));
    debtsService.payments.mockReturnValue(
      of({
        content: [...payments],
        page: 0,
        size: 50,
        totalElements: payments.length,
        totalPages: 1,
      }),
    );
    debtsService.list.mockReturnValue(
      of({
        debts: [...(options.siblings ?? [VISA, CAR])],
        strategy: 'AVALANCHE',
        currency: 'GBP',
        owed: '16830.0000',
        debtMinimums: '527.0000',
        debtCount: 2,
      }),
    );
    const accounts = options.accounts ?? [ACCOUNT];
    accountsService.list.mockReturnValue(
      of({ content: [...accounts], page: 0, size: 200, totalElements: 1, totalPages: 1 }),
    );
    billsService.list.mockReturnValue(
      of({ content: [], total: '0', outstanding: '0', overdue: '0', currency: 'GBP' }),
    );
    const secured = options.secured ? [options.secured] : [];
    assetsService.securing.mockReturnValue(
      of({ content: secured, page: 0, size: 1, totalElements: secured.length, totalPages: 1 }),
    );

    // The URL's query string, as the page reads it. Selecting a tab navigates; the fake router
    // below writes the result back here the way the real one would.
    tabs = new BehaviorSubject(
      convertToParamMap({ ...(options.tab ? { tab: options.tab } : {}), ...options.query }),
    );

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: DebtsService, useValue: debtsService },
        { provide: PlannedExtrasService, useValue: plannedExtrasService },
        { provide: AccountsService, useValue: accountsService },
        { provide: BillsService, useValue: billsService },
        { provide: AssetsService, useValue: assetsService },
        {
          provide: ActivatedRoute,
          useValue: {
            ...(options.route ?? { paramMap: of(new Map([['id', 'deb-0001']])) }),
            queryParamMap: tabs,
          } as unknown as ActivatedRoute,
        },
      ],
    });
    navigate = vi
      .spyOn(TestBed.inject(Router), 'navigate')
      .mockImplementation((_commands, extras) => {
        tabs.next(convertToParamMap({ tab: String(extras?.queryParams?.['tab']) }));
        return Promise.resolve(true);
      });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(DebtDetailPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<DebtDetailPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Selects a tab the way a person does: by clicking it. */
  async function openTab(fixture: ComponentFixture<DebtDetailPage>, name: string): Promise<void> {
    const tab = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('[role="tab"]'),
    ).find((one) => one.textContent?.trim() === name);
    if (!tab) {
      throw new Error(`no tab named ${name}`);
    }
    tab.click();
    await settle(fixture);
  }

  const cellFor = (fixture: ComponentFixture<DebtDetailPage>, label: string): HTMLElement => {
    const found = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('.term'),
    ).find((term) => term.querySelector('dt')?.textContent?.trim() === label);
    if (!found) {
      throw new Error(`no term cell labelled ${label}`);
    }
    return found;
  };

  const termLabels = (fixture: ComponentFixture<DebtDetailPage>): string[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.term dt')).map(
      (dt) => dt.textContent?.trim() ?? '',
    );

  it('shows the schedule card first and Interest: before and after second', async () => {
    const fixture = await render({
      schedule: SCHEDULE,
      detail: detailOf(VISA, {
        interestSaved: {
          baselineInterest: '3000.0000',
          planInterest: '1000.0000',
          saved: '2000.0000',
          baselinePayoffMonth: '2031-02',
          planPayoffMonth: '2028-01',
          monthsSooner: 37,
          reason: null,
          excludedNoRate: 0,
        },
        beforeAfter: null,
      }),
    });
    await openTab(fixture, 'Schedule');

    const headings = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('section.card .card-title'),
    ).map((h) => h.textContent?.trim());
    const schedule = headings.indexOf('Schedule');
    const saved = headings.indexOf('Interest: before and after');
    expect(schedule).toBeGreaterThanOrEqual(0);
    expect(saved).toBeGreaterThan(schedule);
  });

  it('does not repeat Gone by in the loan terms', async () => {
    const fixture = await render();
    await openTab(fixture, 'Terms');
    expect(termLabels(fixture)).toEqual([
      'What it started at',
      'Balance now',
      'Annual rate',
      'Minimum payment',
      'What you are paying',
      'Months left',
      'Interest still to come',
    ]);
  });

  it('states the equity in the asset this debt secures, from the server’s figures', async () => {
    const fixture = await render({
      secured: {
        id: 'ast-0001',
        name: 'Home',
        kind: 'PROPERTY',
        currency: 'GBP',
        valuation: 'MANUAL',
        value: '410000.0000',
        valueAsOf: '2026-11-02',
        metal: null,
        quantity: null,
        unit: null,
        purity: null,
        price: null,
        debtId: 'deb-0001',
        debtName: 'Mortgage',
        debtBalance: '268000.0000',
        debtCurrency: 'GBP',
        equity: '142000.0000',
        equityReason: null,
        note: null,
        createdAt: '2026-11-02T09:00:00Z',
        updatedAt: '2026-11-02T09:00:00Z',
        version: 1,
      },
    });

    expect(text(fixture)).toContain(
      'Home equity £142,000.00 · value £410,000.00, owed £268,000.00, updated November 2026',
    );
    expect(assetsService.securing).toHaveBeenCalledWith('deb-0001');
  });

  it('says nothing about equity for a debt no asset secures', async () => {
    const fixture = await render();

    expect(text(fixture)).not.toContain('equity');
  });

  it('tags what it worked out, names what the plan assigned, and leaves your own word unmarked', () => {
    // Three labels, not two. This is the whole point of the panel: a figure the app worked out
    // must never be mistaken for one the household asserted.
    return render().then(async (fixture) => {
      await openTab(fixture, 'Terms');
      expect(cellFor(fixture, 'Annual rate').querySelector('.tag')).toBeNull();
      expect(cellFor(fixture, 'Balance now').querySelector('.tag')).toBeNull();
      expect(cellFor(fixture, 'Minimum payment').querySelector('.tag')).toBeNull();

      expect(cellFor(fixture, 'Months left').querySelector('.tag')?.textContent).toContain(
        'Estimated',
      );
      // Gone by is not a Terms cell any more: the header and Overview carry it.
      expect(termLabels(fixture)).not.toContain('Gone by');
      expect(
        cellFor(fixture, 'Interest still to come').querySelector('.tag')?.textContent,
      ).toContain('Estimated');

      expect(cellFor(fixture, 'What you are paying').querySelector('.tag')?.textContent).toMatch(
        /from your plan/i,
      );
    });
  });

  it('counts the panel from the panel, so the count cannot drift from the cells', async () => {
    const fixture = await render();
    await openTab(fixture, 'Terms');

    // Entered: original balance, balance, rate, minimum. Solved: months left, interest. The
    // payment comes from the plan and is neither. The horizon is still counted through months left.
    expect(text(fixture)).toContain('4 entered · 2 estimated');
  });

  it('never marks the balance as solved, whatever else is', async () => {
    const fixture = await render();
    await openTab(fixture, 'Terms');

    expect(cellFor(fixture, 'Balance now').querySelector('.tag')).toBeNull();
    expect(text(fixture)).toContain('The balance only changes when you confirm it');
  });

  it('says a rate is not available rather than printing 0%, and tags it with nothing', async () => {
    const noRate: Debt = { ...VISA, apr: null, aprDerivable: false, aprSource: 'SOLVED' };
    const fixture = await render({ detail: detailOf(noRate) });
    await openTab(fixture, 'Terms');

    const cell = cellFor(fixture, 'Annual rate');
    expect(cell.textContent).toContain('Rate not available');
    // `Solved` means "this was worked out", and there is nothing here to have been worked out.
    expect(cell.querySelector('.tag')).toBeNull();
    expect(text(fixture)).not.toContain('0%');
  });

  it('asks for the rate instead of showing a saving worked out at 0%', async () => {
    const noRate: Debt = { ...VISA, apr: null, aprDerivable: false, aprSource: 'SOLVED' };
    const fixture = await render({
      detail: detailOf(noRate, {
        interestSaved: {
          baselineInterest: null,
          planInterest: null,
          saved: null,
          baselinePayoffMonth: null,
          planPayoffMonth: null,
          monthsSooner: null,
          reason: 'rate-unknown',
          excludedNoRate: 0,
        },
        beforeAfter: null,
      }),
    });

    await openTab(fixture, 'Schedule');
    expect(text(fixture)).toContain('Add the interest rate to see interest saved.');
    expect(text(fixture)).not.toContain('You save');
  });

  it('shows an absent starting balance as absent, not as zero', async () => {
    const fixture = await render({
      detail: detailOf({
        ...VISA,
        originalBalance: null,
        paidOffSoFar: null,
        progressPercent: null,
      }),
    });

    expect(text(fixture)).toContain('No starting balance recorded');
    expect(text(fixture)).not.toContain('0% of');
    await openTab(fixture, 'Terms');
    expect(cellFor(fixture, 'What it started at').textContent).toContain('Not recorded');
  });

  it('labels the second line as the comparison, not as the plan', async () => {
    const fixture = await render();

    // The at-minimum line is a projection of a payment the household is NOT making. It is the
    // figure deliberately kept off the plan page's "Clears" column.
    expect(text(fixture)).toContain('At the minimum — the comparison');
    expect(text(fixture)).toContain('kinder to the minimum than reality is');
  });

  it('says in months what the extra is buying, and invents no money saving', async () => {
    const fixture = await render();

    // Both ends read the same way — the month BEFORE the first zero — so the pace side comes back
    // as 2027-12, which is this debt's own `payoffMonth`, and the comparison as 2031-01. Naming
    // the months the series' last points carry would put both a month late.
    expect(text(fixture)).toContain('£260.00 extra buys 37 months');
    expect(text(fixture)).toContain('December 2027 instead of January 2031');
    // The money difference would be a subtraction of two interest totals, and the API carries
    // only one of them.
    expect(text(fixture)).not.toContain('saving');
  });

  it('draws one line and says nothing about the extra when the minimum IS the plan', async () => {
    const fixture = await render({
      detail: detailOf({ ...VISA, planExtra: '0.0000' }, { atMinimumIsTheSameLine: true }),
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('polyline')).toHaveLength(1);
    expect(text(fixture)).not.toContain('is buying you');
  });

  describe('the In your plan line', () => {
    const PLAN: SeriesPoint[] = [
      { month: '2026-08', balance: '6180.0000' },
      { month: '2027-02', balance: '3000.0000' },
      { month: '2027-09', balance: '0.0000' },
    ];

    it('draws a third line and its note when a planned extra reaches the debt', async () => {
      const fixture = await render({ detail: detailOf(VISA, { inYourPlan: PLAN }) });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelectorAll('polyline')).toHaveLength(3);
      expect(text(fixture)).toContain('In your plan, with planned extras');
      expect(text(fixture)).toContain('Gone by uses your regular £445.00 a month');
      // The accessible summary reads the line too.
      expect(root.innerHTML).toContain('In your plan, with planned extras: ');
    });

    it('draws nothing extra when it is empty', async () => {
      const fixture = await render({ detail: detailOf(VISA, { inYourPlan: [] }) });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelectorAll('polyline')).toHaveLength(2);
      expect(text(fixture)).not.toContain('In your plan');
    });

    it('draws nothing extra when an older server omits it', async () => {
      const fixture = await render();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelectorAll('polyline')).toHaveLength(2);
      expect(text(fixture)).not.toContain('In your plan');
    });
  });

  it('says how every payment got here, and tells a correction from a payment', async () => {
    const fixture = await render();
    await openTab(fixture, 'Payments');

    const shown = text(fixture);
    expect(shown).toContain('You logged it');
    expect(shown).toContain('Statement correction');
    expect(shown).toContain('1 you logged · 1 from a statement');
    // The split as it was recorded, not recomputed.
    expect(shown).toContain('£123.73');
    expect(shown).toContain('£321.27');
    expect(shown).toContain('£6,162.62');
    expect(shown).toContain('Paid from Everyday Checking');
  });

  it('shows the history in the order the server sent it, sorting nothing itself', async () => {
    // Two rows can share a date — a payment and the statement correction that followed it — and
    // only the server knows which came first. Re-sorting here by date would put them back in an
    // arbitrary order and "Balance after" would stop reconciling down from the headline.
    const older: DebtPayment = {
      ...LOGGED,
      id: 'pay-3',
      paidDate: '2026-07-20',
      amount: '440.0000',
    };
    const fixture = await render({ payments: [CORRECTION, LOGGED, older] });
    await openTab(fixture, 'Payments');

    const paid = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.history-table tbody tr'),
    ).map((row) => row.querySelector('td')?.textContent?.trim());
    // Newest first, and the same-day pair in the order the server chose — not the order a date
    // sort would leave them in, which for two equal dates is whatever the input happened to be.
    expect(paid).toEqual(['£23.99', '£445.00', '£440.00']);
  });

  it('explains an empty history rather than showing an empty table', async () => {
    const fixture = await render({ payments: [] });
    await openTab(fixture, 'Payments');

    expect(text(fixture)).toContain('Nothing recorded yet');
    expect((fixture.nativeElement as HTMLElement).querySelector('.history-table')).toBeNull();
  });

  it('gives a VIEWER every figure and not one control', async () => {
    const fixture = await render({ role: 'VIEWER' });
    const root = fixture.nativeElement as HTMLElement;

    expect(text(fixture)).toContain('£6,180.00');
    await openTab(fixture, 'Terms');
    expect(text(fixture)).toContain('22.9%');
    await openTab(fixture, 'Payments');
    expect(text(fixture)).toContain('You logged it');

    // Absent, not disabled-looking. The tabs are navigation, not controls that change anything.
    expect(
      Array.from(root.querySelectorAll('button:not([role="tab"]):not(.help-button)')).map((b) =>
        b.textContent?.trim(),
      ),
    ).toEqual([]);
  });

  it('logs a payment with what was paid, the date and the account it left', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.logPayment.mockReturnValue(of(LOGGED));

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    // Prefilled with what the plan puts against this debt, written the way somebody about to
    // edit it would write it: the same figure, without the wire's trailing zeros.
    expect(root.querySelector<HTMLInputElement>('#payment-amount')?.value).toBe('445');

    const account = root.querySelector<HTMLSelectElement>('#payment-account');
    account!.value = 'acc-1';
    account!.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(fixture);

    buttonNamed(root, 'Record it').click();
    await settle(fixture);

    expect(debtsService.logPayment).toHaveBeenCalledWith('deb-0001', {
      paidDate: expect.any(String),
      amount: '445',
      paidFromAccountId: 'acc-1',
      recordTransaction: true,
    });
  });

  it('sends the older body when Take it out of is unticked (#88)', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.logPayment.mockReturnValue(of(LOGGED));

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);
    const account = root.querySelector<HTMLSelectElement>('#payment-account');
    account!.value = 'acc-1';
    account!.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(fixture);
    expect(root.querySelector('#payment-take-from')?.parentElement?.textContent).toContain(
      'Take it out of Everyday Checking',
    );
    root.querySelector<HTMLInputElement>('#payment-take-from')!.click();
    await settle(fixture);
    buttonNamed(root, 'Record it').click();
    await settle(fixture);

    expect(debtsService.logPayment).toHaveBeenCalledWith('deb-0001', {
      paidDate: expect.any(String),
      amount: '445',
      paidFromAccountId: 'acc-1',
    });
  });

  it('says a recorded payment was taken out of its account (#88)', async () => {
    const fixture = await render({ payments: [{ ...LOGGED, recordedTransaction: true }] });
    await openTab(fixture, 'Payments');

    expect(text(fixture)).toContain('Taken out of Everyday Checking');
    expect(text(fixture)).not.toContain('Paid from Everyday Checking');
  });

  it('shows what the amount would record, asked of the server as the sheet opens', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    expect(debtsService.previewPayment).toHaveBeenCalledWith('deb-0001', {
      amount: '445',
      paidDate: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    });
    const sheet = root.querySelector('dialog');
    expect(sheet?.textContent).toContain(
      '£117.94 interest · £327.06 principal · balance after £5,852.94',
    );
  });

  it('says when the amount carries the month’s interest, and when it was already charged', async () => {
    // Interest is charged once per debt per month (ADR-0043). The server says which; the sheet
    // words it and works nothing out.
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.previewPayment.mockReturnValue(
      of({ ...PREVIEW, monthInterest: 'CARRIED', interestMonth: '2026-08' }),
    );

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    expect(root.querySelector('dialog')?.textContent).toContain(
      "Includes August 2026's interest of £117.94",
    );

    debtsService.previewPayment.mockReturnValue(
      of({
        ...PREVIEW,
        interest: '0.0000',
        principal: '495.0000',
        balanceAfter: '5685.0000',
        monthInterest: 'ALREADY_CARRIED',
        interestMonth: '2026-08',
      }),
    );
    buttonNamed(root, '£495.00').click();
    await settle(fixture);

    expect(root.querySelector('dialog')?.textContent).toContain(
      "No interest: August 2026's was charged on an earlier payment",
    );
  });

  it('asks again for the date chosen, so a back-dated payment is previewed for its own month', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);
    debtsService.previewPayment.mockClear();

    const date = root.querySelector<HTMLInputElement>('#payment-date')!;
    date.value = '2026-07-15';
    date.dispatchEvent(new Event('input', { bubbles: true }));
    await settle(fixture);

    // Interest is charged once per debt per month (ADR-0043): July's answer can differ from this
    // month's, so the server is asked about July.
    expect(debtsService.previewPayment).toHaveBeenCalledWith('deb-0001', {
      amount: '445',
      paidDate: '2026-07-15',
    });
  });

  it('offers fifty more only on the plan’s first rung, and no date after today', async () => {
    // An extra logged against a cheaper debt counts as paid this month and comes out of what the
    // first rung would have had (ADR-0043), so the sheet does not suggest one there.
    const fixture = await render({ detail: detailOf(CAR) });
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    const sheet = root.querySelector('dialog')!;
    expect(sheet.textContent).toContain('what is scheduled');
    expect(sheet.textContent).not.toContain('£495.00');
    const date = root.querySelector<HTMLInputElement>('#payment-date')!;
    expect(date.getAttribute('max')).toBe(date.value);
  });

  it('asks again, immediately, for a one-tap amount', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);
    debtsService.previewPayment.mockClear();

    buttonNamed(root, '£495.00').click();
    await settle(fixture);

    // Nobody is typing, so there is nothing to wait to settle.
    expect(debtsService.previewPayment).toHaveBeenCalledWith('deb-0001', {
      amount: '495',
      paidDate: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    });
  });

  it('waits for typing to settle before asking', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);
    debtsService.previewPayment.mockClear();

    type(root, '#payment-amount', '500.00');
    await settle(fixture);
    expect(debtsService.previewPayment).not.toHaveBeenCalled();

    await new Promise((resolve) => setTimeout(resolve, 450));
    await settle(fixture);
    expect(debtsService.previewPayment).toHaveBeenCalledWith('deb-0001', {
      amount: '500.00',
      paidDate: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    });
  });

  it('asks nothing about an amount it cannot read yet', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);
    debtsService.previewPayment.mockClear();

    // Mid-typing. A request the server would refuse would be reported as a failed preview.
    type(root, '#payment-amount', '4.');
    await new Promise((resolve) => setTimeout(resolve, 450));
    await settle(fixture);

    expect(debtsService.previewPayment).not.toHaveBeenCalled();
    expect(root.querySelector('dialog')?.textContent).not.toContain('interest ·');
  });

  it('ignores an answer that arrives after a newer question was asked', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    // The slow answer is about the old amount; the quick one is about what is in the field now.
    const slow = new Subject<typeof PREVIEW>();
    debtsService.previewPayment.mockReturnValueOnce(slow);
    type(root, '#payment-amount', '900.00');
    await new Promise((resolve) => setTimeout(resolve, 450));
    await settle(fixture);

    debtsService.previewPayment.mockReturnValue(
      of({ ...PREVIEW, interest: '1.0000', principal: '2.0000', balanceAfter: '3.0000' }),
    );
    buttonNamed(root, '£495.00').click();
    await settle(fixture);

    slow.next(PREVIEW);
    slow.complete();
    await settle(fixture);

    const sheet = root.querySelector('dialog');
    expect(sheet?.textContent).toContain('balance after £3.00');
    expect(sheet?.textContent).not.toContain('£5,852.94');
  });

  it('lets the payment be recorded when the preview is refused, and never invents a split', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.previewPayment.mockReturnValue(throwError(() => ({ status: 500 })));
    debtsService.logPayment.mockReturnValue(of(LOGGED));

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    const sheet = root.querySelector('dialog');
    expect(sheet?.textContent).toContain("Couldn't work out the split");
    // Not even as a fallback: having two implementations of the formula is what this avoids.
    expect(sheet?.textContent).not.toContain('interest ·');

    buttonNamed(root, 'Record it').click();
    await settle(fixture);

    expect(debtsService.logPayment).toHaveBeenCalled();
    // And the server's own figures, once it is recorded.
    expect(text(fixture)).toContain('£123.73 interest · £321.27 principal');
    expect(text(fixture)).toContain('Balance now £6,162.62');
  });

  it('treats a reply that is not a preview as no preview at all', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.previewPayment.mockReturnValue(of({ ok: true }));

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    // A body merely shaped like JSON would otherwise render as a split with blanks in it.
    const sheet = root.querySelector('dialog');
    expect(sheet?.textContent).toContain("Couldn't work out the split");
    expect(sheet?.textContent).not.toContain('interest ·');
  });

  it('offers what is scheduled and fifty more, and submits neither on its own', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.logPayment.mockReturnValue(of(LOGGED));

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    buttonNamed(root, '£495.00').click();
    await settle(fixture);

    expect(root.querySelector<HTMLInputElement>('#payment-amount')?.value).toBe('495');
    // Filling a field is not recording a payment.
    expect(debtsService.logPayment).not.toHaveBeenCalled();
  });

  it('keeps the sheet open with an explanation when a write is refused', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.logPayment.mockReturnValue(throwError(() => ({ status: 409 })));

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);
    buttonNamed(root, 'Record it').click();
    await settle(fixture);

    expect(root.querySelector('dialog')).not.toBeNull();
    expect(root.querySelector('dialog [role="alert"]')).not.toBeNull();
  });

  it('says a debt no bank keeps is kept by you, with Log a payment beside it (#174)', async () => {
    const fixture = await render();
    const line = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="debt-by-hand"]',
    );

    expect(line?.textContent).toContain('Kept by you, not your bank.');
    expect(line?.querySelector('button')?.textContent).toContain('Log a payment');
  });

  it('shows a viewer a debt kept by hand, with no Log a payment beside it (#174)', async () => {
    const fixture = await render({ role: 'VIEWER' });
    const line = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="debt-by-hand"]',
    );

    expect(line?.textContent).toContain('Kept by you, not your bank.');
    expect(line?.querySelector('button')).toBeNull();
  });

  it('says an estimate is one and what keeps it current, and a viewer gets no action', async () => {
    const estimated: Debt = { ...VISA, balanceSource: 'ESTIMATED', estimatedMonths: 3 };
    const fixture = await render({ detail: detailOf(estimated), role: 'VIEWER' });
    const line = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="debt-by-hand"]',
    );

    expect(line?.textContent).toContain('An estimate, kept by you.');
    expect(line?.querySelector('button')).toBeNull();
  });

  it('says nothing kept by hand for a debt its bank keeps', async () => {
    const linked: Debt = { ...VISA, balanceSource: 'LINKED_STATEMENT' };
    const fixture = await render({ detail: detailOf(linked) });

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="debt-by-hand"]'),
    ).toBeNull();
    expect(text(fixture)).toContain('Updated from your bank on');
  });

  it("says a bank-kept loan's figure day and the last check apart, a line each (#174)", async () => {
    const linked: Debt = {
      ...VISA,
      balanceSource: 'LINKED_STATEMENT',
      balanceAsOf: '2026-08-20',
      // A day that is neither the figure's nor today, so the check names its date.
      bankCheck: { checkedAt: '2026-08-22T15:12:00Z', failing: false },
    };
    const fixture = await render({ detail: detailOf(linked) });
    const lines = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('[data-testid="debt-bank-check"]'),
    ).map((line) => line.textContent?.trim());

    expect(lines).toHaveLength(2);
    expect(lines[0]).toContain("Your bank's latest figure is from");
    expect(lines[1]).toContain('Checked with your bank on');
    expect(text(fixture)).not.toContain('Updated from your bank on');
  });

  it("says plainly when a bank-kept loan's bank can't be reached (#174)", async () => {
    const linked: Debt = {
      ...VISA,
      balanceSource: 'LINKED_STATEMENT',
      bankCheck: { checkedAt: '2026-08-22T15:12:00Z', failing: true },
    };
    const fixture = await render({ detail: detailOf(linked) });

    expect(text(fixture)).toContain("Couldn't reach your bank since");
    expect(text(fixture)).not.toContain('Checked with your bank');
  });

  it('offers to confirm an estimate, saying what it assumed', async () => {
    const estimated: Debt = {
      ...VISA,
      balance: '9003.0000',
      balanceSource: 'ESTIMATED',
      estimatedMonths: 3,
      anchorBalance: '9254.0000',
      anchorDate: '2026-06-01',
    };
    const fixture = await render({ detail: detailOf(estimated) });
    const root = fixture.nativeElement as HTMLElement;
    debtsService.confirmBalance.mockReturnValue(of(detailOf(VISA)));

    expect(text(fixture)).toContain('estimated — not confirmed');
    buttonNamed(root, 'Confirm the balance').click();
    await settle(fixture);

    await openTab(fixture, 'Terms');
    // It says the interest in between was added, which the designs' own figure forgot.
    expect(text(fixture)).toContain('3 months of £185.00 payments');
    expect(text(fixture)).toContain('interest in between was added');
    expect(text(fixture)).toContain('Last confirmed: £9,254.00');

    buttonNamed(root, 'Confirm £9,003.00').click();
    await settle(fixture);

    expect(debtsService.confirmBalance).toHaveBeenCalledWith('deb-0001', {
      balance: '9003',
      balanceDate: expect.any(String),
    });
  });

  it('re-anchors on the last confirmed figure when asked to stop estimating', async () => {
    const estimated: Debt = {
      ...VISA,
      balance: '9003.0000',
      balanceSource: 'ESTIMATED',
      estimatedMonths: 3,
      anchorBalance: '9254.0000',
      anchorDate: '2026-06-01',
    };
    const fixture = await render({ detail: detailOf(estimated) });
    const root = fixture.nativeElement as HTMLElement;
    debtsService.confirmBalance.mockReturnValue(of(detailOf(VISA)));

    buttonNamed(root, 'Confirm the balance').click();
    await settle(fixture);
    buttonNamed(root, 'Stop estimating').click();
    await settle(fixture);

    // The figure the household themselves last asserted, not the one the app extrapolated.
    expect(debtsService.confirmBalance).toHaveBeenCalledWith('deb-0001', {
      balance: '9254.0000',
      balanceDate: expect.any(String),
    });
  });

  it('lets somebody correct the estimate rather than confirm it', async () => {
    const estimated: Debt = {
      ...VISA,
      balance: '9003.0000',
      balanceSource: 'ESTIMATED',
      estimatedMonths: 3,
    };
    const fixture = await render({ detail: detailOf(estimated) });
    const root = fixture.nativeElement as HTMLElement;
    debtsService.confirmBalance.mockReturnValue(of(detailOf(VISA)));

    buttonNamed(root, 'Confirm the balance').click();
    await settle(fixture);
    buttonNamed(root, 'Correct it').click();
    await settle(fixture);

    type(root, '#estimate-balance', '8900.00');
    buttonNamed(root, 'Save the balance').click();
    await settle(fixture);

    expect(debtsService.confirmBalance).toHaveBeenCalledWith('deb-0001', {
      balance: '8900.00',
      balanceDate: expect.any(String),
    });
  });

  it('asks for a statement instead of a year of extrapolation', async () => {
    // Past twelve months the server stops extrapolating: the figure reverts to the anchor and
    // comes back CONFIRMED, with `balanceStale` as the flag. The staleness is the flag, not the
    // source — reading the source alone would show a fourteen-month-old figure as fresh.
    const stale: Debt = {
      ...VISA,
      balance: '860.0000',
      balanceSource: 'CONFIRMED',
      balanceStale: true,
      estimatedMonths: 14,
      anchorBalance: '860.0000',
      anchorDate: '2025-06-20',
    };
    const fixture = await render({ detail: detailOf(stale) });
    expect(text(fixture)).toContain('last confirmed over a year ago');
    await openTab(fixture, 'Terms');

    const shown = text(fixture);
    expect(shown).toContain('Estimated too long');
    expect(shown).not.toMatch(/Confirmed 20 Jun 2025\./);
  });

  it('offers to confirm a stale balance even though its source reads CONFIRMED', async () => {
    const stale: Debt = {
      ...VISA,
      balance: '860.0000',
      balanceSource: 'CONFIRMED',
      balanceStale: true,
      estimatedMonths: 14,
      anchorBalance: '860.0000',
      anchorDate: '2025-06-20',
    };
    const fixture = await render({ detail: detailOf(stale) });
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Confirm the balance').click();
    await settle(fixture);

    expect(text(fixture)).toContain('Time for a statement');
    expect(text(fixture)).toContain('14 months unconfirmed');
  });

  it('describes an estimate as rolled forward, not as one that only grows', async () => {
    // The estimate takes the minimum off as well as adding the interest, so it can be LOWER than
    // the anchor — $1,196.64 against $1,240.00 — and wording that implied growth would be wrong.
    const estimated: Debt = {
      ...VISA,
      balance: '1196.6400',
      balanceSource: 'ESTIMATED',
      estimatedMonths: 3,
      anchorBalance: '1240.0000',
      anchorDate: '2026-05-20',
      minimumPayment: '45.0000',
    };
    const fixture = await render({ detail: detailOf(estimated) });
    await openTab(fixture, 'Terms');

    const shown = text(fixture);
    expect(shown).toContain('£1,196.64');
    expect(shown).toContain('assuming the minimum was paid and the interest in between was added');
    expect(shown).not.toMatch(/grown|grows|added to/i);
  });

  it('says why there is no line rather than drawing an axis round an empty box', async () => {
    // A payment that never covers the interest has no projection and therefore no series.
    const underwater: Debt = {
      ...VISA,
      payoffMonth: null,
      monthsLeft: null,
      totalInterestLeft: null,
      projectionReason: 'never-clears',
    };
    const fixture = await render({
      detail: detailOf(underwater, { pace: [], atMinimum: [], atMinimumIsTheSameLine: true }),
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('svg')).toBeNull();
    // And no legend keying lines that were not drawn.
    expect(root.querySelector('.chart-legend')).toBeNull();
    expect(text(fixture)).toContain('There is no line to draw');
    expect(text(fixture)).toContain('the payment is below the interest');
    await openTab(fixture, 'Terms');
    // The terms panel says the same thing in its own cells rather than leaving them blank — and
    // the interest cell answers "how much", not "when".
    expect(termLabels(fixture)).not.toContain('Gone by');
    expect(cellFor(fixture, 'Months left').textContent).toContain('Never, at this payment');
    expect(cellFor(fixture, 'Interest still to come').textContent).toContain('never clears');
    expect(cellFor(fixture, 'Interest still to come').textContent).not.toContain('Never, at this');
  });

  it('offers no estimate controls on a confirmed balance', async () => {
    const fixture = await render();

    expect(text(fixture)).not.toContain('Confirm the balance');
  });

  it('re-reads when the switcher moves to another debt on the same route', async () => {
    // Same route, different parameter: the component is reused and only the id changes. Without
    // reacting to it the URL says one debt and the heading shows the one you just left.
    const route = { paramMap: new BehaviorSubject(new Map([['id', 'deb-0001']])) };
    const fixture = await render({ route });

    expect(debtsService.get).toHaveBeenCalledWith('deb-0001');

    debtsService.get.mockReturnValue(of(detailOf(CAR)));
    route.paramMap.next(new Map([['id', 'deb-0002']]));
    await settle(fixture);

    expect(debtsService.get).toHaveBeenLastCalledWith('deb-0002');
    expect(text(fixture)).toContain('Car loan');
  });

  it('steps between debts by id, and never by a name in the URL', async () => {
    const fixture = await render();
    const links = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('.switcher a'),
    );

    expect(links.map((link) => link.textContent?.trim())).toEqual(['1 Visa', '2 Car loan']);
    expect(links[1].getAttribute('href')).toBe('/debt-plan/deb-0002');
    expect(links[0].getAttribute('aria-current')).toBe('page');
  });

  // --------------------------------------- bill split, both dates, interest saved, schedule

  const BILL = {
    schedule: 'MONTHLY' as const,
    paymentsPerYear: 12,
    billAmount: '2100.0000',
    minimumPerPayment: '1346.6800',
    escrow: '0.0000',
    insurance: '0.0000',
    fees: '0.0000',
    towardTheLoan: '1346.6800',
    extraPerPayment: '0.0000',
    partsExceedBill: false,
    needsConfirming: true,
    unexplained: '753.3200',
  };

  it('asks what a bill above the minimum carries, and sends the parts with the answer', async () => {
    const fixture = await render({ detail: detailOf({ ...VISA, billPayment: BILL }) });
    const root = fixture.nativeElement as HTMLElement;
    debtsService.update.mockReturnValue(of(detailOf(VISA)));
    await openTab(fixture, 'Terms');

    expect(text(fixture)).toContain(
      'Your £2,100.00 bill is £753.32 more than the £1,346.68 minimum. What is the rest?',
    );
    type(root, '#split-escrow', '600');
    buttonNamed(root, 'Save what the bill pays').click();
    await settle(fixture);

    expect(debtsService.update).toHaveBeenCalledWith('deb-0001', {
      version: VISA.version,
      billSplitConfirmed: true,
      escrowPerPayment: '600',
    });
  });

  it('says what each payment of a confirmed bill does, in the server’s figures', async () => {
    const fixture = await render({
      detail: detailOf({
        ...VISA,
        billPayment: {
          ...BILL,
          escrow: '600.0000',
          towardTheLoan: '1500.0000',
          extraPerPayment: '153.3200',
          needsConfirming: false,
          unexplained: '0.0000',
        },
      }),
    });
    await openTab(fixture, 'Terms');

    expect(text(fixture)).toContain('£2,100.00 payment: £1,500.00 to the loan (£153.32 extra).');
    expect(text(fixture)).toContain('The rest of each payment: £600.00 escrow.');
    expect(text(fixture)).not.toContain('What is the rest?');
  });

  it('says the bill already pays its extra, in the field for money paid outside it', async () => {
    const fixture = await render({
      detail: detailOf({
        ...VISA,
        billId: 'bill-1',
        extraPerMonth: null,
        billPayment: {
          ...BILL,
          escrow: '592.9100',
          towardTheLoan: '1346.6800',
          extraPerPayment: '160.4100',
          needsConfirming: false,
          unexplained: '0.0000',
        },
      }),
    });
    const root = fixture.nativeElement as HTMLElement;

    await openTab(fixture, 'Terms');
    expect(text(fixture)).toContain('Extra each month: £160.41 from the bill + £0.00 on your own.');
    buttonNamed(root, 'Edit terms').click();
    await settle(fixture);

    expect(root.querySelector('label[for="debt-extra"]')?.textContent).toContain(
      'Extra you pay on top of the bill',
    );
    expect(root.querySelector('#debt-extra-hint')?.textContent).toContain(
      'Only add money you pay separately.',
    );
    const fromBill = root.querySelector<HTMLInputElement>('#debt-extra-from-bill');
    expect(root.querySelector('label[for="debt-extra-from-bill"]')?.textContent).toContain(
      'Extra from your bill',
    );
    expect(fromBill?.value).toBe('£160.41 a month');
    expect(fromBill?.readOnly).toBe(true);
    expect(fromBill?.disabled).toBe(false);
    expect(fromBill?.getAttribute('aria-readonly')).toBe('true');
    expect(root.querySelector('#debt-extra-from-bill-hint')?.textContent).toContain(
      'Worked out from your £2,100.00 bill, less the minimum and escrow.',
    );
  });

  it('shows both dates for a debt the plan pays off sooner, with the roll-over month', async () => {
    const fixture = await render({
      detail: detailOf({
        ...VISA,
        payoffMonth: '2052-05',
        planPayoffMonth: '2035-04',
        rollOver: {
          fromMonth: '2030-12',
          afterDebtId: 'deb-0002',
          afterName: 'Suncoast',
          amount: '4279.2000',
          ownPayment: '1346.6800',
          rolledIn: '2932.5200',
        },
      }),
    });

    expect(text(fixture)).toContain(
      'Gone by May 2052 on its own payment · April 2035 in your plan (roll-over from December 2030)',
    );
  });

  it('collapses the schedule by year under each year’s totals', async () => {
    const fixture = await render({
      schedule: {
        source: 'PLAN',
        currency: 'GBP',
        payoffMonth: '2027-02',
        totalInterest: '14.1000',
        totalPaid: '1014.1000',
        reason: null,
        years: [
          {
            year: 2027,
            paid: '1014.1000',
            interest: '14.1000',
            principal: '1000.0000',
            closingBalance: '0.0000',
            months: [
              {
                month: '2027-01',
                openingBalance: '1000.0000',
                paid: '600.0000',
                interest: '10.0000',
                principal: '590.0000',
                closingBalance: '410.0000',
              },
              {
                month: '2027-02',
                openingBalance: '410.0000',
                paid: '414.1000',
                interest: '4.1000',
                principal: '410.0000',
                closingBalance: '0.0000',
              },
            ],
          },
        ],
      },
    });
    const root = fixture.nativeElement as HTMLElement;
    await openTab(fixture, 'Schedule');

    const year = root.querySelector('details.schedule-year');
    expect(year?.querySelector('summary')?.textContent).toContain(
      '2027: paid £1,014.10, of which £14.10 interest — £0.00 owed at the end',
    );
    expect(year?.querySelectorAll('tbody tr')).toHaveLength(2);
    expect(text(fixture)).toContain('£14.10 of interest in all, gone by February 2027.');
  });

  // ------------------------------------------------------------------------------- tabs (#59)

  const tabButtons = (fixture: ComponentFixture<DebtDetailPage>): HTMLButtonElement[] =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('[role="tab"]'),
    );

  const selectedTab = (fixture: ComponentFixture<DebtDetailPage>): string | undefined =>
    tabButtons(fixture)
      .find((tab) => tab.getAttribute('aria-selected') === 'true')
      ?.textContent?.trim();

  const press = async (
    fixture: ComponentFixture<DebtDetailPage>,
    from: string,
    key: string,
  ): Promise<void> => {
    const tab = tabButtons(fixture).find((one) => one.textContent?.trim() === from)!;
    tab.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    await settle(fixture);
  };

  const SCHEDULE: Schedule = {
    source: 'OWN',
    currency: 'GBP',
    payoffMonth: '2027-02',
    totalInterest: '14.1000',
    totalPaid: '1014.1000',
    reason: null,
    years: [],
  };

  it('opens on Overview, with the balance and the chart and nothing from the other tabs', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(selectedTab(fixture)).toBe('Overview');
    expect(root.querySelector('#balance-heading')).not.toBeNull();
    expect(root.querySelector('#over-time-heading')).not.toBeNull();
    expect(root.querySelector('#history-heading')).toBeNull();
    expect(root.querySelector('#terms-heading')).toBeNull();
  });

  it('opens the tab named in the URL', async () => {
    const fixture = await render({ tab: 'payments' });
    const root = fixture.nativeElement as HTMLElement;

    expect(selectedTab(fixture)).toBe('Payments');
    expect(root.querySelector('#history-heading')).not.toBeNull();
    expect(root.querySelector('#balance-heading')).toBeNull();
  });

  it('falls back to Overview for a tab it does not know', async () => {
    const fixture = await render({ tab: 'nonsense' });

    expect(selectedTab(fixture)).toBe('Overview');
  });

  it('hides the Schedule tab when there is no schedule and nothing saved, and falls back from it', async () => {
    const fixture = await render({ tab: 'schedule' });

    expect(tabButtons(fixture).map((tab) => tab.textContent?.trim())).toEqual([
      'Overview',
      'Payments',
      'Terms',
    ]);
    expect(selectedTab(fixture)).toBe('Overview');
  });

  it('shows the Schedule tab once there is a schedule', async () => {
    const fixture = await render({ tab: 'schedule', schedule: SCHEDULE });

    expect(tabButtons(fixture).map((tab) => tab.textContent?.trim())).toContain('Schedule');
    expect(selectedTab(fixture)).toBe('Schedule');
  });

  it('writes the chosen tab into the URL by replacing the entry, keeping the rest of the query', async () => {
    const fixture = await render();

    await openTab(fixture, 'Terms');

    expect(navigate).toHaveBeenCalledWith([], {
      queryParams: { tab: 'terms' },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
    expect(selectedTab(fixture)).toBe('Terms');
  });

  it('moves and activates with the arrow keys, wrapping at both ends, and with Home and End', async () => {
    const fixture = await render({ schedule: SCHEDULE });

    await press(fixture, 'Overview', 'ArrowRight');
    expect(selectedTab(fixture)).toBe('Payments');
    await press(fixture, 'Payments', 'End');
    expect(selectedTab(fixture)).toBe('Terms');
    await press(fixture, 'Terms', 'ArrowRight');
    expect(selectedTab(fixture)).toBe('Overview');
    await press(fixture, 'Overview', 'ArrowLeft');
    expect(selectedTab(fixture)).toBe('Terms');
    await press(fixture, 'Terms', 'Home');
    expect(selectedTab(fixture)).toBe('Overview');
  });

  it('moves focus with the arrow keys, not only the selection', async () => {
    const fixture = await render();
    document.body.appendChild(fixture.nativeElement as HTMLElement);

    await press(fixture, 'Overview', 'ArrowRight');

    expect(document.activeElement?.textContent?.trim()).toBe('Payments');
    (fixture.nativeElement as HTMLElement).remove();
  });

  it('wires the tabs to one labelled panel, with a roving tabindex', async () => {
    const fixture = await render({ tab: 'terms' });
    const root = fixture.nativeElement as HTMLElement;

    const list = root.querySelector('[role="tablist"]')!;
    expect(list.getAttribute('aria-label')).toBe('Sections of this debt');
    const panels = root.querySelectorAll('[role="tabpanel"]');
    expect(panels).toHaveLength(1);
    const panel = panels[0];
    expect(panel.getAttribute('tabindex')).toBe('0');
    for (const tab of tabButtons(fixture)) {
      expect(tab.id).toBeTruthy();
      expect(tab.getAttribute('aria-controls')).toBe(panel.id);
      const selected = tab.getAttribute('aria-selected') === 'true';
      expect(tab.getAttribute('tabindex')).toBe(selected ? '0' : '-1');
    }
    expect(panel.getAttribute('aria-labelledby')).toBe(
      tabButtons(fixture).find((tab) => tab.textContent?.trim() === 'Terms')!.id,
    );
  });

  it('uses the tab last chosen when the URL names none, and the URL when it does', async () => {
    const first = await render();
    await openTab(first, 'Payments');

    // Another debt, same session: the service outlives the page, the URL has no tab.
    const remembered = TestBed.inject(DebtTabService);
    expect(remembered.last()).toBe('payments');
    const second = TestBed.createComponent(DebtDetailPage);
    await settle(second);
    expect(selectedTab(second)).toBe('Payments');

    // An explicit tab in the URL beats the remembered one.
    tabs.next(convertToParamMap({ tab: 'terms' }));
    await settle(second);
    expect(selectedTab(second)).toBe('Terms');
  });

  it('keeps the tab when stepping to another debt', async () => {
    const fixture = await render();
    const links = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('.switcher a'),
    );

    // `preserve` carries the query string across, so the link itself names no tab to lose.
    expect(links).toHaveLength(2);
    expect(links.every((link) => !link.getAttribute('href')?.includes('tab='))).toBe(true);
  });

  it('puts the balance and the debt’s own payoff month in the header, whatever the tab', async () => {
    const fixture = await render({ tab: 'terms' });

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.summary')?.textContent?.trim(),
    ).toBe('£6,180.00 owed · Gone by December 2027');
  });

  it('says a debt that never clears never clears, rather than naming a month', async () => {
    const underwater: Debt = {
      ...VISA,
      payoffMonth: null,
      monthsLeft: null,
      totalInterestLeft: null,
      projectionReason: 'never-clears',
    };
    const fixture = await render({
      detail: detailOf(underwater, { pace: [], atMinimum: [], atMinimumIsTheSameLine: true }),
    });

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.summary')?.textContent?.trim(),
    ).toBe('£6,180.00 owed · Never, at this payment');
  });

  it('still opens the log sheet from any tab', async () => {
    const fixture = await render({ tab: 'terms' });
    const root = fixture.nativeElement as HTMLElement;

    buttonNamed(root, 'Log a payment').click();
    await settle(fixture);

    expect(root.querySelector('dialog')).not.toBeNull();
  });

  it('shows a VIEWER the tabs and still no control', async () => {
    const fixture = await render({ role: 'VIEWER', tab: 'payments' });
    const root = fixture.nativeElement as HTMLElement;

    expect(selectedTab(fixture)).toBe('Payments');
    expect(root.querySelectorAll('button:not([role="tab"]):not(.help-button)')).toHaveLength(0);
  });

  describe('kept balances and old statements', () => {
    const KEPT: readonly KeptBalance[] = [
      {
        id: 'a3',
        date: '2026-08-20',
        balance: '6180.0000',
        source: 'CONFIRMATION',
        removable: false,
      },
      {
        id: 'a2',
        date: '2026-07-31',
        balance: '6410.0000',
        source: 'PAST_STATEMENT',
        removable: true,
      },
    ];

    const fillStatement = (root: HTMLElement, date: string, balance: string) => {
      type(root, '#old-statement-date', date);
      type(root, '#old-statement-balance', balance);
    };

    it('lists the kept balances newest first, and Remove only on an old statement', async () => {
      const fixture = await render({ tab: 'payments', kept: KEPT });
      const root = fixture.nativeElement as HTMLElement;

      const rows = Array.from(root.querySelectorAll('[aria-label^="Every balance kept"] li'));
      expect(rows).toHaveLength(2);
      expect(rows[0].textContent).toContain('£6,180.00');
      expect(rows[0].textContent).toContain('Confirmed balance');
      expect(rows[0].querySelector('button')).toBeNull();
      expect(rows[1].textContent).toContain('Old statement');
      expect(rows[1].querySelector('button')?.getAttribute('aria-label')).toContain(
        'Remove the old statement from',
      );
    });

    it('is absent from a server a release behind, with no error', async () => {
      const fixture = await render({ tab: 'payments' });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.textContent).not.toContain('Kept balances');
      expect(root.querySelector('[role="alert"]')).toBeNull();
    });

    it('gives a VIEWER the list and neither Add nor Remove', async () => {
      const fixture = await render({ role: 'VIEWER', tab: 'payments', kept: KEPT });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.textContent).toContain('Old statement');
      expect(root.querySelectorAll('button:not([role="tab"]):not(.help-button)')).toHaveLength(0);
    });

    it('offers no old statement for a debt that reads its balance from a card', async () => {
      const fromCard = { ...VISA, balanceFromAccount: true, accountId: 'acct-1' };
      const fixture = await render({ tab: 'payments', kept: KEPT, detail: detailOf(fromCard) });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.textContent).toContain('Kept balances');
      expect(() => buttonNamed(root, 'Add an old statement')).toThrow();
    });

    it('adds a statement with the balance as typed, then reads the debt again', async () => {
      const fixture = await render({ tab: 'payments', kept: KEPT });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.addPastBalance.mockReturnValue(of(KEPT[1]));

      buttonNamed(root, 'Add an old statement').click();
      await settle(fixture);
      fillStatement(root, '2020-01-15', '1200.50');
      await settle(fixture);
      buttonNamed(root, 'Add statement').click();
      await settle(fixture);

      expect(debtsService.addPastBalance).toHaveBeenCalledWith('deb-0001', {
        date: '2020-01-15',
        balance: '1200.50',
      });
      expect(debtsService.keptBalances).toHaveBeenCalledTimes(2);
      expect(root.querySelector('dialog')).toBeNull();
      expect(root.textContent).toContain('Old statement added.');
    });

    describe('the form mirrors the server’s rules, and sends nothing it would refuse', () => {
      it.each([
        ['a date on or after the current balance’s', '2026-08-20', '10', 'must be before'],
        ['a date before 1900', '1899-12-31', '10', 'before 1900'],
        ['a date in the future', '2999-01-01', '10', 'future'],
      ])('refuses %s', async (_name, date, balance, said) => {
        const fixture = await render({ tab: 'payments', kept: KEPT });
        const root = fixture.nativeElement as HTMLElement;
        buttonNamed(root, 'Add an old statement').click();
        await settle(fixture);

        fillStatement(root, date, balance);
        buttonNamed(root, 'Add statement').click();
        await settle(fixture);

        expect(debtsService.addPastBalance).not.toHaveBeenCalled();
        expect(root.querySelector('#old-statement-date-error')?.textContent).toContain(said);
      });

      it.each(['-5', '12.34567', 'abc', ''])('refuses the balance %j', async (balance) => {
        const fixture = await render({ tab: 'payments', kept: KEPT });
        const root = fixture.nativeElement as HTMLElement;
        buttonNamed(root, 'Add an old statement').click();
        await settle(fixture);

        fillStatement(root, '2020-01-15', balance);
        buttonNamed(root, 'Add statement').click();
        await settle(fixture);

        expect(debtsService.addPastBalance).not.toHaveBeenCalled();
        expect(root.querySelector('#old-statement-balance-error')?.textContent?.trim()).not.toBe(
          '',
        );
      });

      it('accepts zero, which is not negative', async () => {
        const fixture = await render({ tab: 'payments', kept: KEPT });
        const root = fixture.nativeElement as HTMLElement;
        debtsService.addPastBalance.mockReturnValue(of(KEPT[1]));
        buttonNamed(root, 'Add an old statement').click();
        await settle(fixture);

        fillStatement(root, '2020-01-15', '0');
        buttonNamed(root, 'Add statement').click();
        await settle(fixture);

        expect(debtsService.addPastBalance).toHaveBeenCalledOnce();
      });
    });

    describe('says what the server refused in the household’s words', () => {
      it.each([
        [
          apiError(409, 'past-balance-limit-reached'),
          'already has the most old statements it can keep',
        ],
        [apiError(409, 'debt-balance-from-account'), 'balance comes from its transactions'],
        [apiError(400, 'validation-failed', {}, ['date']), 'Some of what you entered is not valid'],
      ])('%#', async (failure, said) => {
        const fixture = await render({ tab: 'payments', kept: KEPT });
        const root = fixture.nativeElement as HTMLElement;
        debtsService.addPastBalance.mockReturnValue(throwError(() => failure));
        buttonNamed(root, 'Add an old statement').click();
        await settle(fixture);

        fillStatement(root, '2020-01-15', '10');
        buttonNamed(root, 'Add statement').click();
        await settle(fixture);

        // The sheet stays open, with the sentence in it, and never a raw code.
        const alert = root.querySelector('dialog [role="alert"]');
        expect(alert?.textContent).toContain(said);
        expect(alert?.textContent).not.toContain('past-balance-limit-reached');
      });
    });

    it('asks before removing, and removes nothing when told no', async () => {
      const fixture = await render({ tab: 'payments', kept: KEPT });
      const root = fixture.nativeElement as HTMLElement;

      buttonNamed(root, /^\s*Remove\s*$/).click();
      await settle(fixture);
      expect(root.querySelector('dialog')?.textContent).toContain('Remove this old statement?');
      expect(root.querySelector('dialog')?.textContent).toContain('£6,410.00');

      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Cancel').click();
      await settle(fixture);

      expect(debtsService.removePastBalance).not.toHaveBeenCalled();
      expect(root.querySelector('dialog')).toBeNull();
    });

    it('removes the confirmed statement by its id, then reads the debt again', async () => {
      const fixture = await render({ tab: 'payments', kept: KEPT });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.removePastBalance.mockReturnValue(of(undefined));

      buttonNamed(root, /^\s*Remove\s*$/).click();
      await settle(fixture);
      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Remove').click();
      await settle(fixture);

      expect(debtsService.removePastBalance).toHaveBeenCalledWith('deb-0001', 'a2');
      expect(debtsService.keptBalances).toHaveBeenCalledTimes(2);
      expect(root.textContent).toContain('Old statement removed.');
    });

    it('removes a replaced balance, such as a mistyped date, in its own words (#74)', async () => {
      const replaced: readonly KeptBalance[] = [
        KEPT[0],
        {
          id: 'a1',
          date: '2002-08-20',
          balance: '6900.0000',
          source: 'CONFIRMED',
          removable: true,
        },
      ];
      const fixture = await render({ tab: 'payments', kept: replaced });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.removePastBalance.mockReturnValue(of(undefined));

      const remove = buttonNamed(root, /^\s*Remove\s*$/);
      expect(remove.getAttribute('aria-label')).toContain('Remove the balance from');
      remove.click();
      await settle(fixture);
      expect(root.querySelector('dialog')?.textContent).toContain('Remove this balance?');
      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Remove').click();
      await settle(fixture);

      expect(debtsService.removePastBalance).toHaveBeenCalledWith('deb-0001', 'a1');
      expect(root.textContent).toContain('Balance removed.');
    });

    it('says a refused remove beside the list, in words', async () => {
      const fixture = await render({ tab: 'payments', kept: KEPT });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.removePastBalance.mockReturnValue(throwError(() => apiError(409, 'conflict')));

      buttonNamed(root, /^\s*Remove\s*$/).click();
      await settle(fixture);
      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Remove').click();
      await settle(fixture);

      expect(root.querySelector('dialog')).toBeNull();
      expect(root.querySelector('[role="alert"]')).not.toBeNull();
    });
  });

  // ---- terms change from a month (#61, ADR-0056) -------------------------------------------------

  describe('planned extra payments (#68)', () => {
    const NOW = currentPeriod();
    const LATER = shiftPeriod(NOW, 3);
    const BEFORE = shiftPeriod(NOW, -2);
    const upcoming = extra({
      id: 'pe-up',
      currency: 'GBP',
      month: LATER,
      note: 'third paycheck',
    });
    const thisMonth = extra({
      id: 'pe-now',
      currency: 'GBP',
      month: NOW,
      amount: '500.0000',
      paid: '200.0000',
      remaining: '300.0000',
    });
    const past = extra({
      id: 'pe-old',
      currency: 'GBP',
      month: BEFORE,
      amount: '150.0000',
      paid: '150.0000',
      remaining: '0.0000',
    });
    const rows = [past, thisMonth, upcoming];

    const items = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('[aria-label^="Planned extra payments for"] li')).map(
        (row) => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it('lists the rows soonest first with the months that have passed after them', async () => {
      const fixture = await render({ tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;

      const listed = items(root);
      expect(listed).toHaveLength(3);
      expect(listed[0]).toContain('Paid £200.00 of £500.00');
      expect(listed[1]).toContain('Not paid yet');
      expect(listed[1]).toContain('third paycheck');
      expect(listed[2]).toContain('A month that has passed');
      expect(plannedExtrasService.list).toHaveBeenCalledWith({ debtId: 'deb-0001' });
    });

    it('is absent from a server a release behind, with no error', async () => {
      const fixture = await render({ tab: 'payments', extras: null });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.textContent).not.toContain('Planned extra payments');
      expect(root.querySelector('[role="alert"]')).toBeNull();
    });

    it('says so when nothing is planned', async () => {
      const fixture = await render({ tab: 'payments', extras: [] });

      expect(text(fixture)).toContain('None planned.');
    });

    it('gives a VIEWER the rows and no control to change them', async () => {
      const fixture = await render({ role: 'VIEWER', tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;

      expect(items(root)).toHaveLength(3);
      expect(root.querySelectorAll('button:not([role="tab"]):not(.help-button)')).toHaveLength(0);
      expect(() => buttonNamed(root, 'Pay extra')).toThrow();
    });

    it('adds a row for this debt with the amount as typed, then reads the page again', async () => {
      const fixture = await render({ tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;
      plannedExtrasService.create.mockReturnValue(of(upcoming));

      buttonNamed(root, 'Add a planned extra').click();
      await settle(fixture);
      type(root, '#planned-extra-month', LATER);
      type(root, '#planned-extra-amount', '2000.00');
      type(root, '#planned-extra-note', 'bonus');
      await settle(fixture);
      buttonNamed(root, 'Save').click();
      await settle(fixture);

      expect(plannedExtrasService.create).toHaveBeenCalledWith({
        debtId: 'deb-0001',
        month: LATER,
        amount: '2000.00',
        note: 'bonus',
      });
      expect(root.querySelector('dialog')).toBeNull();
      expect(root.textContent).toContain('Planned extra added.');
      expect(plannedExtrasService.list).toHaveBeenCalledTimes(4);
    });

    it('changes a row with only what changed and the version that was read', async () => {
      const fixture = await render({ tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;
      plannedExtrasService.update.mockReturnValue(of(upcoming));

      root
        .querySelector<HTMLButtonElement>('button[aria-label^="Edit the planned extra"]')!
        .click();
      await settle(fixture);
      type(root, '#planned-extra-amount', '2500');
      await settle(fixture);
      buttonNamed(root, 'Save').click();
      await settle(fixture);

      // The first row is this month's (the past one is listed last).
      expect(plannedExtrasService.update).toHaveBeenCalledWith('pe-now', {
        version: 3,
        amount: '2500',
      });
    });

    it('shows the server’s reason in the sheet when a row with payments is refused', async () => {
      const fixture = await render({ tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;
      plannedExtrasService.update.mockReturnValue(
        throwError(() => apiError(422, 'planned-extra-has-payments', { reason: 'below-paid' })),
      );

      root
        .querySelector<HTMLButtonElement>('button[aria-label^="Edit the planned extra"]')!
        .click();
      await settle(fixture);
      type(root, '#planned-extra-amount', '100');
      await settle(fixture);
      buttonNamed(root, 'Save').click();
      await settle(fixture);

      const dialog = root.querySelector('dialog')!;
      expect(dialog.textContent).toContain("can't be less than what is paid");
    });

    it('deletes a past row after asking', async () => {
      const fixture = await render({ tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;
      plannedExtrasService.remove.mockReturnValue(of(undefined));

      root
        .querySelectorAll<HTMLButtonElement>('button[aria-label^="Delete the planned extra"]')[2]
        .click();
      await settle(fixture);
      expect(plannedExtrasService.remove).not.toHaveBeenCalled();
      expect(root.querySelector('dialog')?.textContent).toContain('Delete this planned extra?');
      buttonNamed(root.querySelector('dialog')!, 'Delete').click();
      await settle(fixture);

      expect(plannedExtrasService.remove).toHaveBeenCalledWith('pe-old');
      expect(root.textContent).toContain('Planned extra deleted.');
    });

    it('says a refused delete beside the list', async () => {
      const fixture = await render({ tab: 'payments', extras: rows });
      const root = fixture.nativeElement as HTMLElement;
      plannedExtrasService.remove.mockReturnValue(throwError(() => apiError(404, 'not-found')));

      root
        .querySelectorAll<HTMLButtonElement>('button[aria-label^="Delete the planned extra"]')[0]
        .click();
      await settle(fixture);
      buttonNamed(root.querySelector('dialog')!, 'Delete').click();
      await settle(fixture);

      expect(root.querySelector('dialog')).toBeNull();
      expect(root.querySelector('[role="alert"]')?.textContent).toContain('could not be found');
    });

    it('says which payment counts toward a planned extra, in the payment’s own month', async () => {
      const linked: DebtPayment = {
        ...LOGGED,
        plannedExtraId: 'pe-now',
        plannedExtraPart: '200.0000',
      };
      const fixture = await render({ tab: 'payments', payments: [linked, CORRECTION] });

      expect(text(fixture)).toContain("Counts £200.00 toward August 2026's planned extra");
      expect(text(fixture).match(/planned extra/g)?.length).toBeGreaterThan(0);
    });

    it('opens the log form with the link offered when this month has a planned extra', async () => {
      const fixture = await render({ extras: rows });
      const root = fixture.nativeElement as HTMLElement;

      buttonNamed(root, 'Log a payment').click();
      await settle(fixture);

      expect(root.querySelector('dialog h2')?.textContent).toContain('Log a payment to Visa');
      expect(root.querySelector('#payment-link')).not.toBeNull();
      expect(root.querySelector<HTMLInputElement>('#payment-link')!.checked).toBe(false);
    });

    it('opens Pay extra as the same form, titled for the debt, with the amount empty', async () => {
      const fixture = await render({ extras: rows });
      const root = fixture.nativeElement as HTMLElement;

      buttonNamed(root, 'Pay extra').click();
      await settle(fixture);

      expect(root.querySelector('dialog h2')?.textContent).toContain('Pay extra on Visa');
      // What is left of this month's planned extra, never the regular payment.
      expect(root.querySelector<HTMLInputElement>('#payment-amount')!.value).toBe('300');
      // This month has a planned extra, so the link is on by default.
      expect(root.querySelector<HTMLInputElement>('#payment-link')!.checked).toBe(true);
    });

    it('records a Pay extra payment with the link, as the same payment', async () => {
      const fixture = await render({ extras: rows });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.logPayment.mockReturnValue(of({ ...LOGGED, amount: '300.0000' }));

      buttonNamed(root, 'Pay extra').click();
      await settle(fixture);
      type(root, '#payment-amount', '300');
      await settle(fixture);
      buttonNamed(root, 'Record it').click();
      await settle(fixture);

      expect(debtsService.logPayment).toHaveBeenCalledWith(
        'deb-0001',
        expect.objectContaining({
          amount: '300',
          plannedExtraId: 'pe-now',
          plannedExtraPart: '300',
        }),
      );
    });

    it('opens Pay extra from the plan page’s link, and drops the parameter', async () => {
      const fixture = await render({ query: { payExtra: '1' } });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('dialog h2')?.textContent).toContain('Pay extra on Visa');
      expect(navigate).toHaveBeenCalledWith(
        [],
        expect.objectContaining({ queryParams: { payExtra: null }, replaceUrl: true }),
      );
    });

    it("counts toward the row whose I've paid it opened it, not the month's first (#186)", async () => {
      const second = extra({
        id: 'pe-second',
        currency: 'GBP',
        month: NOW,
        amount: '80.0000',
        paid: '0.0000',
        remaining: '80.0000',
      });
      const fixture = await render({
        extras: [past, thisMonth, second, upcoming],
        query: { payExtra: 'pe-second' },
      });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.logPayment.mockReturnValue(of({ ...LOGGED, amount: '80.0000' }));

      // What is left of the picked row, not of the first.
      expect(root.querySelector<HTMLInputElement>('#payment-amount')!.value).toBe('80');
      buttonNamed(root, 'Record it').click();
      await settle(fixture);

      expect(debtsService.logPayment).toHaveBeenCalledWith(
        'deb-0001',
        expect.objectContaining({ plannedExtraId: 'pe-second', plannedExtraPart: '80' }),
      );
    });

    it('offers Pay extra to nobody who cannot pay', async () => {
      const viewer = await render({ role: 'VIEWER', query: { payExtra: '1' } });
      expect((viewer.nativeElement as HTMLElement).querySelector('dialog')).toBeNull();
      expect(() => buttonNamed(viewer.nativeElement as HTMLElement, 'Pay extra')).toThrow();
    });

    it('opens Pay a card for a debt read from a card, its planned extra counted (#172)', async () => {
      const fromCard = { ...VISA, balanceFromAccount: true, accountId: 'acct-1' };
      const card = await render({ detail: detailOf(fromCard) });
      const root = card.nativeElement as HTMLElement;

      buttonNamed(root, 'Pay extra').click();
      await settle(card);

      expect(root.querySelector('dialog h2')?.textContent).toContain('Pay a card');
      expect(root.querySelector('app-log-payment')).toBeNull();
    });

    it('adds a column for planned extras to the schedule, only when a month carries one', async () => {
      const month = (name: string, plannedExtra: string | null) => ({
        month: name,
        openingBalance: '6000.0000',
        paid: '445.0000',
        interest: '100.0000',
        principal: '345.0000',
        closingBalance: '5655.0000',
        plannedExtra,
      });
      const schedule = (plannedExtra: string | null): Schedule => ({
        source: 'PLAN',
        currency: 'GBP',
        payoffMonth: '2028-01',
        totalInterest: '1069.3600',
        totalPaid: '7249.3600',
        reason: null,
        years: [
          {
            year: 2026,
            paid: '890.0000',
            interest: '200.0000',
            principal: '690.0000',
            closingBalance: '5655.0000',
            months: [month('2026-11', null), month('2026-12', plannedExtra)],
          },
        ],
      });

      const withExtra = await render({ tab: 'schedule', schedule: schedule('200.0000') });
      const headers = Array.from(
        (withExtra.nativeElement as HTMLElement).querySelectorAll('.schedule-table th'),
      ).map((th) => th.textContent?.trim());
      expect(headers).toContain('Planned extra');
      expect(text(withExtra)).toContain('£200.00');

      const without = await render({ tab: 'schedule', schedule: schedule(null) });
      expect(text(without)).not.toContain('Planned extra');
    });
  });

  describe('changes over time', () => {
    const historyRows = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('app-terms-history .row'));

    it('lists the changes newest first, saying only the field that moved', async () => {
      const fixture = await render({ tab: 'terms', terms: [FIRST_TERMS, ESCROW_RISE] });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.textContent).toContain('Changes over time');
      const rows = historyRows(root);
      expect(rows.map((row) => row.querySelector('.row-title')?.textContent?.trim())).toEqual([
        'From January 2027',
        'From the start',
      ]);
      expect(rows[0].textContent).toContain('escrow £600.00 → £650.00');
      // Only what moved: the rate and the minimum did not.
      expect(rows[0].textContent).not.toContain('rate');
      expect(rows[1].textContent).toContain('rate 22.9%');
      // The first row has always applied.
      expect(rows[1].querySelector('button')).toBeNull();
      expect(rows[0].querySelector('button')).not.toBeNull();
    });

    it('asks before removing, then removes by id and reads the debt again', async () => {
      const fixture = await render({ tab: 'terms', terms: [FIRST_TERMS, ESCROW_RISE] });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.removeTerms.mockReturnValue(of(undefined));

      buttonNamed(root.querySelector('app-terms-history') as HTMLElement, 'Remove').click();
      await settle(fixture);
      expect(debtsService.removeTerms).not.toHaveBeenCalled();
      expect(root.querySelector('dialog')?.textContent).toContain('Remove this change?');

      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Remove').click();
      await settle(fixture);

      expect(debtsService.removeTerms).toHaveBeenCalledWith('deb-0001', 'tr1');
      expect(debtsService.termsHistory).toHaveBeenCalledTimes(2);
      expect(root.textContent).toContain('Change removed.');
    });

    it('says a refusal beside the list in words, never as a code', async () => {
      const fixture = await render({ tab: 'terms', terms: [FIRST_TERMS, ESCROW_RISE] });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.removeTerms.mockReturnValue(
        throwError(() => apiError(409, 'terms-first-row-required')),
      );

      buttonNamed(root.querySelector('app-terms-history') as HTMLElement, 'Remove').click();
      await settle(fixture);
      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Remove').click();
      await settle(fixture);

      const alert = root.querySelector(
        '#changes-heading + * + app-error-alert [role="alert"], [role="alert"]',
      );
      expect(alert?.textContent).toContain('The first terms have always applied');
      expect(alert?.textContent).not.toContain('terms-first-row-required');
    });

    it('offers no Remove on a paid-off debt, and says why', async () => {
      const paidOff = { ...VISA, paidOffAt: '2026-11-01T00:00:00Z' };
      const fixture = await render({
        tab: 'terms',
        terms: [FIRST_TERMS, ESCROW_RISE],
        detail: detailOf(paidOff),
      });
      const root = fixture.nativeElement as HTMLElement;

      expect(historyRows(root)).toHaveLength(2);
      expect(root.querySelector('app-terms-history button')).toBeNull();
      expect(root.textContent).toContain('This debt is paid off, so its history is kept as it is.');
    });

    it('gives a viewer the history with no Remove', async () => {
      const fixture = await render({
        tab: 'terms',
        role: 'VIEWER',
        terms: [FIRST_TERMS, ESCROW_RISE],
      });
      const root = fixture.nativeElement as HTMLElement;

      expect(historyRows(root)).toHaveLength(2);
      expect(root.querySelector('app-terms-history button')).toBeNull();
    });

    it('draws no section from a server a release behind (404)', async () => {
      const fixture = await render({ tab: 'terms' });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('app-terms-history')).toBeNull();
      expect(root.textContent).not.toContain('Changes over time');
      // And the rest of the tab is untouched.
      expect(root.textContent).toContain('Annual rate');
    });

    it('says when a change is already scheduled, and nothing without one', async () => {
      const scheduled = await render({
        tab: 'terms',
        terms: [FIRST_TERMS, ESCROW_RISE],
        detail: detailOf({ ...VISA, nextTermsChange: '2027-01' }),
      });
      expect(scheduled.nativeElement.textContent).toContain('Changes from January 2027');

      const none = await render({ tab: 'terms' });
      expect(none.nativeElement.textContent).not.toContain('Changes from');
    });

    it('asks "From which month?" only once a dated field has changed, and sends it with the patch', async () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 11, 2, 9, 0));
      try {
        const fixture = await render({ tab: 'terms', terms: [FIRST_TERMS] });
        const root = fixture.nativeElement as HTMLElement;
        debtsService.update.mockReturnValue(of(detailOf(VISA)));
        buttonNamed(root, 'Edit terms').click();
        await settle(fixture);

        expect(root.querySelector('#debt-effective-month')).toBeNull();

        // A name is not dated.
        type(root, '#debt-name', 'Visa Platinum');
        await settle(fixture);
        expect(root.querySelector('#debt-effective-month')).toBeNull();

        type(root, '#debt-minimum', '200');
        await settle(fixture);
        const month = root.querySelector<HTMLInputElement>('#debt-effective-month');
        expect(month?.value).toBe('2026-12');
        expect(root.textContent).toContain('From which month?');

        type(root, '#debt-effective-month', '2027-01');
        await settle(fixture);
        buttonNamed(root.querySelector('dialog') as HTMLElement, 'Save').click();
        await settle(fixture);

        expect(debtsService.update).toHaveBeenCalledWith('deb-0001', {
          version: VISA.version,
          name: 'Visa Platinum',
          minimumPayment: '200',
          effectiveMonth: '2027-01',
        });
      } finally {
        vi.useRealTimers();
      }
    });

    it('sends no month for an edit that changes nothing a debt dates', async () => {
      const fixture = await render({ tab: 'terms', terms: [FIRST_TERMS] });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.update.mockReturnValue(of(detailOf(VISA)));
      buttonNamed(root, 'Edit terms').click();
      await settle(fixture);

      type(root, '#debt-name', 'Visa Platinum');
      await settle(fixture);
      buttonNamed(root.querySelector('dialog') as HTMLElement, 'Save').click();
      await settle(fixture);

      expect(debtsService.update).toHaveBeenCalledWith('deb-0001', {
        version: VISA.version,
        name: 'Visa Platinum',
      });
    });
  });

  describe('Remove from plan, Put back, and Follow the linked card (ADR-0092)', () => {
    /** A debt kept by hand, and the bank-linked card it is. */
    const HAND: Debt = {
      ...VISA,
      id: 'deb-0001',
      name: 'Store Card',
      balance: '4790.0000',
      apr: '24.990',
      minimumPayment: '96.0000',
    };
    const STORE = {
      ...ACCOUNT,
      id: 'acc-store',
      name: 'STORE CARD',
      lastFour: '7781',
      type: 'CREDIT_CARD',
      balance: '-4812.4000',
      bank: { openQuestions: 0, balance: '-4812.4000' },
    };

    const button = (fixture: ComponentFixture<DebtDetailPage>, name: string): HTMLButtonElement => {
      const found = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find((one) => one.textContent?.replace(/\s+/g, ' ').trim().startsWith(name));
      if (!found) {
        throw new Error(`no button ${name}`);
      }
      return found;
    };

    it('offers to follow the card that looks like this debt, and says both balances', async () => {
      const fixture = await render({ detail: detailOf(HAND), siblings: [HAND], accounts: [STORE] });

      expect(text(fixture)).toContain(
        'STORE CARD is linked to your bank. The plan can use its balance.',
      );
      button(fixture, 'Follow the linked card').click();
      await settle(fixture);

      const dialog = text(fixture);
      expect(dialog).toContain('Follow STORE CARD?');
      expect(dialog).toContain("The plan will use the bank's £4,812.40 instead of £4,790.00.");
      expect(dialog).toContain('archived with its history');
      expect(dialog).toContain('Not carried over:');
      expect(dialog).toContain("Your bill's split, if it has one. You'll confirm it again.");
    });

    it('follows the card in one confirm and opens the debt that took this one over', async () => {
      const fixture = await render({ detail: detailOf(HAND), siblings: [HAND], accounts: [STORE] });
      debtsService.followCard.mockReturnValue(
        of(detailOf({ ...HAND, id: 'deb-new', balanceFromAccount: true, accountId: 'acc-store' })),
      );

      button(fixture, 'Follow the linked card').click();
      await settle(fixture);
      button(fixture, 'Follow this card').click();
      await settle(fixture);

      expect(debtsService.followCard).toHaveBeenCalledWith('deb-0001', {
        accountId: 'acc-store',
        version: 1,
      });
      expect(navigate).toHaveBeenCalledWith(['/debt-plan', 'deb-new'], {
        queryParams: { follow: 'done' },
      });
    });

    it('keeps the dialog open with the reason when the server refuses', async () => {
      const fixture = await render({ detail: detailOf(HAND), siblings: [HAND], accounts: [STORE] });
      debtsService.followCard.mockReturnValue(
        throwError(() => ({ status: 409, error: { code: 'card-in-debt-plan' } })),
      );

      button(fixture, 'Follow the linked card').click();
      await settle(fixture);
      button(fixture, 'Follow this card').click();
      await settle(fixture);

      expect(text(fixture)).toContain('Follow STORE CARD?');
      expect(navigate).not.toHaveBeenCalledWith(['/debt-plan', 'deb-new'], expect.anything());
    });

    it('offers nothing to follow on a loan, or to a viewer', async () => {
      const loan = await render({
        detail: detailOf({ ...HAND, kind: 'INSTALLMENT', type: 'CAR_LOAN' }),
        accounts: [STORE],
      });
      expect(text(loan)).not.toContain('Follow the linked card');

      const viewer = await render({ role: 'VIEWER', detail: detailOf(HAND), accounts: [STORE] });
      expect(text(viewer)).not.toContain('Follow the linked card');
      expect(text(viewer)).not.toContain('Remove from plan');
    });

    it('removes a debt from the plan after a confirm that says what happens', async () => {
      const fixture = await render();
      debtsService.archive.mockReturnValue(of(detailOf({ ...VISA, archived: true })));

      button(fixture, 'Remove from plan').click();
      await settle(fixture);
      expect(text(fixture)).toContain('Remove Visa from the plan?');
      expect(text(fixture)).toContain(
        'It leaves the plan and net worth. Its history is kept, and you can put it back.',
      );
      const confirm = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          'dialog .btn-primary',
        ),
      ).find((one) => one.textContent?.includes('Remove from plan'));
      confirm?.click();
      await settle(fixture);

      expect(debtsService.archive).toHaveBeenCalledWith('deb-0001');
      expect(text(fixture)).toContain('Removed from the plan. Its history is kept.');
    });

    it('puts an archived debt back, and links the debt that took it over', async () => {
      const fixture = await render({
        detail: detailOf({ ...HAND, archived: true }),
        siblings: [
          { ...HAND, archived: true },
          { ...HAND, id: 'deb-new', balanceFromAccount: true, replacesDebtId: 'deb-0001' },
        ],
        accounts: [STORE],
      });
      debtsService.unarchive.mockReturnValue(of(detailOf(HAND)));

      expect(text(fixture)).toContain('Out of the plan and net worth. Its history is kept.');
      expect(text(fixture)).toContain("The card's own debt took this one over.");
      expect(text(fixture)).not.toContain('Follow the linked card');
      button(fixture, 'Put back').click();
      await settle(fixture);

      expect(debtsService.unarchive).toHaveBeenCalledWith('deb-0001');
      expect(text(fixture)).toContain('Back in the plan.');
    });
  });
});
