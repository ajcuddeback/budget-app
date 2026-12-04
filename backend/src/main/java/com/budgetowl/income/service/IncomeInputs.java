package com.budgetowl.income.service;

import com.budgetowl.income.domain.IncomeReceipt;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything a month's income figures read, loaded once (ADR-0061). Sources and their terms are
 * values the planner may replace; the received paychecks are facts and never scenario data.
 *
 * @param period the month, or null for sources on their own with no paychecks
 * @param sources in the order the live query gives (name, then id)
 * @param receipts the month's received paychecks by source
 */
public record IncomeInputs(
        Currency currency,
        YearMonth period,
        List<IncomeSourceRow> sources,
        Map<UUID, List<IncomeTermRow>> terms,
        Map<UUID, List<IncomeReceipt>> receipts,
        Map<UUID, String> accountNames) {

    /** The same inputs with other sources and terms: what an overlay builds. */
    public IncomeInputs with(
            List<IncomeSourceRow> otherSources, Map<UUID, List<IncomeTermRow>> otherTerms) {
        return new IncomeInputs(
                currency, period, List.copyOf(otherSources), otherTerms, receipts, accountNames);
    }

    @Override
    public String toString() {
        return "IncomeInputs[sources=" + sources.size() + "]";
    }
}
