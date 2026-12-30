import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../core/auth.service';
import { HouseholdRole } from '../../../core/auth.models';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  FakeAuth,
  apiError,
  OWNER,
  OWNER_MEMBERSHIP,
  buttonNamed,
  fakeAuth,
  settle,
  type,
} from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { AccountsService } from '../../accounts/data/accounts.service';
import { BillsService } from '../../bills/data/bills.service';
import { CurrencyGroup, Debt, DebtList, Plan, Rung, StrategyProjection } from '../data/debt.models';
import { PlanHistory } from '../data/debt-history.models';
import { DebtPlanService } from '../data/debt-plan.service';
import { DebtsService } from '../data/debts.service';
import { PlannedExtrasService } from '../data/planned-extras.service';
import { extra } from '../../../testing/planned-extras';
import { DebtPlanPage } from './debt-plan.page';

/**
 * The designs' own household, with the designs' own figures where they reconcile: three debts
 * with minimums of 185, 342 and 118, which total 645.
 */
const CARD: Debt = {
  id: 'd1',
  name: 'Visa',
  kind: 'CREDIT_CARD',
  type: 'CREDIT_CARD',
  servicer: 'Northbank',
  currency: 'GBP',
  balance: '6180.0000',
  balanceSource: 'CONFIRMED',
  balanceAsOf: '2026-09-01',
  estimatedMonths: 0,
  balanceStale: false,
  anchorBalance: '6180.0000',
  anchorDate: '2026-09-01',
  apr: '22.900',
  aprSource: 'ENTERED',
  aprDerivable: true,
  minimumPayment: '185.0000',
  originalBalance: '10650.0000',
  paidOffSoFar: '4470.0000',
  progressPercent: '41.972',
  payment: '445.0000',
  paymentSource: 'FROM_PLAN',
  monthsLeft: 16,
  payoffMonth: '2027-04',
  horizonSource: 'SOLVED',
  totalInterestLeft: '890.0000',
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
  version: 3,
};

const CAR: Debt = {
  ...CARD,
  id: 'd2',
  name: 'Car loan',
  kind: 'INSTALLMENT',
  type: 'CAR_LOAN',
  servicer: 'Alpine Auto Finance',
  balance: '10650.0000',
  apr: '6.400',
  minimumPayment: '342.0000',
  originalBalance: null,
  paidOffSoFar: null,
  progressPercent: null,
  payoffMonth: '2029-02',
  rung: 2,
  planMinimum: '342.0000',
  planExtra: '0.0000',
  billId: 'b7',
  version: 1,
};

const STUDENT: Debt = {
  ...CARD,
  id: 'd3',
  name: 'Student loan',
  kind: 'INSTALLMENT',
  type: 'STUDENT_LOAN',
  servicer: 'Nelnet',
  balance: '9650.0000',
  apr: '4.500',
  minimumPayment: '118.0000',
  originalBalance: null,
  paidOffSoFar: null,
  progressPercent: null,
  payoffMonth: '2029-06',
  rung: 3,
  planMinimum: '118.0000',
  planExtra: '0.0000',
  version: 1,
};

function rungOf(debt: Debt, extra: string, allocated: string): Rung {
  return {
    rung: debt.rung ?? 1,
    debtId: debt.id,
    name: debt.name,
    kind: debt.kind,
    servicer: debt.servicer,
    balance: debt.balance,
    apr: debt.apr,
    aprDerivable: debt.aprDerivable,
    minimum: debt.minimumPayment,
    extra,
    monthlyAmount: allocated,
    payoffMonth: debt.payoffMonth,
    totalInterest: '890.0000',
  };
}

function projectionOf(
  strategy: StrategyProjection['strategy'],
  options: Partial<StrategyProjection> = {},
): StrategyProjection {
  return {
    strategy,
    debtFreeMonth: '2029-06',
    firstWinMonth: '2027-04',
    totalInterest: '3120.0000',
    reason: null,
    rungs: [],
    series: [
      { month: '2026-11', balance: '26480.0000' },
      { month: '2028-05', balance: '13000.0000' },
      { month: '2029-06', balance: '0.0000' },
    ],
    seriesMonthStride: 1,
    ...options,
  };
}

function groupOf(options: Partial<CurrencyGroup> = {}): CurrencyGroup {
  return {
    currency: 'GBP',
    planCurrency: true,
    monthlyAmount: '905.0000',
    minimums: '645.0000',
    surplus: '260.0000',
    owed: '26480.0000',
    belowMinimums: false,
    selected: projectionOf('AVALANCHE', {
      rungs: [
        rungOf(CARD, '260.0000', '445.0000'),
        rungOf(CAR, '0.0000', '342.0000'),
        rungOf(STUDENT, '0.0000', '118.0000'),
      ],
    }),
    avalanche: projectionOf('AVALANCHE'),
    snowball: projectionOf('SNOWBALL', {
      debtFreeMonth: '2029-09',
      firstWinMonth: '2027-01',
      totalInterest: '3900.0000',
    }),
    minimumsOnly: null,
    monthsSavedByExtra: null,
    interestSavedByExtra: null,
    ...options,
  };
}

function planOf(options: Partial<Plan> = {}): Plan {
  return {
    strategy: 'AVALANCHE',
    currency: 'GBP',
    monthlyAmount: '905.0000',
    extraAmount: '260.0000',
    minimums: '645.0000',
    freedAmount: '0.0000',
    freedFrom: [],
    debtCount: 3,
    mixedCurrency: false,
    currencies: [groupOf()],
    version: 4,
    ...options,
  };
}

function listOf(debts: readonly Debt[], options: Partial<DebtList> = {}): DebtList {
  return {
    debts: [...debts],
    strategy: 'AVALANCHE',
    currency: 'GBP',
    owed: '26480.0000',
    debtMinimums: '645.0000',
    debtCount: debts.length,
    ...options,
  };
}

