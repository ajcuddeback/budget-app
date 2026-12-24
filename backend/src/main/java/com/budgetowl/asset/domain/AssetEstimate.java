package com.budgetowl.asset.domain;

/**
 * Which estimate keeps an asset's value, if any ({@code assets.estimate}, V77 and V78). The asset
 * stays valued {@code MANUAL}, by its latest entry, typed or estimated, so a client that knows
 * nothing of estimates reads and edits it as it always has (ADR-0072, ADR-0073). Typing a value
 * that differs from the current one turns it off (#63).
 */
public enum AssetEstimate {
    /** A home follows the FHFA House Price Index for its state or metro area (#150, ADR-0072). */
    HOUSE_PRICE_INDEX,

    /** A vehicle kept on its depreciation curve (#151, ADR-0073). */
    DEPRECIATION
}
