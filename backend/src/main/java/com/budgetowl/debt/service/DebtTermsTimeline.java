package com.budgetowl.debt.service;

import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtTermsRow;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A household's debt terms, loaded once, so "the terms of debt X in month M" is answered from
 * memory for every month of a request, a projection or a history rebuild (ADR-0056).
 *
 * <p>Built by {@link DebtTermsHistoryService}. A debt's rows are few (the cap is {@link
 * DebtTermsHistoryService#MAXIMUM_ROWS_PER_DEBT}), so a lookup is a short scan.
 */
public final class DebtTermsTimeline {

    private final Map<UUID, List<DebtTermsRow>> byDebt;

    DebtTermsTimeline(List<DebtTermsRow> rows) {
        Map<UUID, List<DebtTermsRow>> grouped = new HashMap<>();
        for (DebtTermsRow row : rows) {
            grouped.computeIfAbsent(row.debtId(), id -> new ArrayList<>()).add(row);
        }
        this.byDebt = Map.copyOf(grouped);
    }

    /** Every row of the debt, oldest first, the undated first row leading. */
    public List<DebtTermsRow> rowsOf(UUID debtId) {
        List<DebtTermsRow> rows = byDebt.get(debtId);
        if (rows == null || rows.isEmpty()) {
            // Every debt has an undated first row (V49 backfilled them, creating one writes one).
            throw new IllegalStateException("a debt has no terms");
        }
        return rows;
    }

    /** The row of {@code debtId} in force in {@code month}. */
    public DebtTermsRow inMonth(UUID debtId, YearMonth month) {
        return DebtTermsRow.inEffectIn(rowsOf(debtId), month);
    }

    /** The terms of {@code debt} in force in {@code month}, as money in its currency. */
    public DebtTermsInForce inMonth(Debt debt, YearMonth month) {
        return new DebtTermsInForce(debt.currency(), inMonth(debt.id(), month));
    }

    /** The month of the next scheduled change after {@code month}, if there is one. */
    public Optional<YearMonth> nextChange(UUID debtId, YearMonth month) {
        YearMonth next = null;
        for (DebtTermsRow row : rowsOf(debtId)) {
            YearMonth from = row.effectiveMonth().orElse(null);
            if (from != null && from.isAfter(month) && (next == null || from.isBefore(next))) {
                next = from;
            }
        }
        return Optional.ofNullable(next);
    }
}
