package com.budgetowl.debt.service;

import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

/**
 * When the payoff plan clears each base-currency debt it ranks: the payoff months of the one
 * projection {@code /debt-plan} draws (ADR-0081). A month's debt term leaves out a debt the plan
 * cleared in an earlier month, so What's left and the plan agree month by month.
 *
 * @param payoffMonths by debt id; a debt the plan does not clear within its cap is absent
 * @param debtFreeMonth when the last of them clears, as {@code /debt-plan} says it; null when one
 *     never clears or there is none
 */
public record PlanPayoffs(Map<UUID, YearMonth> payoffMonths, YearMonth debtFreeMonth) {

    /** No debt is cleared: this month and earlier ones, or a household with no debt in a plan. */
    public static final PlanPayoffs NONE = new PlanPayoffs(Map.of(), null);

    public PlanPayoffs {
        payoffMonths = Map.copyOf(payoffMonths);
    }

    /** Whether the plan paid this debt off in a month before {@code month}. */
    public boolean clearedBefore(UUID debtId, YearMonth month) {
        YearMonth paidOff = payoffMonths.get(debtId);
        return paidOff != null && paidOff.isBefore(month);
    }

    /** Whether the plan paid any debt off in a month before {@code month}. */
    public boolean anyClearedBefore(YearMonth month) {
        for (YearMonth paidOff : payoffMonths.values()) {
            if (paidOff.isBefore(month)) {
                return true;
            }
        }
        return false;
    }

    /** The month the plan pays this debt off, or null. */
    public YearMonth payoffMonth(UUID debtId) {
        return payoffMonths.get(debtId);
    }
}
