package com.budgetowl.asset.domain;

/**
 * Which estimate the server keeps an asset's value with, if any ({@code assets.estimate}, V77 and
 * V78). The valuation stays {@code MANUAL}: an estimate writes value entries of its own source, so
 * every reader, and a client a release behind, sees an ordinary dated value. Typing a value that
 * differs from the current one turns it off (#63).
 */
public enum AssetEstimate {
    /** A home followed by a house price index (#150). */
    HOUSE_PRICE_INDEX,

    /** A vehicle kept on its depreciation curve (#151, ADR-0073). */
    DEPRECIATION
}
