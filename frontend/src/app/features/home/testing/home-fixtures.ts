import { Page } from '../../../core/auth.models';
import { Account } from '../../accounts/data/account.models';
import {
  Bill,
  BillOccurrence,
  BillsPage,
  IncomeList,
  IncomeSource,
  Paycheck,
  PeriodSummary,
} from '../../bills/data/bills.models';
import { Week } from '../../check-in/data/check-in.models';
import { CurrencyGroup, Plan, StrategyProjection } from '../../debt/data/debt.models';
import { Envelope, EnvelopePage } from '../../envelopes/data/envelope.models';
import { Goal, GoalPage } from '../../goals/data/goal.models';
import {
  CategorySpending,
  CurrencySpending,
  SpendingByCategory,
} from '../../insights/data/reports.models';

/** Test data for Home's specs: one household in pounds, November 2026. */

export const SUMMARY: PeriodSummary = {
  period: '2026-11',
  income: '3200.0000',
  bills: '1200.0000',
  billsOutstanding: '266.0000',
  billsOverdue: '0.0000',
  envelopesAllocated: '750.0000',
  owed: '26480.0000',
  debtCount: 3,
  debtMinimums: '645.0000',
  debtMinimumsNotInBills: '303.0000',
  goalsSetAside: '110.0000',
  goalsCounted: 1,
  debtPlanExtra: null,
  debtPlanExtraExceedsLeft: false,
  left: '837.0000',
  currency: 'GBP',
};

/**
 * The same month from a server that sends `committed` and its parts (ADR-0049): every part an
 * invented figure, `900 + 750 + 603 + 110 = 2363 = income − left`.
 */
export const WITH_PARTS: PeriodSummary = {
  ...SUMMARY,
  committed: '2363.0000',
  billsExcludingDebts: '900.0000',
  debtPayments: '603.0000',
  overPlan: '0.0000',
  notInPlan: '0.0000',
};

/** Over plan: £900.00 spent past the envelopes and £117.00 nothing planned for. */
export const OVER_PLAN: PeriodSummary = {
  ...WITH_PARTS,
  overPlan: '900.0000',
  notInPlan: '117.0000',
  committed: '3380.0000',
  left: '-180.0000',
};

export const NOTHING_PLANNED: PeriodSummary = {
  ...SUMMARY,
  income: '0.0000',
  bills: '0.0000',
  billsOutstanding: '0.0000',
  envelopesAllocated: '0.0000',
  owed: '0.0000',
  debtCount: 0,
  debtMinimums: '0.0000',
  debtMinimumsNotInBills: '0.0000',
  goalsSetAside: '0',
  goalsCounted: 0,
  left: '0.0000',
};

export function occurrence(dueDate: string, options: Partial<BillOccurrence> = {}): BillOccurrence {
  return {
    billId: 'b1',
    dueDate,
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
    ...options,
  };
}

export function bill(
  id: string,
  name: string,
  occurrences: BillOccurrence[],
  options: Partial<Bill> = {},
): Bill {
  return {
    id,
    name,
    categoryId: null,
    categoryName: null,
    categoryParentName: null,
    expectedAmount: occurrences[0]?.expectedAmount ?? '0.0000',
    currency: 'GBP',
    schedule: { kind: 'MONTHLY', dayOfMonth: 1, month: null, dayOfWeek: null, anchorDate: null },
    amountVaries: false,
    tolerance: null,
    active: true,
    occurrences: occurrences.map((one) => ({ ...one, billId: id })),
    createdAt: '2026-08-01T09:00:00Z',
    updatedAt: '2026-08-01T09:00:00Z',
    version: 1,
    ...options,
  };
}

export function billsPage(bills: readonly Bill[]): BillsPage {
  return { content: [...bills], total: '0', outstanding: '0', overdue: '0', currency: 'GBP' };
}

export function paycheck(payDate: string, options: Partial<Paycheck> = {}): Paycheck {
  return {
    incomeSourceId: 'inc-1',
    payDate,
    plannedAmount: '1600.0000',
    receivedAmount: null,
    currency: 'GBP',
    transactionId: null,
    received: false,
    ...options,
  };
}

/** An income source paying into Current unless `options` says otherwise. */
export function income(
  id: string,
  name: string,
  paychecks: Paycheck[],
  options: Partial<IncomeSource> = {},
): IncomeSource {
  return {
    id,
    name,
    amount: paychecks[0]?.plannedAmount ?? '0.0000',
    currency: 'GBP',
    payKind: 'FIXED',
    hourlyRate: null,
    minHours: null,
    maxHours: null,
    maxAmount: null,
    schedule: { kind: 'MONTHLY', dayOfMonth: 25, month: null, dayOfWeek: null, anchorDate: null },
    accountId: 'acc-Current',
    accountName: 'Current',
    sourceOfTruth: 'MANUAL_ESTIMATE',
    active: true,
    startDate: null,
    endDate: null,
    dates: paychecks.map((one) => one.payDate),
    paychecks: paychecks.map((one) => ({ ...one, incomeSourceId: id })),
    expectedForPeriod: '0.0000',
    createdAt: '2026-01-01T09:00:00Z',
    updatedAt: '2026-01-01T09:00:00Z',
    version: 1,
    ...options,
  };
}

export function incomeList(sources: readonly IncomeSource[]): IncomeList {
  return { content: [...sources], total: '0', currency: 'GBP' };
}

