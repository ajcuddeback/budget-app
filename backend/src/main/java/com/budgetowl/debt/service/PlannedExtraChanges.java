package com.budgetowl.debt.service;

import com.budgetowl.common.Change;
import java.time.YearMonth;
import java.util.UUID;

/**
 * A change to a planned extra (ADR-0057).
 *
 * @param month the month to move it to, or null to leave it
 * @param amount the new amount, or null to leave it
 * @param debtId three-way: unchanged, cleared (which is Let the plan decide), or another debt
 * @param note three-way, the same way
 * @param version the version the caller read
 */
public record PlannedExtraChanges(
        YearMonth month, String amount, Change<UUID> debtId, Change<String> note, long version) {

    /** Redacted: see {@link NewPlannedExtra}. */
    @Override
    public String toString() {
        return "PlannedExtraChanges[version=" + version + "]";
    }
}
