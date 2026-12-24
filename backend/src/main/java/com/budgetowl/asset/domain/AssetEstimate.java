package com.budgetowl.asset.domain;

/**
 * An automatic estimate that adds value entries to an asset valued {@code MANUAL} (V77). The asset
 * stays valued by its latest entry, typed or estimated, so a client that knows nothing of estimates
 * reads and edits it as it always has (ADR-0072).
 */
public enum AssetEstimate {
    /** A home follows the FHFA House Price Index for its state or metro area (#150, ADR-0072). */
    HOUSE_PRICE_INDEX
}
