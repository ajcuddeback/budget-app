package com.budgetowl.imports.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A recorded row that could be one half of a pairing (rule 12), before it is locked and read. */
public record PairCandidate(UUID transactionId, UUID accountId, LocalDate date, BigDecimal amount) {

    @Override
    public String toString() {
        return "PairCandidate[" + transactionId + "]";
    }
}
