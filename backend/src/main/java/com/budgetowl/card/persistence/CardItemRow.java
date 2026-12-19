package com.budgetowl.card.persistence;

import com.budgetowl.transaction.domain.CardCharge;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One card item and what its payments have paid of it so far.
 *
 * @param amount the transaction's own, negative
 * @param paid the sum of its allocations, or null for none
 * @param balanceCorrection true for a balance correction, which is never a card item
 */
public record CardItemRow(
        UUID id,
        UUID accountId,
        LocalDate date,
        UUID payeeId,
        String note,
        CardCharge charge,
        BigDecimal amount,
        UUID transferGroupId,
        Instant createdAt,
        BigDecimal paid,
        boolean balanceCorrection) {

    /** What is still owed on it: never below zero, because allocations never exceed it. */
    public BigDecimal owed() {
        return amount.negate().subtract(paid == null ? BigDecimal.ZERO : paid);
    }

    /** Amounts, payees and notes are never logged. */
    @Override
    public String toString() {
        return "CardItemRow[id=" + id + "]";
    }
}
