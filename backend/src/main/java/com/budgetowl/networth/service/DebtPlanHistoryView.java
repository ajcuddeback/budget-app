package com.budgetowl.networth.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * What the debt plan's history endpoint reports (docs/features/debt-plan.md, "Actual progress and
 * the Today line"): what the plan's total was on each day, the moments worth marking, and what was
 * paid each month. Amounts are in the plan's currency, the household's base currency.
 *
 * @param startsOn the first day of the Actual line, or null when the plan has none (no plan yet)
 * @param startsWith what sets it, or null
 * @param points oldest first, the last being today, computed live. Empty with no start
 * @param milestones oldest first
 * @param paidByMonth passed months, oldest first
 */
public record DebtPlanHistoryView(
        String currency,
        LocalDate startsOn,
        StartsWith startsWith,
        List<Point> points,
        List<Milestone> milestones,
        List<MonthPaid> paidByMonth) {

    public DebtPlanHistoryView {
        points = List.copyOf(points);
        milestones = List.copyOf(milestones);
        paidByMonth = List.copyOf(paidByMonth);
    }

    /** What set the start: {@link Part#PLAN}, or {@link Part#DEBT} and the debt's current name. */
    public record StartsWith(Part part, String name) {}

    /** The two things that can set the start. */
    public enum Part {
        PLAN,
        DEBT
    }

    /** The plan's total owed on one day. */
    public record Point(LocalDate day, BigDecimal balance) {}

    /** The kinds of moment the timeline marks. */
    public enum Kind {
        PAID_OFF,
        PLAN_CHANGED
    }

    /**
     * One marker. A {@code PAID_OFF} carries {@code debtName}. A {@code PLAN_CHANGED} carries the
     * strategy and the snapshot's total monthly amount and the same two as they were before, and
     * <b>no extra</b>: a snapshot stores the monthly total (minimums, freed minimums and extra),
     * not the extra, so the extra is not derivable and is not reported.
     */
    public record Milestone(
            LocalDate day,
            Kind kind,
            String debtName,
            String strategy,
            BigDecimal monthlyAmount,
            String previousStrategy,
            BigDecimal previousMonthlyAmount) {}

    /**
     * What was paid toward the plan's debts in one calendar month.
     *
     * @param plannedExtra of {@code paid}, the parts of payments that fulfilled a planned extra
     *     (ADR-0057); null when there were none. Payments logged before planned extras carry no
     *     link, so their months show the total only
     */
    public record MonthPaid(YearMonth month, BigDecimal paid, BigDecimal plannedExtra) {

        public MonthPaid(YearMonth month, BigDecimal paid) {
            this(month, paid, null);
        }
    }

    /** Names and amounts are the household's and are never logged. */
    @Override
    public String toString() {
        return "DebtPlanHistoryView[points=" + points.size() + "]";
    }
}
