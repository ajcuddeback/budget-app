package com.budgetowl.period.service;

import com.budgetowl.period.persistence.SpendingGroup;
import com.budgetowl.period.persistence.SpendingItem;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/**
 * Everything the month's unplanned-spending term reads from the ledger, loaded once so that {@code
 * PeriodSummaryService.summarise(PlanInputs)} stays a pure compute (ADR-0061, ADR-0064).
 *
 * <p>What the groups hold is ownership, which a planner scenario does not change (it overlays the
 * plan's terms, not the ledger), so a scenario reads the same unplanned spending as the live plan.
 *
 * @param groups the month's rows no plan record owns, by day and category
 * @param items the largest unowned outflows, largest first
 * @param goalWithdrawals what was taken out of goals in the month, zero or positive
 * @param movedToInvestments what the month moved into investments less what came out of them, zero
 *     or positive (#161): not spending, but not free to spend either
 */
public record UnplannedInputs(
        Currency currency,
        List<SpendingGroup> groups,
        List<SpendingItem> items,
        BigDecimal goalWithdrawals,
        BigDecimal movedToInvestments) {

    public UnplannedInputs {
        Objects.requireNonNull(currency, "currency");
        groups = List.copyOf(groups);
        items = List.copyOf(items);
        Objects.requireNonNull(goalWithdrawals, "goalWithdrawals");
        Objects.requireNonNull(movedToInvestments, "movedToInvestments");
    }

    /** With nothing moved to investments. */
    public UnplannedInputs(
            Currency currency,
            List<SpendingGroup> groups,
            List<SpendingItem> items,
            BigDecimal goalWithdrawals) {
        this(currency, groups, items, goalWithdrawals, BigDecimal.ZERO);
    }

    @Override
    public String toString() {
        return "UnplannedInputs[groups=" + groups.size() + "]";
    }
}
