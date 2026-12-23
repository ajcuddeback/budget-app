package com.budgetowl.debt.service;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

/**
 * The most a planned extra can be in a month (#128): what the plan projects each debt, and the base
 * currency's ladder in total, can still be paid in it without overpaying: opening balance plus
 * interest, less what the plan already pays.
 *
 * @param limits Let the plan decide first (no debt id, base currency), then each open debt
 */
public record PlannedExtraLimits(YearMonth month, List<Limit> limits) {

    public PlannedExtraLimits {
        limits = List.copyOf(limits);
    }

    /**
     * @param debtId the debt, or null for Let the plan decide
     * @param maximum zero when the plan has the debt cleared before the month
     * @param targetDebtId on Let the plan decide's entry only (#134): the rung its money pays in
     *     the month, or null when no rung still owes then
     * @param targetName that rung's name
     * @param figures how the maximum is reached that month (the target rung's, for Let the plan
     *     decide), or null when the plan has no row for the debt that month
     */
    public record Limit(
            UUID debtId,
            Currency currency,
            BigDecimal maximum,
            UUID targetDebtId,
            String targetName,
            PayoffPlanService.MonthFigures figures) {

        /** A limit with no pool target: a debt's own. */
        public Limit(
                UUID debtId,
                Currency currency,
                BigDecimal maximum,
                PayoffPlanService.MonthFigures figures) {
            this(debtId, currency, maximum, null, null, figures);
        }

        @Override
        public String toString() {
            return "PlannedExtraLimits.Limit[debtId=" + debtId + "]";
        }
    }
}
