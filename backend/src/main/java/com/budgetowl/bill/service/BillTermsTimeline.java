package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillTerms;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A household's bill terms, loaded once, so "the terms of bill B on day D" is answered from memory
 * for every occurrence of a request or a history rebuild (ADR-0056).
 *
 * <p>Built by {@link BillTermsHistoryService}. A bill's rows are few (the cap is {@link
 * BillTermsHistoryService#MAXIMUM_TERMS_PER_BILL}), so a lookup is a short scan.
 */
public final class BillTermsTimeline {

    private final Map<UUID, List<BillTerms>> byBill;

    BillTermsTimeline(List<BillTerms> rows) {
        Map<UUID, List<BillTerms>> grouped = new HashMap<>();
        for (BillTerms row : rows) {
            grouped.computeIfAbsent(row.billId(), id -> new ArrayList<>()).add(row);
        }
        this.byBill = Map.copyOf(grouped);
    }

    /** The terms of {@code billId} in force on {@code day}. */
    public BillTerms inForce(UUID billId, LocalDate day) {
        return BillTerms.inEffectOn(rowsOf(billId), day);
    }

    /** Every row of the bill, oldest first. */
    public List<BillTerms> rowsOf(UUID billId) {
        List<BillTerms> rows = byBill.get(billId);
        if (rows == null || rows.isEmpty()) {
            // Every bill has undated first terms (V49 backfilled them, creating one writes one).
            throw new IllegalStateException("a bill has no terms");
        }
        return rows;
    }

    /** The date of the next scheduled change after {@code day}, if there is one. */
    public Optional<LocalDate> nextChange(UUID billId, LocalDate day) {
        LocalDate next = null;
        for (BillTerms row : rowsOf(billId)) {
            LocalDate from = row.effectiveFrom().orElse(null);
            if (from != null && from.isAfter(day) && (next == null || from.isBefore(next))) {
                next = from;
            }
        }
        return Optional.ofNullable(next);
    }
}
