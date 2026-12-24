package com.budgetowl.card.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One cash back as the card page lists it: the record, and its ledger row's date, amount and
 * account. The amount is positive, in the card's currency.
 *
 * @param externalId the row's import or bank identity, or null; a bank row is never deleted by undo
 */
public record CashBackRow(
        UUID id,
        UUID transactionId,
        LocalDate date,
        BigDecimal amount,
        UUID accountId,
        String accountName,
        boolean recordedTransaction,
        String externalId) {

    @Override
    public String toString() {
        return "CashBackRow[id=" + id + "]";
    }
}
