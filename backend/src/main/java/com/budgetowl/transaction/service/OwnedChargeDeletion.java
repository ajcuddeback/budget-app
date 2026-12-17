package com.budgetowl.transaction.service;

import java.util.UUID;

/**
 * What deleting a ledger row must first take back when a bill occurrence <em>recorded</em> it
 * (ADR-0045): the debt payment that names it (#127). Implemented where debts are known and looked
 * up lazily by {@link TransactionService}, which the debt side depends on.
 *
 * <p>Runs inside the delete's database transaction after the accounts and the transaction row are
 * locked and before the bill is, so it takes the debt lock in the app's order (accounts,
 * transaction, debts, bills).
 */
public interface OwnedChargeDeletion {

    void beforeDelete(UUID actorId, UUID occurrenceId, UUID transactionId);
}
