package com.budgetowl.investmove.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A move's row's day and signed amount, and the value entry it owns, if any.
 *
 * @param amount negative left the account
 */
public record MovedAmount(UUID moveId, LocalDate date, BigDecimal amount, UUID valueEntryId) {

    @Override
    public String toString() {
        return "MovedAmount[moveId=" + moveId + "]";
    }
}
