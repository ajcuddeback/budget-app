package com.budgetowl.asset.domain;

/**
 * Where a value entry came from (#102). Only the household's own typing exists today; a price
 * source for homes and vehicles (#63) adds its own, with a migration that widens the column's
 * check.
 */
public enum AssetValueSource {
    /** Typed by a member of the household. */
    MANUAL
}
