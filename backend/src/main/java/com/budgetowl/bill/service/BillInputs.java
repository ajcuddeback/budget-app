package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.transaction.persistence.TransactionAccount;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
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
 * @param funds the fund that counts in the period, by bill (ADR-0093): facts, never scenario data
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
        Map<UUID, BillView.LinkedDebt> linkedDebts,
        Map<UUID, SaveUpPlan.Fund> funds) {

    /** Without funds: a household no bill of which saves up. */
    public BillInputs(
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
        this(
                currency,
                today,
                period,
                bills,
                recorded,
                paidFrom,
                terms,
                categories,
                payingAccounts,
                linkedDebts,
                Map.of());
    }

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
                linkedDebts,
                funds);
    }

    /**
     * The same inputs with these bills ending on these days, unless one already ends sooner: the
     * bills that pay a debt the plan clears (ADR-0081). A real-plan rule, not a scenario change, so
     * every reader of the summary gets it.
     */
    public BillInputs endingOn(Map<UUID, LocalDate> lastDays) {
        if (lastDays.isEmpty()) {
            return this;
        }
        List<BillRow> ended = new ArrayList<>(bills.size());
        for (BillRow row : bills) {
            LocalDate last = lastDays.get(row.id());
            ended.add(
                    last == null || (row.endDate() != null && !row.endDate().isAfter(last))
                            ? row
                            : row.endingOn(last));
        }
        return new BillInputs(
                currency,
                today,
                period,
                List.copyOf(ended),
                recorded,
                paidFrom,
                terms,
                categories,
                payingAccounts,
                linkedDebts,
                funds);
    }

    @Override
    public String toString() {
        return "BillInputs[bills=" + bills.size() + "]";
    }
}
