package com.budgetowl.debt.persistence;

import java.math.BigDecimal;
import java.util.UUID;

/** A debt, and what its payments carry of planned extras. */
public record DebtPlannedPart(UUID debtId, BigDecimal part) {

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "DebtPlannedPart[debtId=" + debtId + "]";
    }
}
