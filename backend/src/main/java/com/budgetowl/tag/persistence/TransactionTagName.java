package com.budgetowl.tag.persistence;

import java.util.UUID;

/** A tag on one transaction, for drawing the ledger row. */
public record TransactionTagName(UUID transactionId, UUID tagId, String name) {

    @Override
    public String toString() {
        return "TransactionTagName[transactionId=" + transactionId + ", tagId=" + tagId + "]";
    }
}
