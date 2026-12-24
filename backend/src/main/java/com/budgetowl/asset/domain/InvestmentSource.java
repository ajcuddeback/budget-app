package com.budgetowl.asset.domain;

/** Who said a position's quantity or price (#99). */
public enum InvestmentSource {
    /** A member of the household. */
    MANUAL,

    /** A bank sync, from the brokerage's own holdings (bank-connections.md rule 32a). */
    BANK
}
