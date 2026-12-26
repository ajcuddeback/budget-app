package com.budgetowl.transaction.service;

import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What the ledger tells whoever filed a row when a person edits or deletes it by hand (#161).
 * Published synchronously, inside the edit's own database transaction, so a listener may refuse the
 * edit by throwing and may write what follows from it in the same commit. Ids and dates only.
 *
 * <p>Money moved to an investment listens: the investment is locked before the row's account (its
 * lock order, ADR-0079), a row cannot change direction while filed, and what the move did to the
 * investment's value follows the row's new amount and date, or goes with it.
 */
public sealed interface LedgerRowChange {

    UUID householdId();

    UUID transactionId();

    /** An edit or a delete is about to take its locks. */
    record Touching(UUID householdId, UUID transactionId) implements LedgerRowChange {}

    /**
     * An edit has been applied to {@code row} in memory and is about to be saved.
     *
     * @param row the row as it will be saved
     */
    record Amended(
            UUID householdId,
            UUID transactionId,
            Transaction row,
            LocalDate previousDate,
            BigDecimal previousAmount)
            implements LedgerRowChange {

        @Override
        public String toString() {
            return "Amended[transactionId=" + transactionId + "]";
        }
    }

    /** The row is about to be deleted, with its locks held. */
    record Deleting(UUID householdId, UUID transactionId) implements LedgerRowChange {}
}
