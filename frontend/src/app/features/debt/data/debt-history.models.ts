import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { sameAmount } from '../../../core/money';
import {
  ChartMarker,
  ChartPoint,
  ChartSeries,
} from '../../../shared/components/line-chart.component';
import { SeriesPoint, isPayoffStrategy } from './debt.models';

/**
 * `GET /api/debt-plan/history` and a debt's kept balances (docs/features/debt-plan.md, "Actual
 * progress and the Today line"). Every amount is a string and stays one: nothing here parses a
 * figure, and the only thing that ever becomes a number is the chart's own plotting (ADR-0006).
 */

export const PLAN_HISTORY_RANGES = ['1y', 'all'] as const;
export type PlanHistoryRange = (typeof PLAN_HISTORY_RANGES)[number];

export interface PlanHistoryPoint {
  /** `YYYY-MM-DD`, in the instance time zone. The last one is today, live. */
  day: string;
  balance: string;
}

export type PlanMilestoneKind = 'PAID_OFF' | 'PLAN_CHANGED';

export interface PlanMilestone {
  day: string;
  kind: PlanMilestoneKind;
  /** A `PAID_OFF` names its debt. */
  debtName: string | null;
  /** A `PLAN_CHANGED` carries the plan after the change and before it. No extra: not stored. */
  strategy: string | null;
  monthlyAmount: string | null;
  previousStrategy: string | null;
  previousMonthlyAmount: string | null;
}

export interface PlanMonthPaid {
  /** `YYYY-MM`. */
  month: string;
  paid: string;
  /** Of `paid`, the parts of payments linked to planned extras (#68). `null` or absent with none. */
  plannedExtra?: string | null;
}

export interface PlanHistory {
  currency: string;
  /** The first day of the Actual line, or null when there is no plan history yet. */
  startsOn: string | null;
  /** What sets it: the plan's first save, or a debt's first known balance. */
  startsWith: { part: 'PLAN' | 'DEBT'; name: string | null } | null;
  /** Oldest first. A day before the start is absent, not zero. */
  points: PlanHistoryPoint[];
  milestones: PlanMilestone[];
  /** Passed months, oldest first. */
  paidByMonth: PlanMonthPaid[];
}

/**
 * One kept balance of a debt. `removable` is true for all but the current balance (#74); an older
 * server marks old statements only.
 */
export interface KeptBalance {
  id: string;
  /** `YYYY-MM-DD`. */
  date: string;
  balance: string;
  /** `PAST_STATEMENT`, or another kept balance's source. Never matched for permission: see `removable`. */
  source: string;
  removable: boolean;
}

