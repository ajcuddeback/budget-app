package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Rows already recorded that look like one about to be saved (#115): "Already recorded?".
 *
 * @param windowDays the days either side of the date that were looked at
 * @param truncated more matched than were returned; the nearest dates are first
 */
public record DuplicateCheck(int windowDays, List<Likely> duplicates, boolean truncated) {

    public DuplicateCheck {
        duplicates = List.copyOf(duplicates);
    }

    /**
     * One recorded row.
     *
     * @param amount signed, as in the ledger
     * @param payeeName null for a row with no payee
     * @param daysApart signed: negative when the recorded row is before the date asked about
     * @param transfer half of a transfer
     */
    public record Likely(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            Money amount,
            String payeeName,
            String status,
            boolean transfer,
            int daysApart) {

        /** Redacted: an amount and a payee are somebody's money. */
        @Override
        public String toString() {
            return "Likely[id=" + id + "]";
        }
    }

    @Override
    public String toString() {
        return "DuplicateCheck[count=" + duplicates.size() + "]";
    }
}
