package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillTerms;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** One row of a bill's terms history, as a value (see {@link BillRow}). */
public record BillTermRow(
        UUID billId,
        LocalDate effectiveFrom,
        BigDecimal expectedAmount,
        boolean amountVaries,
        BigDecimal tolerance) {

    public static BillTermRow of(BillTerms row) {
        return new BillTermRow(
                row.billId(),
                row.effectiveFrom().orElse(null),
                row.expectedAmount(),
                row.amountVaries(),
                row.tolerance().orElse(null));
    }

    /** The row in force on {@code date}: the latest started on or before it, else the undated. */
    public static BillTermRow inEffectOn(Collection<BillTermRow> all, LocalDate date) {
        BillTermRow best = null;
        for (BillTermRow row : all) {
            if (row.effectiveFrom != null && row.effectiveFrom.isAfter(date)) {
                continue;
            }
            if (best == null || startsAfter(row, best)) {
                best = row;
            }
        }
        if (best == null) {
            throw new IllegalStateException("a bill has no terms for a date");
        }
        return best;
    }

    private static boolean startsAfter(BillTermRow candidate, BillTermRow current) {
        if (candidate.effectiveFrom == null) {
            return false;
        }
        return current.effectiveFrom == null
                || candidate.effectiveFrom.isAfter(current.effectiveFrom);
    }

    /** Every bill's rows, grouped: the shape the compute reads. */
    public static final class History {

        private final Map<UUID, List<BillTermRow>> byBill;

        public History(Collection<BillTermRow> rows) {
            Map<UUID, List<BillTermRow>> grouped = new HashMap<>();
            for (BillTermRow row : rows) {
                grouped.computeIfAbsent(row.billId(), id -> new ArrayList<>()).add(row);
            }
            this.byBill = Map.copyOf(grouped);
        }

        /** The rows of {@code billIds} out of a timeline read by the live loaders. */
        public static History of(BillTermsTimeline timeline, Collection<UUID> billIds) {
            List<BillTermRow> rows = new ArrayList<>();
            for (UUID id : billIds) {
                for (BillTerms row : timeline.rowsOf(id)) {
                    rows.add(BillTermRow.of(row));
                }
            }
            return new History(rows);
        }

        public BillTermRow inForce(UUID billId, LocalDate day) {
            return inEffectOn(rowsOf(billId), day);
        }

        public List<BillTermRow> rowsOf(UUID billId) {
            List<BillTermRow> rows = byBill.get(billId);
            if (rows == null || rows.isEmpty()) {
                throw new IllegalStateException("a bill has no terms");
            }
            return rows;
        }

        public List<BillTermRow> all() {
            List<BillTermRow> all = new ArrayList<>();
            byBill.values().forEach(all::addAll);
            return all;
        }

        public Optional<LocalDate> nextChange(UUID billId, LocalDate day) {
            LocalDate next = null;
            for (BillTermRow row : rowsOf(billId)) {
                LocalDate from = row.effectiveFrom;
                if (from != null && from.isAfter(day) && (next == null || from.isBefore(next))) {
                    next = from;
                }
            }
            return Optional.ofNullable(next);
        }
    }
}
