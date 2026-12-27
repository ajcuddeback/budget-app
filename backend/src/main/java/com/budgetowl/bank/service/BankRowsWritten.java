package com.budgetowl.bank.service;

import java.util.List;
import java.util.UUID;

/**
 * A bank sync (or a "New one" answer) just wrote these rows to the ledger. Published inside the
 * writer's database transaction and handled once it has committed, by a bill's statement names
 * (ADR-0083) and nothing else: rule 27 still holds for envelopes, debts and goals, and no plan link
 * attaches itself through {@code TransactionsCreated}.
 *
 * <p><b>A sync's rows are paired first</b> (#176, G4): with {@code pairingFollows}, the bill
 * matcher leaves them to the sync, which pairs transfers and card payments and only then asks the
 * bill matcher about what is left ({@code BankSyncService}). Otherwise the matcher could claim the
 * bank side of a card payment before its pair was found.
 *
 * @param transactionIds ids only; a listener reads them back through the household
 * @param pairingFollows the writer pairs these rows before the bill matcher decides them
 */
public record BankRowsWritten(UUID householdId, List<UUID> transactionIds, boolean pairingFollows) {

    public BankRowsWritten {
        transactionIds = List.copyOf(transactionIds);
    }

    /** Rows no pairing follows: a "New one" answer. */
    public BankRowsWritten(UUID householdId, List<UUID> transactionIds) {
        this(householdId, transactionIds, false);
    }
}
