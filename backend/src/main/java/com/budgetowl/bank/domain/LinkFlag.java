package com.budgetowl.bank.domain;

/** Why a link's last sync did not fully succeed. */
public enum LinkFlag {
    /** The bank answer did not include the account. */
    MISSING,
    CURRENCY_MISMATCH,
    TOO_MANY_ROWS
}
