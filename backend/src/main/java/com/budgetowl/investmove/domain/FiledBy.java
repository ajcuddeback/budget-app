package com.budgetowl.investmove.domain;

/** Who filed a row as money moved (#161). */
public enum FiledBy {
    /** A member: from the row, or with Add money / Take money out on the investment. */
    PERSON,

    /** One of the household's rules, on import, on sync, or by Apply to past rows. */
    RULE
}
