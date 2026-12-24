package com.budgetowl.asset.domain;

/** What an asset is. Fixed at creation: a home does not become a gold bar. */
public enum AssetKind {
    PROPERTY,
    VEHICLE,
    PRECIOUS_METAL,
    /** A brokerage or retirement account, held as positions (#99). */
    INVESTMENT,
    OTHER
}
