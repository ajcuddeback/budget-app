package com.budgetowl.investmove.persistence;

import com.budgetowl.investmove.domain.FiledBy;
import com.budgetowl.investmove.domain.MoveKind;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One move as the investment lists it, with its row's own date, amount and account.
 *
 * @param amount the ledger row's, signed: negative left the account
 * @param externalId the row's bank or file identity, or null for a typed row
 */
public record MoveRow(
        UUID id,
        UUID transactionId,
        LocalDate date,
        BigDecimal amount,
        UUID accountId,
        String accountName,
        MoveKind kind,
        boolean recordedTransaction,
        FiledBy filedBy,
        String externalId,
        UUID valueEntryId,
        UUID cashEntryId,
        Instant createdAt) {

    @Override
    public String toString() {
        return "MoveRow[id=" + id + "]";
    }
}
