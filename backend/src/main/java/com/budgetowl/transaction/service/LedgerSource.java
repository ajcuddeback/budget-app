package com.budgetowl.transaction.service;

/**
 * Where a ledger row came from, as the ledger's {@code source} filter reads it (0.9.0).
 *
 * <p>The same line the row's {@code synced} field draws, so a chip and the badges on the rows it
 * leaves can never disagree: {@code BANK} is a row that carries a bank sync's identity (written by
 * a sync, or adopted as the bank's line by "Same one"), and {@code HAND} is every other row —
 * typed, imported from a file, a transfer leg, a balance correction.
 */
public enum LedgerSource {
    BANK,
    HAND
}
