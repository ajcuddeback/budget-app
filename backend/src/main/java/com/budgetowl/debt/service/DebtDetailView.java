package com.budgetowl.debt.service;

import java.util.List;

/**
 * One debt's own page: its terms, and the two lines the chart draws.
 *
 * @param pace what the debt does at what it is actually paying — the plan's allocation, or the
 *     payment the household entered
 * @param atMinimum what it would do at its minimum, which is the <em>"if you'd paid the
 *     minimum"</em> comparison line. Empty when the minimum never clears the balance, which is the
 *     common real case for a card and not an error
 * @param inYourPlan the plan's allocation for this debt, from the plan's month 1, with planned
 *     extras in it (ADR-0057, #126). Empty unless a planned extra reaches this debt, so a household
 *     without them sees no new line. Never null
 * @param seriesMonthStride how many months one point of a line stands for. The lines share it, so
 *     they plot against one axis
 * @param atMinimumIsTheSameLine true when the debt is already paying exactly its minimum, so the
 *     two lines coincide. Reported rather than left for a client to discover by comparing arrays —
 *     <em>"paying $260 extra is buying you 27 months"</em> is a sentence with nothing in it when
 *     there is no extra
 */
public record DebtDetailView(
        DebtView debt,
        List<PlanView.SeriesPoint> pace,
        List<PlanView.SeriesPoint> atMinimum,
        int seriesMonthStride,
        boolean atMinimumIsTheSameLine,
        InterestSaved interestSaved,
        PlanView.BeforeAfter beforeAfter,
        List<PlanView.SeriesPoint> inYourPlan) {

    public DebtDetailView {
        pace = List.copyOf(pace);
        atMinimum = List.copyOf(atMinimum);
        inYourPlan = inYourPlan == null ? List.of() : List.copyOf(inYourPlan);
    }

    /** Redacted — see {@code DebtView}. */
    @Override
    public String toString() {
        return "DebtDetailView[id=" + debt.id() + "]";
    }
}