export function envelope(name: string, amount: string, remaining: string): Envelope {
  return {
    id: `env-${name}`,
    name,
    period: '2026-11',
    categoryId: null,
    categoryName: null,
    categoryParentName: null,
    amount,
    spent: '0.0000',
    remaining,
    currency: 'GBP',
    entryCount: 0,
    empty: false,
    archived: false,
    createdAt: '2026-11-01T09:00:00Z',
    updatedAt: '2026-11-01T09:00:00Z',
    version: 1,
  };
}

export function envelopePage(envelopes: readonly Envelope[]): EnvelopePage {
  return {
    content: [...envelopes],
    totalAllocated: '0',
    totalSpent: '0',
    totalRemaining: '0',
    currency: 'GBP',
    page: 0,
    size: 200,
    totalElements: envelopes.length,
    totalPages: envelopes.length === 0 ? 0 : 1,
  };
}

export function account(name: string, balance: string, options: Partial<Account> = {}): Account {
  return {
    id: `acc-${name}`,
    name,
    lastFour: null,
    type: 'CHECKING',
    currency: 'GBP',
    openingBalance: '0.0000',
    balance,
    archived: false,
    createdAt: '2026-01-01T09:00:00Z',
    updatedAt: '2026-01-01T09:00:00Z',
    version: 1,
    ...options,
  };
}

export function pageOf<T>(content: readonly T[]): Page<T> {
  return {
    content: [...content],
    page: 0,
    size: 50,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
  };
}

export function goal(
  name: string,
  saved: string,
  target: string,
  options: Partial<Goal> = {},
): Goal {
  return {
    id: `gol-${name}`,
    name,
    currency: 'GBP',
    targetAmount: target,
    targetMonth: null,
    startingAmount: '0.0000',
    saved,
    remaining: '0.0000',
    reached: false,
    overdue: false,
    accountId: null,
    thisPeriod: { period: '2026-11', planned: '0', recorded: '0', stillToCome: '0' },
    monthlyContribution: '0.0000',
    projection: {
      projectedMonth: null,
      projectedReason: null,
      requiredMonthly: null,
      requiredReason: null,
    },
    archived: false,
    createdAt: '2026-01-05T09:00:00Z',
    updatedAt: '2026-08-01T09:00:00Z',
    version: 1,
    ...options,
  };
}

export function goalPage(goals: readonly Goal[]): GoalPage {
  return pageOf(goals);
}

function projection(debtFreeMonth: string | null): StrategyProjection {
  return {
    strategy: 'AVALANCHE',
    debtFreeMonth,
    firstWinMonth: null,
    totalInterest: null,
    reason: null,
    rungs: [],
    series: [],
    seriesMonthStride: 1,
  };
}

export function group(
  currency: string,
  owed: string,
  debtFreeMonth: string | null,
  planCurrency = true,
): CurrencyGroup {
  return {
    currency,
    planCurrency,
    monthlyAmount: '905.0000',
    minimums: '645.0000',
    surplus: '260.0000',
    owed,
    belowMinimums: false,
    selected: projection(debtFreeMonth),
    avalanche: projection(debtFreeMonth),
    snowball: projection(debtFreeMonth),
    minimumsOnly: null,
    monthsSavedByExtra: null,
    interestSavedByExtra: null,
  };
}

export function plan(options: Partial<Plan> = {}): Plan {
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
    currencies: [group('GBP', '26480.0000', '2029-03')],
    version: 1,
    ...options,
  };
}

/** A week not started, with three charges waiting on a category. */
export const WEEK: Week = {
  week: '2026-W48',
  weekStart: '2026-11-23',
  weekEnd: '2026-11-29',
  windowStart: '2026-11-23',
  status: 'NOT_STARTED',
  version: null,
  basis: null,
  startedBy: null,
  completedAt: null,
  completedBy: null,
  currency: 'GBP',
  otherCurrencyRows: 0,
  byRule: { categorized: 0, charges: 0 },
  steps: [
    {
      step: 'CATEGORIZE',
      answered: false,
      questions: 3,
      answeredCount: 0,
      items: [],
      income: null,
      more: null,
      weekSpending: null,
      bills: null,
      stillToPay: null,
      billChoices: null,
      figures: null,
      choices: null,
      dueNextWeek: null,
      streak: null,
    },
  ],
  snapshot: null,
  outcome: [],
};

/** A top-level category row: `share` is set for positive spending, `null` otherwise. */
export function categoryRow(
  id: string,
  name: string,
  spending: string,
  share: string | null = '0.1000',
): CategorySpending {
  return {
    categoryId: id,
    name,
    archived: false,
    spending,
    comparedSpending: '0.0000',
    change: null,
    share,
    direct: spending,
    children: [],
  };
}

export function spendingGroup(
  currency: string,
  spending: string,
  categories: readonly CategorySpending[],
  options: Partial<CurrencySpending> = {},
): CurrencySpending {
  return {
    currency,
    spending,
    comparedSpending: '1000.0000',
    categories,
    uncategorised: { spending: '0.0000', count: 0 },
    ...options,
  };
}

export function spendingReport(...currencies: CurrencySpending[]): SpendingByCategory {
  return {
    from: '2026-11-01',
    to: '2026-11-30',
    comparedFrom: '2026-10-01',
    comparedTo: '2026-10-31',
    complete: false,
    baseCurrency: 'GBP',
    currencies,
  };
}
