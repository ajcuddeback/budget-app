package com.budgetowl.bank.domain;

/** What the connection event log records (control C21). */
public enum ConnectionEvent {
    CONNECTED,
    RECONNECTED,
    RESUMED,
    SUSPENDED,
    LINKED,
    UNLINKED,
    SYNC_FROM_CHANGED,
    DISCONNECTED,
    SYNCED,
    SYNC_PARTIAL,
    SYNC_FAILED
}