export interface KeptBalancePage {
  content: KeptBalance[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** `POST /api/debts/{id}/past-balances`. The balance is a decimal string. */
export interface PastBalanceRequest {
  date: string;
  balance: string;
}

// ---------------------------------------------------------------------------- chart composition

/** What the composition needs from the page: words and formats, already in the viewer's locale. */
export interface HistoryWords {
  t(key: MessageKey, params?: MessageParams): string;
  money(amount: string): string;
  /** A `YYYY-MM-DD` day. */
  date(day: string): string;
}

/** The Actual line is drawn from two points; with fewer there is no line. */
export function hasActualLine(history: PlanHistory | null): history is PlanHistory {
  return history !== null && history.startsOn !== null && history.points.length >= 2;
}

/**
 * The solid, day-placed Actual line. Every point is placed by its own day, exactly as the server
 * returned it. `null` before there is history to draw.
 */
export function actualSeries(history: PlanHistory | null, words: HistoryWords): ChartSeries | null {
  if (!hasActualLine(history)) {
    return null;
  }
  const first = history.points[0];
  const last = history.points[history.points.length - 1];
  const name = words.t('debt.history.actual');
  return {
    id: `${history.currency}-actual`,
    name,
    role: 'selected',
    apart: true,
    // A second hue, so the line that happened is told apart from the projection that continues it.
    tone: 'accent-2',
    said: words.t('debt.history.actualSaid', {
      from: words.money(first.balance),
      fromDate: words.date(first.day),
      to: words.money(last.balance),
      toDate: words.date(last.day),
    }),
    points: history.points.map((point) => ({
      month: point.day.slice(0, 7),
      day: point.day,
      label: words.date(point.day),
      amount: point.balance,
    })),
  };
}

/**
 * A projection placed on days: each month on its first day, except that nothing is placed before
 * today — the first point is what is owed now, so it starts the line at today. Placement only; the
 * balances are the server's strings.
 */
export function projectionPoints(
  points: readonly SeriesPoint[],
  today: string,
  label: (month: string) => string,
): ChartPoint[] {
  // A month already over is not a projection: stacking several on today would draw a cliff there.
  // Only the latest of them is kept, and only when no point opens this month, so the line still
  // starts at today.
  const current = today.slice(0, 7);
  const past = points.filter((point) => point.month < current);
  const kept = points.some((point) => point.month === current) ? [] : past.slice(-1);
  return [...kept, ...points.filter((point) => point.month >= current)].map((point) => {
    const first = `${point.month}-01`;
    return {
      month: point.month,
      day: first > today ? first : today,
      label: label(point.month),
      amount: point.balance,
    };
  });
}

/** Today's own marker: a labelled vertical line, short on the plot and in full in the list. */
export function todayMarker(today: string, words: HistoryWords): ChartMarker {
  const label = words.t('debt.history.today');
  return { month: today.slice(0, 7), day: today, label, short: label };
}

/**
 * One marker per milestone, oldest first. Worded from the response's own fields, and always with
 * its date, because the list under the chart is what a screen reader has of the timeline.
 */
export function milestoneMarkers(
  milestones: readonly PlanMilestone[],
  words: HistoryWords,
): ChartMarker[] {
  return milestones.map((milestone) => {
    const date = words.date(milestone.day);
    const label =
      milestone.kind === 'PAID_OFF'
        ? words.t('debt.history.paidOffOn', { name: milestone.debtName ?? '', date })
        : words.t('debt.history.changedOn', { change: planChangeSaid(milestone, words), date });
    return { month: milestone.day.slice(0, 7), day: milestone.day, label };
  });
}

/**
 * *"Switched to snowball"*, *"Monthly total $645 → $745"*, or both. The server reports the strategy
 * and the monthly total before and after; there is no extra, because a snapshot does not store it.
 */
export function planChangeSaid(milestone: PlanMilestone, words: HistoryWords): string {
  const parts: string[] = [];
  const strategy = milestone.strategy;
  const strategyMoved =
    strategy !== null &&
    isPayoffStrategy(strategy) &&
    milestone.previousStrategy !== null &&
    strategy !== milestone.previousStrategy;
  const totalMoved =
    milestone.monthlyAmount !== null &&
    milestone.previousMonthlyAmount !== null &&
    !sameAmount(milestone.monthlyAmount, milestone.previousMonthlyAmount);
  if (strategyMoved) {
    parts.push(words.t(`debt.history.switched.${strategy}` as MessageKey));
  }
  if (totalMoved) {
    parts.push(
      words.t('debt.history.monthly', {
        from: words.money(milestone.previousMonthlyAmount ?? ''),
        to: words.money(milestone.monthlyAmount ?? ''),
      }),
    );
  }
  if (parts.length === 0) {
    // Neither moved, so the server's only remaining reason is a custom order.
    parts.push(
      strategy === 'CUSTOM'
        ? words.t('debt.history.orderChanged')
        : words.t('debt.history.planChanged'),
    );
  }
  return parts.join(' · ');
}

/** The months shown by default under the chart; the rest are one click away. */
export const PAID_MONTHS_SHOWN = 12;

/** Passed months, most recent first. The server sends oldest first. */
export function paidMostRecentFirst(rows: readonly PlanMonthPaid[]): PlanMonthPaid[] {
  return [...rows].reverse();
}

/**
 * One row of a debt's history of terms, oldest first from the server (ADR-0056).
 *
 * `effectiveMonth` is `YYYY-MM`, or `null` for the first row, which has always applied and cannot
 * be removed. `apr` is `null` when the rate is solved; the other nullable figures are absent.
 */
export interface DebtTermsRow {
  id: string;
  effectiveMonth: string | null;
  apr: string | null;
  minimumPayment: string;
  payment: string | null;
  monthsLeft: number | null;
  payoffMonth: string | null;
  originalTermMonths: number | null;
  escrowPerPayment: string | null;
  insurancePerPayment: string | null;
  feesPerPayment: string | null;
  extraPerMonth: string | null;
  currency: string;
}
