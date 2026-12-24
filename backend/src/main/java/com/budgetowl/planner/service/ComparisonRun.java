package com.budgetowl.planner.service;

import com.budgetowl.planner.service.Comparison.Figures;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;

/**
 * A run of months, real beside scenario, each as its own {@link Comparison} figures it (#86).
 *
 * @param months next month first, one after another
 * @param realDebtFree when the real plan clears its last debt; null when one never clears or there
 *     is none
 * @param scenarioDebtFree the same with the scenario's changes
 */
public record ComparisonRun(
        Currency currency, List<Month> months, YearMonth realDebtFree, YearMonth scenarioDebtFree) {

    public ComparisonRun {
        months = List.copyOf(months);
    }

    /** Figures are a household's money; a log line gets the length only. */
    @Override
    public String toString() {
        return "ComparisonRun[months=" + months.size() + "]";
    }

    /** One month's figures on each side, and scenario less real. */
    public record Month(YearMonth month, Figures real, Figures scenario, Figures difference) {

        @Override
        public String toString() {
            return "Month[" + month + "]";
        }
    }
}
