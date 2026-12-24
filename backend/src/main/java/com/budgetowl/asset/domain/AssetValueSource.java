package com.budgetowl.asset.domain;

/**
 * Where a value entry came from (#102). A price source for homes and vehicles (#63) would add its
 * own, with a migration that widens the column's check.
 */
public enum AssetValueSource {
    /** Typed by a member of the household. */
    MANUAL,

    /**
     * An investment's market value, recorded by a bank sync (#99, V74). A valuation, never a ledger
     * row (bank-connections.md rule 32a).
     */
    BANK
}
