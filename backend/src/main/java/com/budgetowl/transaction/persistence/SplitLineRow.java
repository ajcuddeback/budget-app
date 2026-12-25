package com.budgetowl.transaction.persistence;

import java.math.BigDecimal;
import java.util.UUID;

/** One line of a split, with the names its row needs to render. */
public record SplitLineRow(
        UUID id,
        UUID transactionId,
        UUID categoryId,
        String categoryName,
        String categoryParentName,
        BigDecimal amount) {

    /** Redacted: an amount is somebody's money. */
    @Override
    public String toString() {
        return "SplitLineRow[id=" + id + ", transactionId=" + transactionId + "]";
    }
}
