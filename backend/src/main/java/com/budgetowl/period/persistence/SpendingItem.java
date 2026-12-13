package com.budgetowl.period.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One row of unplanned spending, as the breakdown lists it. A constructor-expression projection, so
 * it is not a managed entity and nothing can be written through it.
 *
 * @param amount negative: money out, as the ledger stores it
 */
public record SpendingItem(
        UUID transactionId,
        LocalDate date,
        String payeeName,
        String accountName,
        BigDecimal amount) {

    /** Redacted: a payee, an amount and a date are a line of somebody's statement. */
    @Override
    public String toString() {
        return "SpendingItem[transactionId=" + transactionId + "]";
    }
}
