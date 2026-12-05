package com.budgetowl.asset.domain;

/**
 * Which assets a list asks for (#103). {@link #ALL} is what the list always returned, so a client
 * from before sales keeps its answer; the clients that know about sales ask for the other two.
 */
public enum AssetStatus {
    /** Everything, sold or not. The default. */
    ALL,
    /** Still held: not sold, and not a metal holding with nothing left. */
    ACTIVE,
    /** Sold: a sale on record, or a metal holding with nothing left. */
    SOLD
}