describe('DebtPlanPage', () => {
  let auth: FakeAuth;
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
    logPayment: vi.fn(),
    correctPayment: vi.fn(),
    removePayment: vi.fn(),
  };
  const plans = { get: vi.fn(), update: vi.fn(), projection: vi.fn(), history: vi.fn() };
  const accountsService = { list: vi.fn() };
  const billsService = { list: vi.fn() };
  const plannedExtras = { create: vi.fn(), update: vi.fn(), remove: vi.fn() };
  /** This month's summary, for the one sentence comparing the plan's extra with what is left. */

  async function render(
    options: {
      role?: HouseholdRole;
      plan?: Plan;
      debts?: readonly Debt[];
      list?: DebtList;
      projection?: Plan;
      /** The hypothetical is a separate request, and it is allowed to fail on its own. */
      projectionFails?: boolean;
      /** The plan's history; absent is a server a release behind, which answers 404. */
      history?: PlanHistory;
      /** The history request fails some other way. */
      historyFails?: boolean;
      /** The household's accounts; an open card offers Pay a card. */
      accounts?: readonly Account[];
      /** The debts removed from the plan, which only `list(true)` answers with. */
      archived?: readonly Debt[];
    } = {},
  ): Promise<ComponentFixture<DebtPlanPage>> {
    auth = fakeAuth({
      ...OWNER,
      household: { ...OWNER_MEMBERSHIP, baseCurrency: 'GBP', role: options.role ?? 'OWNER' },
    });
    for (const fn of [
      ...Object.values(debtsService),
      ...Object.values(plans),
      accountsService.list,
      billsService.list,
      plannedExtras.create,
      plannedExtras.update,
      plannedExtras.remove,
    ]) {
      fn.mockReset();
    }

    const debts = options.debts ?? [CARD, CAR, STUDENT];
    plans.get.mockReturnValue(of(options.plan ?? planOf()));
    plans.history.mockReturnValue(
      options.history
        ? of(options.history)
        : throwError(() => ({ status: options.historyFails ? 500 : 404 })),
    );
    if (options.projectionFails) {
      plans.projection.mockReturnValue(throwError(() => ({ status: 500 })));
    } else {
      plans.projection.mockReturnValue(
        of(
          options.projection ??
            planOf({
              currencies: [
                groupOf({ selected: projectionOf('AVALANCHE', { debtFreeMonth: '2029-03' }) }),
              ],
            }),
        ),
      );
    }
    const open = options.list ?? listOf(debts);
    debtsService.list.mockImplementation((includeArchived?: boolean) =>
      of(includeArchived ? { ...open, debts: [...open.debts, ...(options.archived ?? [])] } : open),
    );
    const accounts = options.accounts ?? [];
    accountsService.list.mockReturnValue(
      of({ content: accounts, page: 0, size: 200, totalElements: accounts.length, totalPages: 1 }),
    );
    billsService.list.mockReturnValue(
      of({ content: [], total: '0', outstanding: '0', overdue: '0', currency: 'GBP' }),
    );

    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
        { provide: DebtsService, useValue: debtsService },
        { provide: DebtPlanService, useValue: plans },
        { provide: AccountsService, useValue: accountsService },
        { provide: BillsService, useValue: billsService },
        { provide: PlannedExtrasService, useValue: plannedExtras },
      ],
    });
    await TestBed.inject(I18nService).use('en-GB');
    const fixture = TestBed.createComponent(DebtPlanPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<DebtPlanPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('names the paid-off debt whose minimum the plan kept, beside the extra', async () => {
    const none = await render();
    expect(text(none)).not.toContain('freed from');

    const one = await render({
      plan: planOf({
        minimums: '460.0000',
        freedAmount: '185.0000',
        freedFrom: [{ debtId: 'deb-1', name: 'Visa', minimum: '185.0000' }],
      }),
    });
    expect(text(one)).toContain('Extra £260.00 · plus £185.00 freed from Visa');

    const two = await render({
      plan: planOf({
        freedAmount: '303.0000',
        freedFrom: [
          { debtId: 'deb-1', name: 'Visa', minimum: '185.0000' },
          { debtId: 'deb-3', name: 'Student loan', minimum: '118.0000' },
        ],
      }),
    });
    expect(text(two)).toContain('Extra £260.00 · plus £303.00 freed from 2 paid-off debts');
  });

  it('shows both strategies whichever one is selected', async () => {
    const fixture = await render({ plan: planOf({ strategy: 'SNOWBALL' }) });

    // Both cards, both with their own date and their own interest total — the comparison is a
    // product requirement, not a view of the selection.
    expect(text(fixture)).toContain('Highest rate first');
    expect(text(fixture)).toContain('Smallest first');
    expect(text(fixture)).toContain('June 2029');
    expect(text(fixture)).toContain('September 2029');
    expect(text(fixture)).toContain('£3,120.00');
    expect(text(fixture)).toContain('£3,900.00');
  });

  it('says which order costs less and which clears the first debt sooner, inventing no difference', async () => {
    const fixture = await render();

    const shown = text(fixture);
    expect(shown).toContain('Highest rate first costs less interest');
    expect(shown).toContain('Smallest first clears the first debt 3 months sooner');
    // The difference between the two totals is never computed in the browser: both figures are on
    // the cards, and £780 is nowhere on the page.
    expect(shown).not.toContain('£780');
  });

  it('carries the counted-once rule with the TOTAL of the minimums', async () => {
    const fixture = await render();

    // 645 — every minimum, which is what "each counted once" is a claim about. The smaller
    // figure (the part no bill row carries) belongs on Bills & Income, with the term it feeds.
    const footer = (fixture.nativeElement as HTMLElement).querySelector('.footer-line');
    expect(footer?.textContent).toContain('£645.00');
    expect(footer?.textContent).toContain('counted once');
  });

  it('explains itself and offers nothing to look at when there is no debt', async () => {
    const fixture = await render({
      debts: [],
      list: listOf([], { owed: '0.0000', debtMinimums: '0.0000' }),
      plan: planOf({ debtCount: 0, currencies: [] }),
    });

    const shown = text(fixture);
    expect(shown).toContain('No debts. Nothing to plan.');
    expect(buttonNamed(fixture.nativeElement as HTMLElement, 'Add a debt')).toBeTruthy();

    // No $0 balance, no chart of nothing, and no debt-free date of today.
    expect(shown).not.toContain('£0.00');
    expect(shown).not.toContain('Debt-free');
    expect(shown).not.toContain('Balance to zero');
    expect((fixture.nativeElement as HTMLElement).querySelector('svg')).toBeNull();
  });

  it('gives a VIEWER every figure and not one control', async () => {
    const fixture = await render({ role: 'VIEWER' });
    const root = fixture.nativeElement as HTMLElement;

    // Everything a member sees.
    expect(text(fixture)).toContain('£26,480.00');
    expect(text(fixture)).toContain('Highest rate first');
    expect(text(fixture)).toContain('Visa');
    expect(text(fixture)).toContain('June 2029');

    // And no write control anywhere — absent, not merely disabled-looking. What is left reads:
    // the table behind the chart, and the ⓘ beside each estimate.
    const buttons = Array.from(root.querySelectorAll('button'))
      .filter((button) => !button.classList.contains('help-button'))
      .map((button) => button.textContent?.trim());
    expect(buttons).toEqual(['Show as a table']);
    expect(root.querySelector('[role="group"]')).toBeNull();
    for (const label of ['Pay a card', 'Add a debt', 'Pay extra', 'Change', 'Plan one']) {
      expect(text(fixture)).not.toContain(label);
    }
    expect(text(fixture)).toContain('Your plan uses Highest rate first');
  });

  it('offers a member the three orders, and saves the one they press with the plan’s version', async () => {
    const fixture = await render({ role: 'MEMBER' });
    plans.update.mockReturnValue(of(planOf({ strategy: 'SNOWBALL', version: 5 })));

    buttonNamed(fixture.nativeElement as HTMLElement, 'Smallest first').click();
    await settle(fixture);

    expect(plans.update).toHaveBeenCalledWith({ version: 4, strategy: 'SNOWBALL' });
  });

  it('keeps the page as it was when a refused write comes back, and says why', async () => {
    const fixture = await render();
    plans.update.mockReturnValue(throwError(() => ({ status: 409 })));

    buttonNamed(fixture.nativeElement as HTMLElement, 'Smallest first').click();
    await settle(fixture);

    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).toBeTruthy();
    expect(text(fixture)).toContain('Visa');
  });

  it('words a negative extra as clearing the debt rather than as a minus beside "extra"', async () => {
    // ADR-0036: a debt owing less than its own minimum clears in month one, so what the plan
    // allocates is LESS than the minimum and `extra` comes back negative.
    const nearlyGone: Debt = { ...CARD, balance: '120.0000', planExtra: '-65.0000' };
    const fixture = await render({
      debts: [nearlyGone],
      list: listOf([nearlyGone]),
      plan: planOf({
        debtCount: 1,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              rungs: [rungOf(nearlyGone, '-65.0000', '120.0000')],
            }),
          }),
        ],
      }),
    });

    const paying = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.rung-meta'),
    ).map((cell) => cell.textContent?.trim());
    expect(paying[0]).toBe("22.9% · £120.00, all that's left to clear it");
    // Not "£185.00 minimum + -£65.00 extra", which is what the allocation literally is.
    expect(text(fixture)).not.toContain('-£65.00');
    expect(text(fixture)).not.toContain('minimum +');
  });

  it('says a rate is not available rather than printing 0%', async () => {
    const noRate: Debt = { ...CARD, apr: null, aprDerivable: false, aprSource: 'SOLVED' };
    const fixture = await render({
      debts: [noRate],
      list: listOf([noRate]),
      plan: planOf({
        debtCount: 1,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              rungs: [
                { ...rungOf(noRate, '260.0000', '445.0000'), apr: null, aprDerivable: false },
              ],
            }),
          }),
        ],
      }),
    });

    expect(text(fixture)).toContain('Rate not available');
    expect(text(fixture)).not.toContain('0%');
  });

  it('asks for a statement instead of showing a year of extrapolation', async () => {
    const stale: Debt = {
      ...CARD,
      balanceSource: 'ESTIMATED',
      balanceStale: true,
      estimatedMonths: 14,
      anchorDate: '2025-09-01',
    };
    const fixture = await render({
      debts: [stale],
      list: listOf([stale]),
      plan: planOf({
        debtCount: 1,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', { rungs: [rungOf(stale, '260.0000', '445.0000')] }),
          }),
        ],
      }),
    });

    const shown = text(fixture);
    expect(shown).toContain('Estimated for over a year');
    expect(shown).toContain('Check a statement');
    expect(shown).not.toContain('14 months assumed');
  });

  it('marks an estimate as an estimate, and never as a confirmed figure', async () => {
    const estimated: Debt = { ...CARD, balanceSource: 'ESTIMATED', estimatedMonths: 3 };
    const fixture = await render({
      debts: [estimated],
      list: listOf([estimated]),
      plan: planOf({
        debtCount: 1,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              rungs: [rungOf(estimated, '260.0000', '445.0000')],
            }),
          }),
        ],
      }),
    });

    expect(text(fixture)).toContain('3 months assumed since you last confirmed it');
    expect(text(fixture)).not.toContain('Confirmed 1');
    expect(text(fixture)).not.toContain('By hand');
    // The rung's chip says Estimate in words: one per figure that is ours, never dropped.
    const chips = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.rung app-chip'),
    );
    expect(chips.map((chip) => chip.textContent?.trim())).toEqual(['Estimate']);
  });

  it('gives a debt that never clears a reason rather than a blank', async () => {
    const underwater: Debt = {
      ...CARD,
      payoffMonth: null,
      monthsLeft: null,
      totalInterestLeft: null,
      projectionReason: 'never-clears',
    };
    const fixture = await render({
      debts: [underwater],
      list: listOf([underwater]),
      plan: planOf({
        debtCount: 1,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              debtFreeMonth: null,
              totalInterest: null,
              reason: 'never-clears',
              rungs: [{ ...rungOf(underwater, '260.0000', '445.0000'), payoffMonth: null }],
            }),
            avalanche: projectionOf('AVALANCHE', {
              debtFreeMonth: null,
              totalInterest: null,
              reason: 'never-clears',
            }),
            snowball: projectionOf('SNOWBALL', {
              debtFreeMonth: null,
              totalInterest: null,
              reason: 'never-clears',
            }),
          }),
        ],
      }),
    });

    const shown = text(fixture);
    expect(shown).toContain('Does not clear');
    expect(shown).toContain('the payment is below the interest');
    // The plan still renders: a plan that refuses to draw because one debt is underwater is a
    // plan nobody can use to fix it.
    expect(shown).toContain('Visa');
    expect(shown).toContain('£645.00');
  });

  it('dates each debt from the plan, never from its own at-minimum projection', async () => {
    // `DebtResponse.payoffMonth` is what this debt does ALONE on its minimum; `rungs[].payoffMonth`
    // is what the plan does with it. On real figures those are years apart, and the at-minimum one
    // under a column headed "Clears" contradicts the page's own debt-free headline.
    const alone: Debt = { ...CARD, payoffMonth: '2034-09' };
    const fixture = await render({
      debts: [alone],
      list: listOf([alone]),
      plan: planOf({
        debtCount: 1,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              debtFreeMonth: '2029-04',
              rungs: [{ ...rungOf(alone, '260.0000', '445.0000'), payoffMonth: '2029-04' }],
            }),
          }),
        ],
      }),
    });

    const shown = text(fixture);
    expect(shown).toContain('Gone April 2029');
    expect(shown).not.toContain('2034');
  });

  it('says when the plan has no date for a debt, with the plan’s own reason', async () => {
    const fixture = await render({
      plan: planOf({
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              debtFreeMonth: null,
              reason: 'never-clears',
              rungs: [{ ...rungOf(CARD, '260.0000', '445.0000'), payoffMonth: null }],
            }),
          }),
        ],
      }),
      debts: [CARD],
      list: listOf([CARD]),
    });

    expect(text(fixture)).toContain('Does not clear');
  });

  describe('with no monthly amount set', () => {
    // Debts with no minimums and no extra: the plan pays nothing, so it ranks nothing, and each
    // debt comes back dated on its own payment — its minimum, unless the household entered one.
    const none = (strategy: StrategyProjection['strategy']): StrategyProjection =>
      projectionOf(strategy, {
        debtFreeMonth: null,
        firstWinMonth: null,
        totalInterest: null,
        reason: 'never-clears',
        rungs: [],
        series: [],
      });
    const unset = planOf({
      monthlyAmount: '0.0000',
      extraAmount: '0.0000',
      currencies: [
        groupOf({
          monthlyAmount: '0.0000',
          surplus: '0.0000',
          selected: none('AVALANCHE'),
          avalanche: none('AVALANCHE'),
          snowball: none('SNOWBALL'),
        }),
      ],
    });
    const onMinimum: Debt = { ...CAR, payment: '342.0000', payoffMonth: '2030-03' };
    const entered: Debt = { ...CARD, payment: '445.0000', paymentSource: 'ENTERED' };
    const underwater: Debt = {
      ...STUDENT,
      payment: '118.0000',
      payoffMonth: null,
      projectionReason: 'never-clears',
    };
    const debts = [entered, onMinimum, underwater];

    it('dates each debt on its own payment, says which payment, and never "No date yet"', async () => {
      const fixture = await render({ plan: unset, debts, list: listOf(debts) });
      const root = fixture.nativeElement as HTMLElement;

      const shown = text(fixture);
      expect(shown).not.toContain('No date yet');
      // The ladder's sentences: the server's own payoffMonth, named for the payment behind it.
      expect(shown).toContain('March 2030 on minimums');
      expect(shown).toContain('April 2027 at £445.00 a month');
      expect(shown).toContain('Does not clear');
      // Each rung's second line: its progress, then the date on its own payment.
      const lines = Array.from(root.querySelectorAll('.rung')).map((row) =>
        row.querySelectorAll('.rung-meta')[1]?.textContent?.trim(),
      );
      expect(lines).toEqual([
        '41.972% paid · April 2027 at £445.00 a month',
        'March 2030 on minimums',
        'Does not clear — the payment is under the interest',
      ]);
    });

    it('points once to where the extra is set', async () => {
      const fixture = await render({ plan: unset, debts, list: listOf(debts) });

      const shown = text(fixture);
      expect(shown.match(/Nothing goes towards these debts/g)).toHaveLength(1);
      expect(shown).toContain('Add an extra.');
    });

    it('tells a VIEWER why, without pointing at a control they do not have', async () => {
      const fixture = await render({ role: 'VIEWER', plan: unset, debts, list: listOf(debts) });

      const shown = text(fixture);
      expect(shown).toContain("dates use each one's own payment");
      expect(shown).not.toContain('Add an extra');
    });

    it('says nothing about it once the plan dates every debt', async () => {
      const fixture = await render();

      expect(text(fixture)).not.toContain('Nothing is put towards these debts');
    });
  });

  it('draws the plan in force alone, keyed as Your plan; the other orders are words', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('polyline')).toHaveLength(1);
    expect(root.querySelector('.chart-legend')?.textContent?.trim()).toBe('Your plan');
    // Each order's own figures are still on the page, under More about this plan.
    expect(text(fixture)).toContain('£3,120.00');
    expect(text(fixture)).toContain('£3,900.00');
  });

  it('puts the chart behind a table of what is still owed each month', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    const table = root.querySelector('.chart-table')?.closest<HTMLElement>('[hidden]');
    expect(table).not.toBeNull();

    buttonNamed(root, 'Show as a table').click();
    await settle(fixture);

    expect(root.querySelector('.chart-table')?.closest('[hidden]')).toBeNull();
    const rows = Array.from(root.querySelectorAll('.chart-table tbody tr')).map((row) =>
      Array.from(row.children).map((cell) => cell.textContent?.trim()),
    );
    expect(rows[0]).toEqual(['November 2026', '£26,480.00']);
  });

  it('shows progress only when there is a starting balance to measure it against', async () => {
    const fixture = await render();

    const shown = text(fixture);
    expect(shown).toContain('41.972% paid');
    expect(shown).not.toContain('0% paid');
  });

  it('keeps progress to a bar and a percentage, leaving the amounts to the detail page', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    // The figures that made the cell three times the width of the figure it explains.
    expect(text(fixture)).not.toContain('£4,470.00 paid off');
    expect(text(fixture)).not.toContain('of £10,650.00');
    // 4,470 of 10,650, in exact minor units, is the bar's width; the words carry the figure.
    const fill = root.querySelector<HTMLElement>('.rung .bar-fill');
    expect(fill?.style.inlineSize).toMatch(/^41\.97\d*%$/);
    expect(fill?.closest('[aria-hidden="true"]')).not.toBeNull();
  });

  it('draws the server minimums-only line beside the plan and says what the extra buys', async () => {
    const fixture = await render({
      plan: planOf({
        currencies: [
          groupOf({
            minimumsOnly: projectionOf('AVALANCHE', {
              debtFreeMonth: '2030-12',
              totalInterest: '5000.0000',
              series: [
                { month: '2026-11', balance: '26480.0000' },
                { month: '2028-11', balance: '16000.0000' },
                { month: '2030-12', balance: '0.0000' },
              ],
            }),
            monthsSavedByExtra: 18,
            interestSavedByExtra: '1880.0000',
          }),
        ],
      }),
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('polyline')).toHaveLength(2);
    expect(root.querySelectorAll('polyline.is-baseline')).toHaveLength(1);
    const keys = Array.from(root.querySelectorAll('.chart-legend li')).map((key) =>
      key.textContent?.trim(),
    );
    expect(keys).toEqual(['Your plan', 'Minimums only']);
    expect(text(fixture)).toContain(
      '18 months sooner and £1,880.00 less interest than with no extra.',
    );
    expect(text(fixture)).toContain('£645.00 minimums + £260.00 extra');
  });

  it('draws no minimums-only line and claims no saving when there is no extra', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('polyline.is-baseline')).toBeNull();
    expect(text(fixture)).not.toContain('Minimums only');
    expect(text(fixture)).not.toContain('than with no extra');
  });

  it('asks the what-if about £50 more extra and reports the answer in months', async () => {
    const fixture = await render();

    expect(plans.projection).toHaveBeenCalledWith({ extraAmount: '310.0000' });
    expect(text(fixture)).toContain('An extra £50.00 a month: debt-free March 2029');
    expect(text(fixture)).toContain('3 months sooner');
  });

  it('still draws the plan when the what-if fails, because the plan is the page', async () => {
    const fixture = await render({ projectionFails: true });

    expect(text(fixture)).toContain('Balance to zero');
    expect(text(fixture)).not.toContain('Adding');
  });

  it('names every currency and promises no combined total', async () => {
    const euro = { ...STUDENT, currency: 'EUR', id: 'd4', rung: 1 };
    const fixture = await render({
      debts: [CARD, euro],
      list: listOf([CARD, euro], { debtCount: 2 }),
      plan: planOf({
        debtCount: 2,
        mixedCurrency: true,
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              rungs: [rungOf(CARD, '260.0000', '445.0000')],
            }),
          }),
          groupOf({
            currency: 'EUR',
            planCurrency: false,
            owed: '9650.0000',
            selected: projectionOf('AVALANCHE', { rungs: [rungOf(euro, '0.0000', '118.0000')] }),
          }),
        ],
      }),
    });

    const shown = text(fixture);
    expect(shown).toContain('several currencies');
    expect(shown).toContain('In EUR');
    expect(shown).toContain('€9,650.00');
  });

  it('opens the dialog on a debt and tells the household when the rate has been released', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.update.mockReturnValue(of({}));

    buttonNamed(root, 'Edit terms').click();
    await settle(fixture);

    const release = root.querySelector<HTMLInputElement>('#debt-apr-solved');
    expect(release).toBeTruthy();
    release!.click();
    release!.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(fixture);

    buttonNamed(root, 'Save').click();
    await settle(fixture);

    // A change to the rate is dated: with no answer given it goes from this month.
    expect(debtsService.update).toHaveBeenCalledWith('d1', {
      version: 3,
      apr: null,
      effectiveMonth: expect.stringMatching(/^\d{4}-\d{2}$/),
    });
    expect(text(fixture)).toContain('now estimated from your other figures');
  });

  it('offers every type when editing a debt, and sends the one picked', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    debtsService.update.mockReturnValue(of({}));

    buttonNamed(root, 'Edit terms').click();
    await settle(fixture);

    const type = root.querySelector<HTMLSelectElement>('#debt-type')!;
    expect([...type.options].map((option) => option.textContent?.trim())).toEqual([
      'Credit card',
      'Line of credit / overdraft',
      'Car loan',
      'Student loan',
      'Mortgage',
      'Personal loan',
      'Medical',
      'Other loan',
    ]);
    type.value = 'MORTGAGE';
    type.dispatchEvent(new Event('change', { bubbles: true }));
    await settle(fixture);

    buttonNamed(root, 'Save').click();
    await settle(fixture);

    expect(debtsService.update).toHaveBeenCalledWith('d1', { version: 3, type: 'MORTGAGE' });
  });

  it('names what the household’s own order costs, which neither card shows', async () => {
    // The two cards are always avalanche and snowball. Under CUSTOM neither is the plan, so
    // without this the page shows two totals nobody is paying and never names the one they are.
    const fixture = await render({
      plan: planOf({
        strategy: 'CUSTOM',
        currencies: [
          groupOf({
            selected: projectionOf('CUSTOM', {
              debtFreeMonth: '2029-06',
              totalInterest: '4570.9800',
              rungs: [
                rungOf(CARD, '260.0000', '445.0000'),
                rungOf(CAR, '0.0000', '342.0000'),
                rungOf(STUDENT, '0.0000', '118.0000'),
              ],
            }),
          }),
        ],
      }),
    });

    const shown = text(fixture);
    expect(shown).toContain('My order: debt-free June 2029, with £4,570.98 of interest');
    // And both cards still carry their own, because the comparison is not a view of the choice.
    expect(shown).toContain('£3,120.00');
    expect(shown).toContain('£3,900.00');
  });

  it('says nothing twice: a named strategy’s cost is on its own card', async () => {
    const fixture = await render();

    expect(text(fixture)).not.toContain('My order: debt-free');
  });

  it('does not say "Your own order order"', async () => {
    const fixture = await render({ plan: planOf({ strategy: 'CUSTOM' }) });

    const list = (fixture.nativeElement as HTMLElement).querySelector('.rungs');
    expect(list?.getAttribute('aria-label')).toBe(
      'Your debts in your own order, with what each pays and when it clears.',
    );
    expect(text(fixture)).not.toContain('order order');
  });

  it('offers no way to rearrange the ladder unless the household owns the order', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    // Under avalanche the order is the strategy's; a control that the next read would undo is a
    // control that does nothing.
    expect(root.querySelectorAll('[aria-label^="Move"]')).toHaveLength(0);
  });

  it('carries the order already on screen when Your own order is chosen', async () => {
    const fixture = await render({ role: 'MEMBER' });
    plans.update.mockReturnValue(of(planOf({ strategy: 'CUSTOM', version: 5 })));

    buttonNamed(fixture.nativeElement as HTMLElement, 'My order').click();
    await settle(fixture);

    // Switching changes nothing until something is moved. Without the order, every debt would be
    // unplaced and the first move would happen against a ladder nobody had seen.
    expect(plans.update).toHaveBeenCalledWith({
      version: 4,
      strategy: 'CUSTOM',
      customOrder: ['d1', 'd2', 'd3'],
    });
  });

  it('moves a rung by sending the whole order, and reads the plan back', async () => {
    const fixture = await render({ plan: planOf({ strategy: 'CUSTOM' }) });
    const root = fixture.nativeElement as HTMLElement;
    plans.update.mockReturnValue(of(planOf({ strategy: 'CUSTOM', version: 5 })));
    plans.get.mockReturnValue(of(planOf({ strategy: 'CUSTOM', version: 5 })));

    const up = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(
      (button) => button.getAttribute('aria-label') === 'Move up: Student loan',
    );
    up!.click();
    await settle(fixture);

    // The whole order, rung 1 first — a debt the list omits has its position cleared.
    expect(plans.update).toHaveBeenCalledWith({
      version: 4,
      strategy: 'CUSTOM',
      customOrder: ['d1', 'd3', 'd2'],
    });
    // Read back rather than spliced: every date on the page depends on the order.
    expect(plans.get).toHaveBeenCalledTimes(2);
  });

  it('names the debt and the direction, and says where it landed', async () => {
    const fixture = await render({ plan: planOf({ strategy: 'CUSTOM' }) });
    const root = fixture.nativeElement as HTMLElement;
    plans.update.mockReturnValue(of(planOf({ strategy: 'CUSTOM', version: 5 })));

    const labels = Array.from(root.querySelectorAll<HTMLButtonElement>('[aria-label^="Move"]')).map(
      (button) => button.getAttribute('aria-label'),
    );
    // The first rung has no up and the last no down; every name says which debt.
    expect(labels).toEqual([
      'Move down: Visa',
      'Move up: Car loan',
      'Move down: Car loan',
      'Move up: Student loan',
    ]);

    const announcer = root.querySelector('[role="status"].visually-hidden');
    expect(announcer?.textContent?.trim()).toBe('');

    Array.from(root.querySelectorAll<HTMLButtonElement>('[aria-label^="Move"]'))
      .find((button) => button.getAttribute('aria-label') === 'Move up: Student loan')!
      .click();
    await settle(fixture);

    expect(announcer?.textContent).toContain('Student loan is now rung 2 of 3');
  });

  it('re-reads and says so when another member moved something first', async () => {
    const fixture = await render({ plan: planOf({ strategy: 'CUSTOM' }) });
    const root = fixture.nativeElement as HTMLElement;
    plans.update.mockReturnValue(throwError(() => ({ status: 409 })));

    Array.from(root.querySelectorAll<HTMLButtonElement>('[aria-label^="Move"]'))
      .find((button) => button.getAttribute('aria-label') === 'Move up: Car loan')!
      .click();
    await settle(fixture);

    expect(root.querySelector('[role="alert"]')).toBeTruthy();
    // Re-read, so the ladder on screen is the one the server has.
    expect(plans.get).toHaveBeenCalledTimes(2);
  });

  it('gives a VIEWER no way to rearrange, even under Your own order', async () => {
    const fixture = await render({ role: 'VIEWER', plan: planOf({ strategy: 'CUSTOM' }) });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('[aria-label^="Move"]')).toHaveLength(0);
    const buttons = Array.from(root.querySelectorAll('button'))
      .filter((button) => !button.classList.contains('help-button'))
      .map((button) => button.textContent?.trim());
    expect(buttons).toEqual(['Show as a table']);
  });

  it('lets a member set the extra, on top of the minimums', async () => {
    const fixture = await render({ role: 'MEMBER' });
    const root = fixture.nativeElement as HTMLElement;
    plans.update.mockReturnValue(of(planOf({ extraAmount: '360.0000', version: 5 })));

    root.querySelector<HTMLButtonElement>('[aria-label="Change the extra"]')!.click();
    await settle(fixture);

    // Filled with the extra, not the total, as a string.
    expect(root.querySelector<HTMLInputElement>('#extra-amount')?.value).toBe('260');
    expect(text(fixture)).toContain('On top of your minimums. Minimums are always paid.');

    type(root, '#extra-amount', '360.00');
    buttonNamed(root, 'Save').click();
    await settle(fixture);

    expect(plans.update).toHaveBeenCalledWith({ version: 4, extraAmount: '360.00' });
  });

  it('takes $0 as the minimums alone, never as a plan below them', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    root.querySelector<HTMLButtonElement>('[aria-label="Change the extra"]')!.click();
    await settle(fixture);
    type(root, '#extra-amount', '0');
    buttonNamed(root, 'Save').click();
    await settle(fixture);

    expect(plans.update).toHaveBeenCalledWith({ version: 4, extraAmount: '0' });
  });

  it('asks the server for nothing when the amount did not actually change', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    root.querySelector<HTMLButtonElement>('[aria-label="Change the extra"]')!.click();
    await settle(fixture);
    // 260 and 260.0000 are the same money; patching for no reason would bump the version.
    type(root, '#extra-amount', '260');
    buttonNamed(root, 'Save').click();
    await settle(fixture);

    expect(plans.update).not.toHaveBeenCalled();
  });

  it('offers a VIEWER no way to change the extra', async () => {
    const fixture = await render({ role: 'VIEWER' });

    expect(text(fixture)).toContain('a month committed');
    expect(text(fixture)).not.toContain('Add an extra');
  });

  it('lists each debt once, in the order the plan pays them', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    const names = Array.from(root.querySelectorAll('.rung-name')).map((cell) =>
      cell.textContent?.trim(),
    );
    const rungs = Array.from(root.querySelectorAll('.rung-number')).map((cell) =>
      cell.textContent?.replace('Rung', '').trim(),
    );
    expect(names).toEqual(['Visa', 'Car loan', 'Student loan']);
    expect(rungs).toEqual(['1', '2', '3']);
  });

  // ------------------------------------------------- payoff markers, roll-over, groups, saving

  it('marks each rung on Balance to zero in the month of its Clears, and lists them all', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    const listed = Array.from(root.querySelectorAll('.chart-markers li')).map((item) =>
      item.textContent?.trim(),
    );
    const clears = Array.from(root.querySelectorAll('.rung')).map(
      (row) => row.textContent?.match(/Gone (\w+ \d{4})/)?.[1],
    );
    expect(listed).toEqual([
      'Visa · April 2027',
      'Car loan · February 2029',
      'Student loan · June 2029',
    ]);
    expect(listed.map((label) => label?.split(' · ')[1])).toEqual(clears);
    expect(root.querySelectorAll('line.chart-mark.is-many')).toHaveLength(3);
    expect(root.querySelector('.chart-markers')?.getAttribute('aria-label')).toBe(
      'When each debt clears',
    );
  });

  it('names a group of several on the marker of the last of them to clear', async () => {
    const fixture = await render({
      plan: planOf({
        groups: [
          {
            type: 'CAR_LOAN',
            currency: 'GBP',
            debtCount: 2,
            owed: '20300.0000',
            debtFreeMonth: '2029-02',
            paidOffMonth: null,
            reason: null,
            series: [],
            seriesMonthStride: 1,
            interestSaved: null,
          },
        ],
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              rungs: [
                rungOf(CARD, '260.0000', '445.0000'),
                { ...rungOf(CAR, '0.0000', '342.0000'), type: 'CAR_LOAN' },
              ],
            }),
          }),
        ],
      }),
    });

    expect(text(fixture)).toContain('Car loan debts · February 2029');
  });

  it('says from when and from where money rolls onto a rung, and which takes none', async () => {
    const fixture = await render({
      plan: planOf({
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', {
              rungs: [
                rungOf(CARD, '260.0000', '445.0000'),
                {
                  ...rungOf(CAR, '0.0000', '342.0000'),
                  rollOver: {
                    fromMonth: '2027-04',
                    afterDebtId: CARD.id,
                    afterName: 'Visa',
                    amount: '787.0000',
                    ownPayment: '342.0000',
                    rolledIn: '445.0000',
                  },
                },
                { ...rungOf(STUDENT, '0.0000', '118.0000'), noRollOver: true },
              ],
              returned: { fromMonth: '2029-02', amount: '787.0000' },
            }),
          }),
        ],
      }),
    });

    expect(text(fixture)).toContain('£787.00 once Visa is gone');
    expect(text(fixture)).toContain('Nothing rolls onto this debt');
    expect(text(fixture)).toContain(
      "From February 2029, £787.00 a month is no longer needed and stays in What's left.",
    );
  });

  it('says when snowball gives the same date', async () => {
    const fixture = await render({
      plan: planOf({
        currencies: [groupOf({ snowball: projectionOf('SNOWBALL', { debtFreeMonth: '2029-06' }) })],
      }),
    });

    expect(text(fixture)).toContain('Smallest first gives the same date.');
  });

  it('compares snowball with the plan in force, not with avalanche', async () => {
    // Your own order finishes later than both named orders, which agree with each other.
    const own = await render({
      plan: planOf({
        strategy: 'CUSTOM',
        currencies: [
          groupOf({
            selected: projectionOf('CUSTOM', { debtFreeMonth: '2029-09' }),
            snowball: projectionOf('SNOWBALL', { debtFreeMonth: '2029-06' }),
          }),
        ],
      }),
    });
    expect(text(own)).not.toContain('Smallest first gives the same date.');

    const snowball = await render({ plan: planOf({ strategy: 'SNOWBALL' }) });
    expect(text(snowball)).not.toContain('Smallest first gives the same date.');
  });

  it('lists each type soonest first and shows the saving as the server’s subtraction', async () => {
    const saved = {
      baselineInterest: '9100.0000',
      planInterest: '3120.0000',
      saved: '5980.0000',
      baselinePayoffMonth: '2034-09',
      planPayoffMonth: '2029-06',
      monthsSooner: 63,
      reason: null,
    };
    const type = (name: string, debtFreeMonth: string | null, paidOffMonth: string | null) => ({
      type: name,
      currency: 'GBP',
      debtCount: 1,
      owed: '6180.0000',
      debtFreeMonth,
      paidOffMonth,
      reason: null,
      series: [],
      seriesMonthStride: 1,
      interestSaved: null,
    });
    const fixture = await render({
      plan: planOf({
        groups: [
          type('PERSONAL_LOAN', null, '2026-06'),
          type('CREDIT_CARD', '2027-04', null),
          type('STUDENT_LOAN', '2029-06', null),
        ],
        currencies: [groupOf({ interestSaved: saved, beforeAfter: null })],
      }),
    });
    const root = fixture.nativeElement as HTMLElement;

    const groups = Array.from(root.querySelectorAll('.type-group')).map((item) =>
      item.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(groups[0]).toContain('Personal loan');
    expect(groups[0]).toContain('Paid off June 2026');
    expect(groups[1]).toContain('Debt-free April 2027');
    expect(groups[2]).toContain('Debt-free June 2029');
    expect(text(fixture)).toContain(
      'You save £9,100.00 − £3,120.00 = £5,980.00, and finish 63 months sooner.',
    );
    expect(text(fixture)).toContain('Estimate: interest is balance');
  });

  it('leaves a debt with no rate out of the totals and says so, never as a saving', async () => {
    const total = {
      baselineInterest: '9100.0000',
      planInterest: '3120.0000',
      saved: '5980.0000',
      baselinePayoffMonth: '2034-09',
      planPayoffMonth: '2029-06',
      monthsSooner: 63,
      reason: null,
      excludedNoRate: 1,
    };
    const noRate = {
      baselineInterest: null,
      planInterest: null,
      saved: null,
      baselinePayoffMonth: null,
      planPayoffMonth: null,
      monthsSooner: null,
      reason: 'rate-unknown',
      excludedNoRate: 1,
    };
    const type = (name: string, interestSaved: typeof total | typeof noRate) => ({
      type: name,
      currency: 'GBP',
      debtCount: 1,
      owed: '6180.0000',
      debtFreeMonth: '2029-06',
      paidOffMonth: null,
      reason: null,
      series: [],
      seriesMonthStride: 1,
      interestSaved,
    });
    const fixture = await render({
      plan: planOf({
        groups: [type('CREDIT_CARD', total), type('PERSONAL_LOAN', noRate)],
        currencies: [groupOf({ interestSaved: total, beforeAfter: null })],
      }),
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(text(fixture)).toContain('This excludes 1 debt with no rate.');
    const groups = Array.from(root.querySelectorAll('.type-group')).map((item) =>
      item.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(groups.find((group) => group?.includes('Credit card'))).toContain(
      'Saves £5,980.00 vs each at its own minimum (1 debt with no rate excluded).',
    );
    expect(groups.find((group) => group?.includes('Personal loan'))).toContain(
      'Add the interest rate to see interest saved.',
    );
    expect(groups.find((group) => group?.includes('Personal loan'))).not.toContain('£0.00');
  });

  describe('actual progress and the Today line', () => {
    const HISTORY: PlanHistory = {
      currency: 'GBP',
      startsOn: '2026-06-30',
      startsWith: { part: 'DEBT', name: 'Visa' },
      points: [
        { day: '2026-06-30', balance: '28000.0000' },
        { day: '2026-10-31', balance: '27000.0000' },
        { day: '2026-11-15', balance: '26480.0000' },
      ],
      milestones: [
        {
          day: '2026-08-01',
          kind: 'PLAN_CHANGED',
          debtName: null,
          strategy: 'SNOWBALL',
          monthlyAmount: '905.0000',
          previousStrategy: 'AVALANCHE',
          previousMonthlyAmount: '805.0000',
        },
        {
          day: '2026-09-10',
          kind: 'PAID_OFF',
          debtName: 'Store card',
          strategy: null,
          monthlyAmount: null,
          previousStrategy: null,
          previousMonthlyAmount: null,
        },
      ],
      paidByMonth: [
        { month: '2026-09', paid: '900.0000' },
        { month: '2026-10', paid: '905.0000' },
      ],
    };

    const roots = async (options: Parameters<typeof render>[0] = {}) => {
      const fixture = await render({ history: HISTORY, ...options });
      return fixture.nativeElement as HTMLElement;
    };

    /** Where every drawn line goes: if these match, the chart is the same chart. */
    const lines = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('.chart-plot polyline')).map((line) =>
        line.getAttribute('points'),
      );

    const legend = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('.chart-legend li')).map((item) =>
        item.textContent?.replace(/\s+/g, ' ').trim(),
      );

    it('draws a solid Actual line before the projections, keyed on its own', async () => {
      const root = await roots();

      expect(root.querySelector('.chart-plot')?.getAttribute('aria-describedby')).toBeTruthy();
      expect(legend(root)[0]).toBe('Actual');
      expect(legend(root)[1]).toBe('Your plan');
      // Actual, and the plan in force.
      expect(root.querySelectorAll('.chart-plot polyline')).toHaveLength(2);
      const said =
        root.querySelector(
          `#${root.querySelector('.chart-plot')?.getAttribute('aria-describedby')}`,
        )?.textContent ?? '';
      expect(said).toContain('Actual: £28,000.00 on');
      expect(said).toContain('£26,480.00 on');
    });

    it('starts the projections at the server’s today, not the first of this month', async () => {
      const root = await roots();

      // Today is the last point of the history; the projections begin there, so the Actual line
      // meets them rather than leaving a gap or overlapping them.
      const actual = root.querySelectorAll('.chart-plot polyline')[0].getAttribute('points') ?? '';
      const projection =
        root.querySelectorAll('.chart-plot polyline')[1].getAttribute('points') ?? '';
      const lastActual = actual.trim().split(' ').pop()?.split(',')[0];
      const firstProjection = projection.trim().split(' ')[0].split(',')[0];
      expect(firstProjection).toBe(lastActual);
    });

    it('marks Today, and lists the milestones worded from the server’s fields', async () => {
      const root = await roots();

      const labels = Array.from(root.querySelectorAll('.chart-marker-label')).map((label) =>
        label.textContent?.trim(),
      );
      expect(labels).toContain('Today');
      const listed = Array.from(root.querySelectorAll('.chart-markers li')).map((item) =>
        item.textContent?.trim(),
      );
      expect(listed.some((item) => item?.startsWith('Switched to snowball · Monthly total'))).toBe(
        true,
      );
      expect(listed.some((item) => item?.startsWith('Store card paid off'))).toBe(true);
      expect(listed).toContain('Today');
      expect(root.querySelector('.chart-markers')?.getAttribute('aria-label')).toBe(
        'Today, milestones and payoffs',
      );
    });

    it('says where the line starts, and has a range switch that asks the server again', async () => {
      const fixture = await render({ history: HISTORY });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.textContent).toContain('Actual progress starts');
      expect(root.textContent).toContain("when Visa's balance was first recorded");
      expect(buttonNamed(root, 'All').getAttribute('aria-pressed')).toBe('true');
      expect(plans.history).toHaveBeenLastCalledWith('all');

      buttonNamed(root, '1 year').click();
      await settle(fixture);

      expect(plans.history).toHaveBeenLastCalledWith('1y');
      expect(buttonNamed(root, '1 year').getAttribute('aria-pressed')).toBe('true');
    });

    it('lists what was paid each month, most recent first', async () => {
      const root = await roots();

      const rows = Array.from(root.querySelectorAll('.paid-table tbody tr')).map((row) =>
        Array.from(row.children).map((cell) => cell.textContent?.trim()),
      );
      expect(rows).toEqual([
        ['October 2026', '£905.00'],
        ['September 2026', '£900.00'],
      ]);
      expect(root.querySelector('.paid-toggle')).toBeNull();
    });

    it('shows twelve months and a show-all when more have passed', async () => {
      const months = Array.from({ length: 15 }, (_, index) => ({
        month: `${2025 + Math.floor((index + 6) / 12)}-${String(((index + 6) % 12) + 1).padStart(2, '0')}`,
        paid: '900.0000',
      }));
      const fixture = await render({ history: { ...HISTORY, paidByMonth: months } });
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelectorAll('.paid-table tbody tr')).toHaveLength(12);
      const more = buttonNamed(root, 'Show all 15 months');
      expect(more.getAttribute('aria-expanded')).toBe('false');
      more.click();
      await settle(fixture);

      expect(root.querySelectorAll('.paid-table tbody tr')).toHaveLength(15);
      expect(buttonNamed(root, 'Show the last 12 months').getAttribute('aria-expanded')).toBe(
        'true',
      );
    });

    it('with no history yet shows the projections and one hint, never an error', async () => {
      const root = await roots({
        history: {
          currency: 'GBP',
          startsOn: null,
          startsWith: null,
          points: [],
          milestones: [],
          paidByMonth: [],
        },
      });

      expect(root.textContent).toContain('The progress line appears once the plan has history');
      expect(root.querySelector('[role="alert"]')).toBeNull();
      expect(legend(root)).not.toContain('Actual');
      expect(lines(root)).toEqual(lines(await roots({ history: undefined })));
      expect(root.querySelector('.ranges')).toBeNull();
      expect(root.querySelector('.paid-table')).toBeNull();
    });

    it.each([
      ['a server a release behind', false],
      ['a history that fails', true],
    ])('keeps the old chart exactly as it was for %s', async (_name, fails) => {
      const root = await roots({ history: undefined, historyFails: fails });

      expect(legend(root)).not.toContain('Actual');
      expect(root.querySelector('.ranges')).toBeNull();
      expect(root.querySelector('.paid-table')).toBeNull();
      const labels = Array.from(root.querySelectorAll('.chart-marker-label')).map((label) =>
        label.textContent?.trim(),
      );
      expect(labels).not.toContain('Today');
      expect(root.querySelector('[role="alert"]')).toBeNull();
      expect(root.querySelector('.chart-markers')?.getAttribute('aria-label') ?? '').not.toContain(
        'Today',
      );
    });

    it('draws nothing of the history for a plan in another currency', async () => {
      const root = await roots({ history: { ...HISTORY, currency: 'EUR' } });

      expect(legend(root)).not.toContain('Actual');
    });
  });

  describe('planned extra payments (#68)', () => {
    const planned = (over: Parameters<typeof extra>[0] = {}) =>
      extra({ currency: 'GBP', debtId: 'd1', debtName: 'Visa', ...over });
    const withExtras = (...rows: ReturnType<typeof extra>[]) => planOf({ plannedExtras: rows });
    const root = (fixture: ComponentFixture<DebtPlanPage>) => fixture.nativeElement as HTMLElement;
    const upcoming = (fixture: ComponentFixture<DebtPlanPage>) =>
      Array.from(root(fixture).querySelectorAll('.extras li')).map(
        (row) => row.textContent?.replace(/\s+/g, ' ').trim() ?? '',
      );

    it('lists the upcoming planned extras under the chart, each with what it is for', async () => {
      const fixture = await render({
        plan: withExtras(
          planned({ paid: '500.0000', remaining: '1500.0000', note: 'bonus' }),
          planned({
            id: 'pe-2',
            month: '2099-01',
            debtId: null,
            debtName: null,
            amount: '300.0000',
            remaining: '300.0000',
            target: { debtId: 'd1', name: 'Visa', reason: null },
          }),
        ),
      });

      const rows = upcoming(fixture);
      expect(rows).toHaveLength(2);
      expect(rows[0]).toContain('£2,000.00 to Visa');
      expect(rows[0]).toContain('Planned for December 2026 · £500.00 of £2,000.00 paid');
      expect(rows[0]).toContain('bonus');
      expect(rows[0]).toContain(
        "When a £1,500.00 payment reaches Visa, Nightjar Budget asks if it's this one.",
      );
      expect(rows[1]).toContain('£300.00 to Visa');
      expect(rows[1]).toContain('Let the plan decide (Visa in January 2099)');
      expect(rows[1]).not.toContain('now)');
      expect(rows[1]).toContain('Planned for January 2099 · waiting for the payment');
    });

    it('says a row no debt can take is not needed, and why', async () => {
      const fixture = await render({
        plan: withExtras(
          planned({
            debtId: null,
            debtName: null,
            notNeeded: true,
            counted: '0.0000',
            target: { debtId: null, name: null, reason: 'no-rung' },
          }),
        ),
      });

      expect(upcoming(fixture)[0]).toContain('Let the plan decide');
      expect(upcoming(fixture)[0]).toContain('Not needed');
      expect(upcoming(fixture)[0]).toContain('does not count it');
      // Nothing can take it, so nothing is waiting for a payment and nobody is asked.
      expect(upcoming(fixture)[0]).not.toContain('Nightjar Budget asks');
      expect(root(fixture).querySelector('a[aria-label^="I\'ve paid it"]')).toBeNull();
    });

    it('says where a paid-off debt’s row goes instead', async () => {
      const fixture = await render({
        plan: withExtras(
          planned({ target: { debtId: 'd2', name: 'Car loan', reason: 'paid-off' } }),
        ),
      });

      expect(upcoming(fixture)[0]).toContain('Visa is paid off by then, so this goes to Car loan.');
    });

    it('draws no list with no rows, and none from a server a release behind', async () => {
      const none = await render({ plan: withExtras() });
      expect(root(none).querySelector('.extras')).toBeNull();

      const older = await render();
      expect(root(older).querySelector('.extras')).toBeNull();
      // The plan's own monthly extra is always its own row.
      expect(text(older)).toContain('£260.00 every month');
      expect(text(older)).toContain('Goes to the debt at the top of the order.');
    });

    describe('changing and deleting a planned extra (#124)', () => {
      beforeEach(() => {
        vi.useFakeTimers({ toFake: ['Date'] });
        vi.setSystemTime(new Date(2026, 11, 15, 9, 0));
      });
      afterEach(() => vi.useRealTimers());

      const row = (fixture: ComponentFixture<DebtPlanPage>, index = 0) =>
        root(fixture).querySelectorAll('.extras li')[index] as HTMLElement;
      const button = (fixture: ComponentFixture<DebtPlanPage>, name: RegExp, index = 0) =>
        Array.from(row(fixture, index).querySelectorAll('button')).find((one) =>
          name.test(one.getAttribute('aria-label') ?? ''),
        ) ?? null;
      const decide = () =>
        planned({
          id: 'pe-2',
          debtId: null,
          debtName: null,
          amount: '300.0000',
          remaining: '300.0000',
          target: { debtId: 'd1', name: 'Visa', reason: null },
        });

      it('offers a member Edit and Delete on each row, and a viewer nothing', async () => {
        const member = await render({ plan: withExtras(planned(), decide()) });
        expect(button(member, /^Change the planned extra/, 0)).not.toBeNull();
        expect(button(member, /^Delete the planned extra/, 0)).not.toBeNull();
        expect(button(member, /^Change the planned extra/, 1)).not.toBeNull();

        const viewer = await render({ role: 'VIEWER', plan: withExtras(planned(), decide()) });
        expect(row(viewer).querySelectorAll('button')).toHaveLength(0);
      });

      it('offers a row for a month that has passed Delete and no Edit', async () => {
        const fixture = await render({ plan: withExtras(planned({ month: '2026-10' })) });

        expect(button(fixture, /^Change the planned extra/)).toBeNull();
        expect(button(fixture, /^Delete the planned extra/)).not.toBeNull();
      });

      it('opens Edit prefilled, and saves only what changed with the version read', async () => {
        const fixture = await render({ plan: withExtras(decide()) });
        plannedExtras.update.mockReturnValue(of({}));

        button(fixture, /^Change the planned extra/)!.click();
        await settle(fixture);
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        expect(dialog.querySelector<HTMLInputElement>('#planned-extra-amount')!.value).toBe('300');
        // A Let the plan decide row has no debt, and the picker says so.
        expect(dialog.querySelector<HTMLSelectElement>('#planned-extra-debt')!.value).toBe('');

        type(dialog, '#planned-extra-amount', '450');
        await settle(fixture);
        buttonNamed(dialog, /^\s*Save\s*$/).click();
        await settle(fixture);

        expect(plannedExtras.update).toHaveBeenCalledWith('pe-2', { version: 3, amount: '450' });
        expect(plans.get).toHaveBeenCalledTimes(2);
        expect(text(fixture)).toContain('Planned extra saved.');
      });

      it('locks the month and the debt on a row with payments counted toward it', async () => {
        const fixture = await render({
          plan: withExtras(planned({ paid: '500.0000', remaining: '1500.0000' })),
        });

        button(fixture, /^Change the planned extra/)!.click();
        await settle(fixture);
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        expect(dialog.querySelector<HTMLSelectElement>('#planned-extra-debt')!.disabled).toBe(true);
        expect(dialog.querySelector<HTMLInputElement>('#planned-extra-month')!.disabled).toBe(true);
      });

      it('confirms before deleting, then reads the plan again', async () => {
        const fixture = await render({ plan: withExtras(decide()) });
        plannedExtras.remove.mockReturnValue(of(undefined));

        button(fixture, /^Delete the planned extra/)!.click();
        await settle(fixture);
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        expect(dialog.textContent).toContain('Delete this planned extra?');
        expect(plannedExtras.remove).not.toHaveBeenCalled();

        buttonNamed(dialog, /^\s*Delete\s*$/).click();
        await settle(fixture);

        expect(plannedExtras.remove).toHaveBeenCalledWith('pe-2');
        expect(plans.get).toHaveBeenCalledTimes(2);
        expect(root(fixture).querySelector('dialog')).toBeNull();
        expect(text(fixture)).toContain('Planned extra deleted.');
      });

      it('says the server’s refusal when a row cannot be changed, and keeps the row', async () => {
        const fixture = await render({ plan: withExtras(planned({ paid: '500.0000' })) });
        plannedExtras.update.mockReturnValue(
          throwError(() => apiError(422, 'planned-extra-has-payments', { reason: 'below-paid' })),
        );

        button(fixture, /^Change the planned extra/)!.click();
        await settle(fixture);
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        type(dialog, '#planned-extra-amount', '100');
        await settle(fixture);
        buttonNamed(dialog, /^\s*Save\s*$/).click();
        await settle(fixture);

        expect(root(fixture).querySelector('dialog [role="alert"]')).not.toBeNull();
        expect(plans.get).toHaveBeenCalledTimes(1);
      });
    });

    it('shows what part of each month went to a planned extra, only when there was one', async () => {
      const fixture = await render({
        history: {
          currency: 'GBP',
          startsOn: '2026-08-01',
          startsWith: { part: 'DEBT', name: 'Visa' },
          points: [{ day: '2026-08-01', balance: '6180.0000' }],
          milestones: [],
          paidByMonth: [
            { month: '2026-09', paid: '900.0000', plannedExtra: null },
            { month: '2026-10', paid: '905.0000', plannedExtra: '200.0000' },
            { month: '2026-11', paid: '905.0000', plannedExtra: '0.0000' },
            { month: '2026-12', paid: '905.0000' },
          ],
        },
      });

      const rows = Array.from(root(fixture).querySelectorAll('.paid-table tbody tr')).map((row) =>
        row.textContent?.replace(/\s+/g, ' ').trim(),
      );
      expect(rows).toEqual([
        'December 2026 £905.00',
        'November 2026 £905.00',
        'October 2026 £905.00 of which planned extra £200.00',
        'September 2026 £900.00',
      ]);
    });

    it('offers Pay extra on each debt, opening the debt page’s form, to a member only', async () => {
      const owner = await render();
      const links = Array.from(
        root(owner).querySelectorAll<HTMLAnchorElement>('a[aria-label^="Pay extra on"]'),
      );
      // The table and the ladder each carry one per debt; only one structure is shown at a time.
      expect(links.map((link) => link.getAttribute('aria-label'))).toContain('Pay extra on Visa');
      expect(links[0].getAttribute('href')).toBe('/debt-plan/d1?payExtra=1');

      const viewer = await render({ role: 'VIEWER' });
      expect(root(viewer).querySelector('a[aria-label^="Pay extra on"]')).toBeNull();
    });

    it('offers Pay extra on a card’s debt too, which opens Pay a card there (#172)', async () => {
      const fromCard: Debt = { ...CARD, balanceFromAccount: true, accountId: 'acct-1' };
      const fixture = await render({ debts: [fromCard, CAR, STUDENT] });

      const names = Array.from(root(fixture).querySelectorAll('a[aria-label^="Pay extra on"]')).map(
        (link) => link.getAttribute('aria-label'),
      );
      expect(names).toContain('Pay extra on Visa');
    });
  });

  describe('redesign (A): the plan card, the Interest card and Planned extras', () => {
    const saved = {
      baselineInterest: '6674.6900',
      planInterest: '2880.4100',
      saved: '3794.2800',
      baselinePayoffMonth: '2030-12',
      planPayoffMonth: '2029-06',
      monthsSooner: 18,
      reason: null,
    };
    const root = (fixture: ComponentFixture<DebtPlanPage>) => fixture.nativeElement as HTMLElement;
    const card = (fixture: ComponentFixture<DebtPlanPage>) =>
      root(fixture).querySelector('.plan-card')?.textContent?.replace(/\s+/g, ' ') ?? '';
    const chipsIn = (element: Element | null | undefined) =>
      Array.from(element?.querySelectorAll('app-chip') ?? []).map((chip) =>
        chip.textContent?.trim(),
      );

    it('says when the plan clears every debt, what is left and how much sooner', async () => {
      const fixture = await render({
        plan: planOf({ currencies: [groupOf({ interestSaved: saved })] }),
      });

      expect(card(fixture)).toContain('On this plan');
      expect(card(fixture)).toContain('Debt-free by June 2029.');
      expect(card(fixture)).toContain('£26,480.00 to go across 3 debts.');
      expect(card(fixture)).toContain("That's 18 months sooner than minimums only.");
      const figures = Array.from(root(fixture).querySelectorAll('.plan-figure')).map((one) => [
        one.querySelector('dt')?.textContent?.trim(),
        one.querySelector('.figure-amount')?.textContent?.trim(),
      ]);
      expect(figures).toEqual([
        ['Each month', '£905.00'],
        ['Minimums', '£645.00'],
        ['Your extra', '£260.00'],
        ['Interest saved', '£3,794.28'],
      ]);
    });

    it('says a plan that does not clear is below the minimums, with Change the plan', async () => {
      const below = planOf({
        currencies: [
          groupOf({
            selected: projectionOf('AVALANCHE', { debtFreeMonth: null, reason: 'never-clears' }),
          }),
        ],
      });
      const member = await render({ plan: below });
      expect(card(member)).toContain("Below the minimums. This plan doesn't clear your debts.");
      expect(card(member)).not.toContain('Debt-free by');
      buttonNamed(root(member), 'Change the plan').click();
      await settle(member);
      expect(root(member).querySelector('#extra-amount')).not.toBeNull();

      const viewer = await render({ role: 'VIEWER', plan: below });
      expect(card(viewer)).toContain('Below the minimums.');
      expect(card(viewer)).not.toContain('Change the plan');
    });

    it.each([
      [null, null],
      [0, null],
      [1, "That's 1 month sooner than minimums only."],
    ])('leaves out how much sooner when it is %s', async (months, said) => {
      const fixture = await render({
        plan: planOf({
          currencies: [groupOf({ interestSaved: { ...saved, monthsSooner: months } })],
        }),
      });
      if (said === null) {
        expect(card(fixture)).not.toContain('sooner');
      } else {
        expect(card(fixture)).toContain(said);
      }
    });

    it('never drops the Estimate chip from Interest saved on the plan card', async () => {
      const fixture = await render({
        plan: planOf({ currencies: [groupOf({ interestSaved: saved })] }),
      });

      const figure = Array.from(root(fixture).querySelectorAll('.plan-figure')).find((one) =>
        one.textContent?.includes('Interest saved'),
      );
      expect(chipsIn(figure)).toEqual(['Estimate']);
      expect(figure?.querySelector('.help-button')).not.toBeNull();
      // The other three are the household's own figures, not estimates.
      expect(chipsIn(root(fixture).querySelector('.plan-figures'))).toEqual(['Estimate']);
    });

    it.each([
      ['Minimums only', '£6,674.69'],
      ['Your plan', '£2,880.41'],
      ['You save', '£3,794.28'],
    ])('never drops the Estimate chip from %s on the Interest card', async (label, amount) => {
      const fixture = await render({
        plan: planOf({ currencies: [groupOf({ interestSaved: saved })] }),
      });

      const row = Array.from(root(fixture).querySelectorAll('.interest-row')).find(
        (one) => one.querySelector('dt')?.textContent?.trim() === label,
      );
      expect(row?.textContent).toContain(amount);
      expect(chipsIn(row)).toEqual(['Estimate']);
    });

    it('shows why there is no saving instead of a figure, and no Interest saved figure', async () => {
      const fixture = await render({
        plan: planOf({
          currencies: [
            groupOf({ interestSaved: { ...saved, saved: null, reason: 'baseline-never-clears' } }),
          ],
        }),
      });

      expect(card(fixture)).not.toContain('Interest saved');
      expect(root(fixture).querySelectorAll('.interest-row')).toHaveLength(0);
      expect(text(fixture)).toContain(
        'No saving to show: at its own minimum, a debt never clears.',
      );
    });

    it('chips each balance by where it comes from: by hand with its date, or the bank', async () => {
      const bank: Debt = { ...CAR, balanceSource: 'LINKED_STATEMENT' };
      const fixture = await render({ debts: [CARD, bank, STUDENT] });

      const chips = Array.from(root(fixture).querySelectorAll('.rung')).map((row) => chipsIn(row));
      expect(chips).toEqual([['By hand · 1 Sept 2026'], ['Bank'], ['By hand · 1 Sept 2026']]);
    });

    describe('planned extras', () => {
      beforeEach(() => {
        vi.useFakeTimers({ toFake: ['Date'] });
        vi.setSystemTime(new Date(2026, 11, 15, 9, 0));
      });
      afterEach(() => vi.useRealTimers());

      const planned = (over: Parameters<typeof extra>[0] = {}) =>
        extra({ currency: 'GBP', debtId: 'd1', debtName: 'Visa', ...over });
      const paidIt = (fixture: ComponentFixture<DebtPlanPage>) =>
        root(fixture).querySelector<HTMLAnchorElement>('a[aria-label^="I\'ve paid it"]');

      it('offers I’ve paid it on this month’s unpaid extra, opening the debt’s Pay extra', async () => {
        const fixture = await render({ plan: planOf({ plannedExtras: [planned()] }) });

        expect(paidIt(fixture)?.getAttribute('href')).toBe('/debt-plan/d1?payExtra=pe-1');
        expect(paidIt(fixture)?.getAttribute('aria-label')).toBe("I've paid it: £2,000.00 to Visa");
      });

      it('sends a Let the plan decide extra to the debt the plan gives it', async () => {
        const decide = planned({
          debtId: null,
          debtName: null,
          target: { debtId: 'd2', name: 'Car loan', reason: null },
        });
        const fixture = await render({ plan: planOf({ plannedExtras: [decide] }) });

        expect(paidIt(fixture)?.getAttribute('href')).toBe('/debt-plan/d2?payExtra=pe-1');
      });

      it.each([
        ['a later month', { month: '2027-02' }],
        ['a paid one', { paid: '2000.0000', remaining: '0.0000' }],
      ])('offers no I’ve paid it on %s', async (_name, over) => {
        const fixture = await render({ plan: planOf({ plannedExtras: [planned(over)] }) });

        expect(paidIt(fixture)).toBeNull();
      });

      it('gives a VIEWER the extras and none of their controls', async () => {
        const fixture = await render({
          role: 'VIEWER',
          plan: planOf({ plannedExtras: [planned()] }),
        });

        expect(text(fixture)).toContain('£2,000.00 to Visa');
        expect(paidIt(fixture)).toBeNull();
        expect(text(fixture)).not.toContain('Plan one');
        expect(root(fixture).querySelector('[aria-label^="Change"]')).toBeNull();
      });

      it('plans one with the same request the planned-extra sheet always sent', async () => {
        const fixture = await render();
        plannedExtras.create.mockReturnValue(of({}));

        buttonNamed(root(fixture), 'Plan one').click();
        await settle(fixture);
        const dialog = root(fixture).querySelector('dialog') as HTMLElement;
        type(dialog, '#planned-extra-amount', '400');
        await settle(fixture);
        buttonNamed(dialog, /^\s*Save\s*$/).click();
        await settle(fixture);

        expect(plannedExtras.create).toHaveBeenCalledWith({ month: '2026-12', amount: '400' });
        expect(plans.get).toHaveBeenCalledTimes(2);
        expect(text(fixture)).toContain('Planned extra added.');
      });
    });

    it('offers Pay a card beside Add a debt when there is an open card, to a member only', async () => {
      const visaCard = { id: 'acct-1', type: 'CREDIT_CARD', archived: false } as Account;
      const member = await render({ accounts: [visaCard] });
      expect(buttonNamed(root(member), 'Pay a card')).toBeTruthy();

      const none = await render();
      expect(text(none)).not.toContain('Pay a card');

      const viewer = await render({ role: 'VIEWER', accounts: [visaCard] });
      expect(text(viewer)).not.toContain('Pay a card');
    });
  });

  describe('Remove from plan and Put back', () => {
    it('removes a debt from the plan from its row, after a plain confirm', async () => {
      const fixture = await render();
      const root = fixture.nativeElement as HTMLElement;
      debtsService.archive.mockReturnValue(of({ debt: { ...CAR, archived: true } }));

      const menu = Array.from(root.querySelectorAll('app-debt-more-menu')).find((one) =>
        one.textContent?.includes(CAR.name),
      ) as HTMLElement;
      buttonNamed(menu, 'Remove from plan').click();
      await settle(fixture);

      const dialog = root.querySelector('dialog') as HTMLElement;
      expect(dialog.textContent).toContain(`Remove ${CAR.name} from the plan?`);
      expect(dialog.textContent).toContain(
        'It leaves the plan and net worth. Its history is kept, and you can put it back.',
      );
      buttonNamed(dialog, 'Remove from plan').click();
      await settle(fixture);

      expect(debtsService.archive).toHaveBeenCalledWith(CAR.id);
      expect(text(fixture)).toContain('Removed from the plan. Its history is kept.');
    });

    it('lists archived debts behind Show N archived, each with Put back', async () => {
      const gone: Debt = {
        ...STUDENT,
        id: 'd9',
        name: 'Old store card',
        archived: true,
        rung: null,
      };
      const fixture = await render({ archived: [gone] });
      const root = fixture.nativeElement as HTMLElement;
      debtsService.unarchive.mockReturnValue(of({ debt: { ...gone, archived: false } }));

      expect(text(fixture)).not.toContain('Old store card');
      buttonNamed(root, 'Show 1 archived').click();
      await settle(fixture);
      expect(text(fixture)).toContain('Old store card');
      expect(text(fixture)).toContain('Out of the plan and net worth.');
      buttonNamed(root, 'Put back').click();
      await settle(fixture);

      expect(debtsService.unarchive).toHaveBeenCalledWith('d9');
      expect(text(fixture)).toContain('Back in the plan.');
    });

    it('still offers Show archived when every debt is archived, and no writes to a viewer', async () => {
      const gone: Debt = { ...CARD, archived: true, rung: null };
      const empty = await render({
        debts: [],
        list: listOf([], { owed: '0.0000', debtMinimums: '0.0000' }),
        archived: [gone],
      });
      expect(text(empty)).toContain('Show 1 archived');

      const viewer = await render({ role: 'VIEWER', archived: [gone] });
      const root = viewer.nativeElement as HTMLElement;
      expect(root.querySelector('app-debt-more-menu')).toBeNull();
      buttonNamed(root, 'Show 1 archived').click();
      await settle(viewer);
      expect(text(viewer)).toContain(gone.name);
      expect(text(viewer)).not.toContain('Put back');
    });
  });
});
