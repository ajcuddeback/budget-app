import { currentPeriod, shiftPeriod } from '../core/period';
import {
  Comparison,
  ComparisonRun,
  Figures,
  Scenario,
  ScenarioChange,
} from '../features/planner/data/planner.models';

/** Shapes for the planner's specs. The figures are the server's: nothing here adds money. */

export const REAL_FIGURES: Figures = {
  income: '3200.0000',
  billsExcludingDebts: '1450.0000',
  envelopesAllocated: '600.0000',
  debtPayments: '0.0000',
  goalsSetAside: '0.0000',
  committed: '2050.0000',
  left: '1150.0000',
};

export const SCENARIO_FIGURES: Figures = {
  ...REAL_FIGURES,
  billsExcludingDebts: '1500.0000',
  committed: '2100.0000',
  left: '1100.0000',
};

export const DIFFERENCE: Figures = {
  income: '0.0000',
  billsExcludingDebts: '50.0000',
  envelopesAllocated: '0.0000',
  debtPayments: '0.0000',
  goalsSetAside: '0.0000',
  committed: '50.0000',
  left: '-50.0000',
};

export function change(overrides: Partial<ScenarioChange> = {}): ScenarioChange {
  return {
    id: 'c1',
    seq: 1,
    kind: 'EDIT',
    targetType: 'BILL',
    targetId: 'b1',
    targetName: 'Rent',
    status: 'APPLIES',
    payload: { expectedAmount: '1500.0000' },
    createdAt: '2026-12-04T09:00:00Z',
    ...overrides,
  };
}

export function comparison(overrides: Partial<Comparison> = {}): Comparison {
  return {
    month: '2027-01',
    currency: 'USD',
    real: REAL_FIGURES,
    scenario: SCENARIO_FIGURES,
    difference: DIFFERENCE,
    bills: [{ id: 'b1', name: 'Rent', real: '1450.0000', scenario: '1500.0000', mark: 'EDITED' }],
    income: [{ id: 'i1', name: 'Salary', real: '3200.0000', scenario: '3200.0000', mark: null }],
    envelopes: [],
    debtPlanExtra: { real: '0.0000', scenario: '0.0000', mark: null },
    changes: [change()],
    note: null,
    ...overrides,
  };
}

export function scenario(overrides: Partial<Scenario> = {}): Scenario {
  return {
    id: 's1',
    name: 'Pay the car off early',
    createdBy: 'u1',
    changeCount: 1,
    needsLookCount: 0,
    createdAt: '2026-12-01T09:00:00Z',
    updatedAt: '2026-12-02T09:00:00Z',
    version: 2,
    changes: [],
    ...overrides,
  };
}

/** Twelve months from next month, each the one-month fixture's figures. */
export function run(overrides: Partial<ComparisonRun> = {}): ComparisonRun {
  const months = Array.from({ length: 12 }, (_, i) => ({
    month: shiftPeriod(currentPeriod(), i + 1),
    real: REAL_FIGURES,
    scenario: SCENARIO_FIGURES,
    difference: DIFFERENCE,
  }));
  return {
    currency: 'USD',
    months,
    realDebtFree: null,
    scenarioDebtFree: null,
    ...overrides,
  };
}
