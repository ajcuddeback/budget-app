package com.budgetowl.transaction.service;

import java.util.List;
import java.util.UUID;

/**
 * Ordinary ledger rows were just written for a household: one entered by hand, or a file import's
 * plain rows. Published inside the writer's database transaction and handled once it has committed,
 * in a transaction of the listener's own, so what listens (auto-attach to a bill, #112) can never
 * fail or roll back the rows' save.
 *
 * <p>Not published for rows a plan item recorded itself, for transfers, or for rows an import
 * adopted: each of those already has its owner.
 *
 * @param actorId the member who wrote them, for the role check of whatever listens
 * @param transactionIds ids only; a listener reads them back through the household
 */
public record TransactionsCreated(UUID householdId, UUID actorId, List<UUID> transactionIds) {

    public TransactionsCreated {
        transactionIds = List.copyOf(transactionIds);
    }
}
