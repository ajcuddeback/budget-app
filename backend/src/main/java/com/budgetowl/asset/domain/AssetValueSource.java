package com.budgetowl.asset.domain;

/**
 * Where a value entry came from (#102). Each source has its own one-per-day index, so entries from
 * different sources may share a day.
 */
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
    INDEX,

    /**
     * A point of a vehicle's depreciation curve, written by the server (#151, V78, ADR-0073). Never
     * written on a day that has a {@code MANUAL} entry, so a typed value always wins its day.
     */
    ESTIMATE,

    /**
     * Money put into an investment typed by hand (#161, V89, ADR-0079): the entry before it plus
     * the money. Owned by its {@code investment_moves} row, which works its value out again
     * whenever an entry before it changes.
     */
    CONTRIBUTION,

    /**
     * Money taken out of an investment typed by hand (#161): the entry before it less the money.
     */
    WITHDRAWAL;

    /** Whether money moved wrote this entry, so its value follows the entries before it. */
    public boolean fromMoneyMoved() {
        return this == CONTRIBUTION || this == WITHDRAWAL;
    }
}
