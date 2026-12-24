package com.budgetowl.asset.domain;

/** What a position is, for an investment's allocation (#99). A member sets it; nothing guesses. */
public enum SecurityType {
    STOCK,
    BOND,
    FUND,
    /** The investment's one cash line: no ticker, an amount in its currency, a price of 1. */
    CASH,
    OTHER
}
