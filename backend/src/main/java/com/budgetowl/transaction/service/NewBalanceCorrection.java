package com.budgetowl.transaction.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A request to make an account match the bank (#133).
 *
 * @param statedBalance a signed decimal string, never a number
 * @param asOf the day the figure was true; null means today
 * @param note optional, up to 500 characters; ignored by a preview
 */
public record NewBalanceCorrection(
        UUID accountId, String statedBalance, LocalDate asOf, String note) {

    /** Redacted: a balance and a note are somebody's own. */
    @Override
    public String toString() {
        return "NewBalanceCorrection[accountId=" + accountId + "]";
    }
}
