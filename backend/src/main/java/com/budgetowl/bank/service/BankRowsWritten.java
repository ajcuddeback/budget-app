package com.budgetowl.bank.service;

import java.util.List;
import java.util.UUID;

/**
 * A bank sync (or a "New one" answer) just wrote these rows to the ledger. Published inside the
 * writer's database transaction and handled once it has committed, by a bill's statement names
 * (ADR-0083) and nothing else: rule 27 still holds for envelopes, debts and goals, and no plan link
 * attaches itself through {@code TransactionsCreated}.
 *
 * @param transactionIds ids only; a listener reads them back through the household
 */
public record BankRowsWritten(UUID householdId, List<UUID> transactionIds) {

    public BankRowsWritten {
        transactionIds = List.copyOf(transactionIds);
    }
}
