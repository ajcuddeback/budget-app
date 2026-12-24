package com.budgetowl.bank.domain;

/** A counted outbound request (rules 5 and 15). */
public enum CallKind {
    CLAIM,
    ACCOUNT_LIST,
    SCHEDULE,
    SYNC_NOW,
    LINKS_SAVED
}
