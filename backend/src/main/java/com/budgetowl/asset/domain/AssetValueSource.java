package com.budgetowl.asset.domain;

/** Where a value entry came from (#102). Each source widens the column's check in a migration. */
public enum AssetValueSource {
    /** Typed by a member of the household. */
    MANUAL,

    /**
     * An investment's market value, recorded by a bank sync (#99, V74). A valuation, never a ledger
     * row (bank-connections.md rule 32a).
     */
    BANK,

    /**
     * A home's estimate from the house price index (#150, V77): its latest typed value times the
     * index's change since, dated at the end of the quarter it comes from. Owned by the estimate,
     * which replaces these entries whenever the index is revised (ADR-0072).
     */
    INDEX
}
