package com.budgetowl.debt.persistence;

import java.math.BigDecimal;
import java.util.UUID;

/** What the payments linked to one planned extra carry in total. */
public record PlannedExtraPaid(UUID plannedExtraId, BigDecimal paid) {

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "PlannedExtraPaid[plannedExtraId=" + plannedExtraId + "]";
    }
}
