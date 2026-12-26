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
 */
public record AccountBank(
        Money balance,
        Instant asOf,
        LocalDate asOfDate,
        Money ledgerBalance,
        Money difference,
        int openQuestions,
        Instant lastSyncedAt,
        boolean checkFailing) {

    @Override
    public String toString() {
        return "AccountBank[redacted]";
    }
}
