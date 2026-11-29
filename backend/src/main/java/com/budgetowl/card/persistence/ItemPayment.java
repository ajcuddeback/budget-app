package com.budgetowl.card.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One allocation, with the payment it came from: its date, its transfer, and the account the money
 * left.
 */
public record ItemPayment(
        UUID itemId,
        BigDecimal amount,
        LocalDate paymentDate,
        UUID transferGroupId,
        UUID fromAccountId) {

    @Override
    public String toString() {
        return "ItemPayment[itemId=" + itemId + ", transferGroupId=" + transferGroupId + "]";
    }
}
