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

    /**
     * Whether a change from {@code changeFrom} replaces a row that started on {@code rowFrom}: the
     * rows that start on or after it (ADR-0056). The first row, with no date, never is. The live
     * write ({@code BillTermsHistoryService.change}) and the planner both ask this, so a scenario
     * changes a bill from a date by the real rule and not by a copy of it (#85).
     */
    public static boolean replacedBy(LocalDate rowFrom, LocalDate changeFrom) {
        return rowFrom != null && !rowFrom.isBefore(changeFrom);
    }

    /**
     * One bill's rows after its amount terms change from {@code from}, as values: the rows {@link
     * #replacedBy} the change go, and one row from {@code from} takes their place, carrying the
     * figures of the row in force then with whatever was sent laid over them. When that equals the
     * row in force, nothing changes, as the live write writes nothing.
     *
     * @param rows one bill's rows, at least the first
     * @param amount null to keep the amount
     * @param amountVaries null to keep it, and the tolerance with it
     * @param tolerance with {@code amountVaries}
     */
    public static List<BillTermRow> changedFrom(
            List<BillTermRow> rows,
            LocalDate from,
            BigDecimal amount,
            Boolean amountVaries,
            BigDecimal tolerance) {
        BillTermRow base = inEffectOn(rows, from);
        BillTermRow candidate =
                new BillTermRow(
                        base.billId,
                        from,
                        amount == null ? base.expectedAmount : amount,
                        amountVaries == null ? base.amountVaries : amountVaries,
                        amountVaries == null ? base.tolerance : tolerance);
        if (candidate.sameFiguresAs(base)) {
            return List.copyOf(rows);
        }
        List<BillTermRow> after = new ArrayList<>();
        for (BillTermRow row : rows) {
            if (!replacedBy(row.effectiveFrom, from)) {
                after.add(row);
            }
        }
        after.add(candidate);
        return List.copyOf(after);
    }

    private boolean sameFiguresAs(BillTermRow other) {
        return expectedAmount.compareTo(other.expectedAmount) == 0
                && amountVaries == other.amountVaries
                && (tolerance == null
                        ? other.tolerance == null
                        : other.tolerance != null && tolerance.compareTo(other.tolerance) == 0);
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
