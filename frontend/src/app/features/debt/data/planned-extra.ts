import { compareAmounts, sameAmount, trimAmount } from '../../../core/money';
import { Plan } from './debt.models';
import {
  CreatePlannedExtraRequest,
  PlannedExtra,
  PlannedExtraFormValue,
  UpdatePlannedExtraRequest,
} from './planned-extra.models';

/** How far along a planned extra is, said as one of three sentences. */
export type PlannedExtraProgress = 'unpaid' | 'partly' | 'paid';

/**
 * Whether anything has been paid against a row, and whether it is all paid. Ordering only: the
 * server sends `paid` and `remaining`, and nothing here produces a figure (ADR-0006).
 */
export function plannedExtraProgress(row: PlannedExtra): PlannedExtraProgress {
  if (sameAmount(row.remaining, '0')) {
    return 'paid';
  }
  return sameAmount(row.paid, '0') ? 'unpaid' : 'partly';
}

/** A row for a month before this one is history: shown, deletable, never changed. */
export function isPastMonth(month: string, currentMonth: string): boolean {
  return month < currentMonth;
}

/** Payments are counted toward the row, so it cannot move, change debt or drop below them. */
export function hasPaymentsLinked(row: PlannedExtra): boolean {
  return !sameAmount(row.paid, '0');
}

/**
 * The create request for the sheet. `debtId` is left out for *Let the plan decide*, and a blank
 * note is left out too.
 */
export function buildCreatePlannedExtra(form: PlannedExtraFormValue): CreatePlannedExtraRequest {
  const request: CreatePlannedExtraRequest = {
    month: form.month,
    amount: form.amount.trim(),
  };
  if (form.debtId !== '') {
    request.debtId = form.debtId;
  }
  const note = form.note.trim();
  if (note !== '') {
    request.note = note;
  }
  return request;
}

/**
 * Only what changed, with the version that was read. A field that did not change is **absent**, and
 * a row's debt or note is `null` only when the household cleared it: the server reads absent and
 * `null` as different instructions.
 */
export function buildUpdatePlannedExtra(
  before: PlannedExtra,
  form: PlannedExtraFormValue,
): UpdatePlannedExtraRequest {
  const patch: UpdatePlannedExtraRequest = { version: before.version };
  if (form.month !== before.month) {
    patch.month = form.month;
  }
  const amount = form.amount.trim();
  if (!sameAmount(amount, before.amount)) {
    patch.amount = amount;
  }
  const debtId = form.debtId === '' ? null : form.debtId;
  if (debtId !== before.debtId) {
    patch.debtId = debtId;
  }
  const note = form.note.trim();
  if (note !== (before.note ?? '')) {
    patch.note = note === '' ? null : note;
  }
  return patch;
}

/** Whether a patch carries anything beyond the version it has to carry. */
export function plannedExtraPatchIsEmpty(patch: UpdatePlannedExtraRequest): boolean {
  return Object.keys(patch).length === 1;
}

/**
 * The planned extras a payment to `debtId` dated in `month` could count toward: unpaid ones for
 * that month, the debt's own and the *Let the plan decide* ones whose target is this debt now.
 * Earliest first, the way the server lists them.
 */
export function openExtrasFor(
  rows: readonly PlannedExtra[],
  debtId: string,
  month: string,
): PlannedExtra[] {
  return rows.filter(
    (row) =>
      row.month === month &&
      !sameAmount(row.remaining, '0') &&
      (row.debtId === debtId || (row.debtId === null && row.target?.debtId === debtId)),
  );
}

/**
 * The open planned extra a payment of `debtId` in `month` counts toward: the one the person picked
 * (the row's *I've paid it*, #186) when it is still open there, else the first. `null` for none.
 */
export function chosenExtra(
  rows: readonly PlannedExtra[],
  debtId: string,
  month: string,
  picked: string | null,
): PlannedExtra | null {
  const open = openExtrasFor(rows, debtId, month);
  return open.find((row) => row.id === picked) ?? open[0] ?? null;
}

/**
 * What to pre-fill as the part: what is left of the planned extra, capped at the payment. A payment
 * that is not yet a figure leaves the whole of what is left. Comparison only, never arithmetic.
 */
export function defaultExtraPart(remaining: string, payment: string): string {
  const order = compareAmounts(payment.trim(), remaining);
  // Trimmed of trailing zeros like the amount field is: the same figure, written the way somebody
  // about to edit it would write it.
  return trimAmount(order !== null && order < 0 ? payment.trim() : remaining);
}

/**
 * The name *Let the plan decide* would go to now: the first rung of the base-currency ladder that
 * takes roll-over. `null` when there is none, and the picker then says nothing about it.
 */
export function planTopRungName(plan: Plan | null): string | null {
  const group = plan?.currencies.find((one) => one.planCurrency) ?? null;
  const rung = group?.selected.rungs.find((one) => !one.noRollOver) ?? null;
  return rung?.name ?? null;
}

/**
 * Where a *Let the plan decide* row pays, worded for its month (#134): *"(X now)"* in the current
 * month and *"(X in June 2027)"* in a later one, because the rung that owes changes as they clear.
 */
export type PoolLabel =
  | { readonly kind: 'now'; readonly name: string }
  | { readonly kind: 'in'; readonly name: string; readonly month: string }
  | { readonly kind: 'none' };

/** The label for a pool row in {@code month}, given the name the server said it pays. */
export function poolLabelFor(
  name: string | null | undefined,
  month: string,
  current: string,
): PoolLabel {
  if (!name) {
    return { kind: 'none' };
  }
  return month > current ? { kind: 'in', name, month } : { kind: 'now', name };
}
