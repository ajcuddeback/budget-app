package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.transaction.persistence.TransactionAccount;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything a month's bill figures read, loaded once (ADR-0061).
 *
 * <p>{@link BillPlan} computes from this and from nothing else, so the live endpoints and the
 * planner run one function. The bills and their terms are values the planner may replace; the
 * recorded occurrences are facts and are never scenario data.
 *
 * @param period the month, or null for bills on their own with no occurrences
 * @param bills in the order the live query gives (name, then id)
 * @param recorded the month's recorded occurrences by bill
 */
public record BillInputs(
        Currency currency,
        LocalDate today,
        YearMonth period,
        List<BillRow> bills,
        Map<UUID, List<BillOccurrence>> recorded,
        Map<UUID, TransactionAccount> paidFrom,
        BillTermRow.History terms,
        Map<UUID, CategoryRef> categories,
        Map<UUID, BillView.PaidFrom> payingAccounts,
        Map<UUID, BillView.LinkedDebt> linkedDebts) {

    /** A category as a bill shows it. */
    public record CategoryRef(UUID id, String name, UUID parentId) {}

    /** The same inputs with other bills and terms: what an overlay builds. */
    public BillInputs with(List<BillRow> otherBills, BillTermRow.History otherTerms) {
        return new BillInputs(
                currency,
                today,
                period,
                List.copyOf(otherBills),
                recorded,
                paidFrom,
                otherTerms,
                categories,
                payingAccounts,
                linkedDebts);
    }

    @Override
    public String toString() {
        return "BillInputs[bills=" + bills.size() + "]";
    }
}
