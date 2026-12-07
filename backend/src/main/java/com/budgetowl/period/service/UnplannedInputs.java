package com.budgetowl.period.service;

import com.budgetowl.period.persistence.CategoryRow;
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
 * <p>The groups and the categories do not depend on the plan, so a planner scenario that adds or
 * removes an envelope re-judges the same groups under its own budgeted categories. The listed items
 * were chosen under the real plan's, so a scenario's breakdown is not read for them.
 *
 * @param categories every category of the household
 * @param groups the month's rows no plan record owns, by day and category
 * @param items the largest outflows under the real plan's categories, largest first
 * @param goalWithdrawals what was taken out of goals in the month, zero or positive
 */
public record UnplannedInputs(
        Currency currency,
        List<CategoryRow> categories,
        List<SpendingGroup> groups,
        List<SpendingItem> items,
        BigDecimal goalWithdrawals) {

    public UnplannedInputs {
        Objects.requireNonNull(currency, "currency");
        categories = List.copyOf(categories);
        groups = List.copyOf(groups);
        items = List.copyOf(items);
        Objects.requireNonNull(goalWithdrawals, "goalWithdrawals");
    }

    @Override
    public String toString() {
        return "UnplannedInputs[groups=" + groups.size() + "]";
    }
}
