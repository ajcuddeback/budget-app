package com.budgetowl.account.service;

import com.budgetowl.common.Money;
import java.time.Instant;
import java.time.LocalDate;

/**
 * What a linked bank account says beside ours (docs/features/bank-connections.md rule 32). The
 * balance fields are null until the bank has sent a balance.
 *
 * @param ledgerBalance ours at the end of {@code asOfDate}, the figure Correct balance uses
 * @param difference the bank's balance minus ours; nothing is ever corrected from it
 * @param lastSyncedAt the connection's last successful sync
 * @param checkFailing the connection is not reaching the bank now (#174, {@link
 *     com.budgetowl.common.BankCheck})
 * @param pendingCount charges the bank still holds as pending (#184, rule 18d): shown, never
 *     counted in any figure here
 * @param pendingTotal their sum, in the account's currency; zero with none
 * @param newRows what the last few syncs wrote that this viewer has not looked at (rule 33d); null
 *     with none
 * @param leftOutRows rows the last sync left out because of the sync-from date (rule 33e)
 * @param syncFrom the link's sync-from date
 * @param bankName the bank's own name for the account's bank, for "Northbank hasn't sent…"
 * @param quietSince when the bank last sent something new, while it has been quiet over 36 hours
 *     and checks succeed (rule 33f); null otherwise
 */
public record AccountBank(
        Money balance,
        Instant asOf,
        LocalDate asOfDate,
        Money ledgerBalance,
        Money difference,
        int openQuestions,
        Instant lastSyncedAt,
        boolean checkFailing,
        int pendingCount,
        Money pendingTotal,
        NewRows newRows,
        int leftOutRows,
        LocalDate syncFrom,
        String bankName,
        Instant quietSince) {

    /**
     * Rows a sync wrote that the viewer has not looked at: how many, the bank's dates for them, and
     * whether any is filed under a date before rows that were already there.
     */
    public record NewRows(int count, LocalDate earliest, LocalDate latest, boolean buried) {}

    @Override
    public String toString() {
        return "AccountBank[redacted]";
    }
}
