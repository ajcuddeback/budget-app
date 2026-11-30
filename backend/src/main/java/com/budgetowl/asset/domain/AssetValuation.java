package com.budgetowl.asset.domain;

/** Where an asset's value comes from. */
public enum AssetValuation {

    /** A value the household types, with the date it was true. Any kind. */
    MANUAL,

    /** Quantity × purity × the stored spot price. A metal holding in USD only (ADR-0050). */
    LIVE_PRICE
}
