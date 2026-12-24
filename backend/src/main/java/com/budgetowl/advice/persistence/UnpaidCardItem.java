package com.budgetowl.advice.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One unpaid card item, for how long a card's balance has been carried.
 *
 * @param amount the transaction's own, negative
 * @param paid what payments have paid of it so far, or null for nothing
 */
public record UnpaidCardItem(UUID accountId, LocalDate date, BigDecimal amount, BigDecimal paid) {

    /** What is still owed on it, positive. */
    public BigDecimal owed() {
        return amount.negate().subtract(paid == null ? BigDecimal.ZERO : paid);
    }

    @Override
    public String toString() {
        return "UnpaidCardItem[accountId=" + accountId + ", date=" + date + "]";
    }
}
