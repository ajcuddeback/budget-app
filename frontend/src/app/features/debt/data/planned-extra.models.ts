/**
 * Planned extra payments (#68, ADR-0057): an amount for one month, for one debt or for *Let the
 * plan decide*. Months are `YYYY-MM`; amounts are strings and are never parsed (ADR-0006).
 */

/** Where a planned extra's money goes now. Derived on every read, never stored. */
export interface PlannedExtraTarget {
  /** The debt that takes the money now, or `null` when none can. */
  debtId: string | null;
  name: string | null;
  /** `null` when `debtId` takes it; else `archived`, `paid-off` or `no-rung`. */
  reason: string | null;
}

export interface PlannedExtra {
  id: string;
  /** `null` is *Let the plan decide*. */
  debtId: string | null;
  debtName: string | null;
  /** `YYYY-MM`. */
  month: string;
  currency: string;
  amount: string;
  note: string | null;
  /** The parts of payments linked to it. */
  paid: string;
  /** What is left of `amount`, never below zero. */
  remaining: string;
  /**
   * What the **plan** counts: nothing for a past month, `remaining` for the current one, `amount`
   * for a later one. The budget's own figure is `BreakdownPlannedExtra.counted`.
   */
  counted: string;
  target: PlannedExtraTarget | null;
  /** Only on the plan's upcoming list: no rung can take the money. */
  notNeeded?: boolean | null;
  version: number;
}

export interface PlannedExtraPage {
  content: PlannedExtra[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface CreatePlannedExtraRequest {
  /** Absent for *Let the plan decide*. */
  debtId?: string;
  month: string;
  amount: string;
  note?: string;
}

/** A change. `debtId` and `note` are three-way: absent leaves it, `null` clears it. */
export interface UpdatePlannedExtraRequest {
  version: number;
  month?: string;
  amount?: string;
  debtId?: string | null;
  note?: string | null;
}

/** What the add and edit sheet holds. `debtId` of `''` is *Let the plan decide*. */
export interface PlannedExtraFormValue {
  debtId: string;
  /** `YYYY-MM`. */
  month: string;
  amount: string;
  note: string;
}

/** The part of a payment that fulfils a planned extra, as the log form carries it. */
export interface PlannedExtraLink {
  plannedExtraId: string;
  plannedExtraPart: string;
}

/**
 * How a limit's `maximum` is reached that month, as the server worked it out: plain money strings in
 * the limit's currency. `opening + interest - planPayment - otherExtras`, floored at `0`, is the
 * maximum. Never recomputed here.
 */
export interface PlannedExtraFigures {
  opening: string;
  interest: string;
  planPayment: string;
  otherExtras: string;
}

/** One debt's ceiling for a month. `debtId` of `null` is *Let the plan decide*, the whole pool. */
export interface PlannedExtraLimit {
  debtId: string | null;
  currency: string;
  /** The most that month can take without overpaying; `0` when the plan has it cleared by then. */
  maximum: string;
  /**
   * On *Let the plan decide*'s entry only (#134): the debt its money pays in the month asked, the
   * first rung that still owes at the start of it. Absent when no rung does, and from an older
   * server.
   */
  targetDebtId?: string;
  targetName?: string;
  /**
   * The debt's figures that month (the target's, on *Let the plan decide*). Absent when the plan has
   * no row for it then, and from an older server.
   */
  figures?: PlannedExtraFigures;
}

/** `GET /api/debt-plan/planned-extras/limits`: the plan-decides entry first (#128). */
export interface PlannedExtraLimits {
  /** `YYYY-MM`. */
  month: string;
  limits: PlannedExtraLimit[];
}
