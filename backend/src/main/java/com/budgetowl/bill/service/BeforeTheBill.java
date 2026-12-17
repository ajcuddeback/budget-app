package com.budgetowl.bill.service;

import java.util.UUID;

/**
 * What a writer that must take a lock between the transaction and the bill runs while an occurrence
 * write holds the accounts and the transaction row but not yet the bill (the lock order in
 * docs/features/bills-and-income.md: accounts, transaction, debts, bills). The debt a payment is
 * logged on is that lock (#127).
 *
 * <p>Runs inside the write's own database transaction, after the bill has been shown to be the
 * household's, so a refusal rolls the whole write back.
 */
@FunctionalInterface
public interface BeforeTheBill {

    /**
     * @param held the occurrence as it stands, or null when nothing is recorded at the date yet
     */
    void hold(Held held);

    /**
     * An occurrence row as it stands before the write.
     *
     * @param ownsTransaction true when marking it paid recorded its transaction and that
     *     transaction is not half of a transfer: the one case in which un-paying deletes it
     */
    record Held(UUID occurrenceId, UUID transactionId, boolean ownsTransaction) {

        /** Redacted, as the occurrence is. */
        @Override
        public String toString() {
            return "Held[occurrenceId=" + occurrenceId + "]";
        }
    }
}
