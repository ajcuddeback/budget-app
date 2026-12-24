package com.budgetowl.advice.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One envelope's entries on one day, by the account their transaction is in.
 *
 * @param accountId null for entries with no transaction: money spent without an account
 * @param spent the entries' sum, positive (an entry's amount is positive)
 */
public record EnvelopeDaySpend(UUID envelopeId, UUID accountId, LocalDate date, BigDecimal spent) {

    @Override
    public String toString() {
        return "EnvelopeDaySpend[envelopeId=" + envelopeId + ", date=" + date + "]";
    }
}
