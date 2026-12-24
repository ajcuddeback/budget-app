import { Schedule, ScheduleRequest } from '../../bills/data/schedule.models';

/** The planner's wire shapes (`docs/features/planner.md`, API). Amounts are strings (ADR-0006). */

export const TARGET_TYPES = ['BILL', 'INCOME', 'ENVELOPE', 'DEBT_PLAN', 'GOAL'] as const;
export type TargetType = (typeof TARGET_TYPES)[number];

export type ChangeKind = 'ADD' | 'EDIT' | 'REMOVE';

/** `TARGET_CHANGED` still applies; `TARGET_GONE` and `UNREADABLE` are skipped and shown. */
export type ChangeStatus = 'APPLIES' | 'TARGET_CHANGED' | 'TARGET_GONE' | 'UNREADABLE';

export type LineMark = 'ADDED' | 'EDITED' | 'REMOVED' | 'STALE';

/** What a change sets, by kind and target. Only the fields that kind uses are present. */
export interface ChangePayload {
  name?: string;
  /** A bill's amount. */
  expectedAmount?: string;
  /** An income source's or an envelope's amount. */
  amount?: string;
  /** The debt plan's extra on top of the minimums. */
  extraAmount?: string;
  schedule?: ScheduleRequest;
  startDate?: string;
  /**
   * An income or bill edit's amount takes effect from this date. `null` clears one a bill change
   * had (#85): left out, the server keeps it.
   */
  effectiveFrom?: string | null;
  /**
   * Retiring an income source: its last pay date. A bill's end date (#85); `null` clears one a
   * bill change had, and left out, the server keeps it.
   */
  endDate?: string | null;
  /** An added envelope's month, `YYYY-MM`. */
  month?: string;
  /** A goal's plan changes from this month on, `YYYY-MM` (#136). */
  fromPeriod?: string;
  /** A goal's monthly set-aside from `fromPeriod`; `0` pauses it. */
  monthlyAmount?: string;
}

export interface ScenarioChange {
  id: string;
  seq: number;
  kind: ChangeKind;
  targetType: TargetType;
  targetId: string | null;
  targetName: string | null;
  status: ChangeStatus;
  payload: ChangePayload;
  createdAt: string;
  /** On the removal of a bill that pays a debt: that debt's minimum goes too, in the scenario only. */
  debtRemoved?: DebtRemoved | null;
}

/** The debt a removed bill pays (#135). */
export interface DebtRemoved {
  debtId: string;
  debtName: string;
}

export interface Scenario {
  id: string;
  name: string;
  createdBy: string | null;
  changeCount: number;
  needsLookCount: number;
  createdAt: string;
  updatedAt: string;
  version: number;
  /** Empty in a list. */
  changes: ScenarioChange[];
}

export interface Figures {
  income: string;
  billsExcludingDebts: string;
  envelopesAllocated: string;
  debtPayments: string;
  goalsSetAside: string;
  committed: string;
  left: string;
  /** New with ADR-0064; absent from an older server. */
  overPlan?: string;
  notInPlan?: string;
}

/** One bill, income source or envelope in the chosen month. `null` where it is not on that side. */
export interface ComparisonLine {
  id: string;
  name: string;
  real: string | null;
  scenario: string | null;
  mark: LineMark | null;
  /** On a removed bill that pays a debt: that debt's minimum goes too, in the scenario only. */
  debtRemoved?: DebtRemoved | null;
  /** On a goal the scenario pauses (a monthly amount of 0): the month it is paused from, `YYYY-MM`. */
  pausedFrom?: string | null;
  /** The line's change no longer applies as written (#91). Absent from an older server. */
  needsLook?: boolean;
  /**
   * Worked out on the client from the scenario's changes, not sent: on a goal whose change starts
   * after the month shown, that change's month and monthly amount (so the line can say so).
   */
  startsLater?: { fromPeriod: string; monthlyAmount: string; pauses: boolean } | null;
}

export interface DebtPlanLine {
  real: string | null;
  scenario: string | null;
  mark: LineMark | null;
  /** As on `ComparisonLine`. */
  needsLook?: boolean;
}

/** A code the client words (ADR-0023). The message is an English fallback and is not shown. */
export interface ComparisonNote {
  code: string;
  message: string;
}

export interface Comparison {
  /** `YYYY-MM`. */
  month: string;
  currency: string;
  real: Figures;
  scenario: Figures;
  /** Scenario less real, worked out by the server. The client never subtracts money. */
  difference: Figures;
  bills: ComparisonLine[];
  income: ComparisonLine[];
  envelopes: ComparisonLine[];
  /** Each unarchived goal's set-aside for the month (#136). Absent from an older server. */
  goals?: ComparisonLine[];
  debtPlanExtra: DebtPlanLine;
  changes: ScenarioChange[];
  note: ComparisonNote | null;
}

/** One month of the run: each side's figures and scenario less real, all from the server. */
export interface RunMonth {
  /** `YYYY-MM`. */
  month: string;
  real: Figures;
  scenario: Figures;
  difference: Figures;
}

/** The next 12 months, real beside scenario (#86). */
export interface ComparisonRun {
  currency: string;
  /** Next month first. */
  months: RunMonth[];
  /** `YYYY-MM`, when the real plan clears its last debt; null when one never clears or none. */
  realDebtFree: string | null;
  scenarioDebtFree: string | null;
}

export interface CreateScenarioRequest {
  name: string;
  copyOf?: string;
}

export interface RenameScenarioRequest {
  name: string;
  version: number;
}

export interface CreateChangeRequest {
  kind: ChangeKind;
  targetType: TargetType;
  targetId?: string;
  payload: ChangePayload;
}

export interface ApplyChangeRequest {
  /** The real item's version the confirmation showed. Required for an edit or a removal. */
  targetVersion?: number;
  /** The device's date, `YYYY-MM-DD`. */
  today: string;
}

export interface AppliedChange {
  kind: ChangeKind;
  targetType: TargetType;
  targetId: string | null;
  scenario: Scenario;
}

/** The household's limits (ADR-0061), mirrored so the page says so before the server does. */
export const MAX_SCENARIOS = 10;
export const MAX_CHANGES = 100;
/** This month and 24 months ahead. */
export const MONTHS_AHEAD = 24;

/** The real item a change is about, as an edit's form and the confirmation read it. */
export interface RealItem {
  name: string;
  /** The amount in the field the change sets. */
  amount: string;
  schedule: Schedule | null;
  startDate: string | null;
  /** A bill's last day, `YYYY-MM-DD`, or none (#85). Absent for anything else. */
  endDate?: string | null;
  /** The date a bill change's amount applies from, when the form starts from one (#85). */
  effectiveFrom?: string | null;
  version: number;
  /** A goal's plan: the month the amount is read for, `YYYY-MM` (#136). */
  period?: string | null;
}
