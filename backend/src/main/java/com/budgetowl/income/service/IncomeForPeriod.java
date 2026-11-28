package com.budgetowl.income.service;

import com.budgetowl.common.Money;
import java.util.List;

/**
 * One month's income sources and what they come to.
 *
 * @param total the sum of every source's {@code expectedForPeriod}: what was marked received plus
 *     the plan for the rest. Still a plan figure — only a real transaction is ever income
 *     (ADR-0025)
 */
public record IncomeForPeriod(List<IncomeView> sources, Money total) {

    /** Redacted — see {@code IncomeView}. */
    @Override
    public String toString() {
        return "IncomeForPeriod[sources=" + sources.size() + "]";
    }
}
