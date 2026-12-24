package com.budgetowl.asset.domain;

/** Where an asset's value comes from. */
public enum AssetValuation {

    /** A value the household types, with the date it was true. Any kind. */
    MANUAL,

    /** Quantity × purity × the stored spot price. A metal holding in USD only (ADR-0050). */
    LIVE_PRICE,

    /**
     * Quantity × price over an investment's positions, on the day (#99). Before its first entry it
     * is worth its value entry in effect then. An investment only.
     */
    HOLDINGS
}
