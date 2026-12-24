package com.budgetowl.bank.domain;

/** What a connection shows (docs/features/bank-connections.md rule 33). */
public enum ConnectionStatus {
    OK,
    PARTIAL,
    SUSPENDED,
    KEY_UNAVAILABLE,
    NEEDS_RECONNECT,
    PROVIDER_DOWN,
    RATE_LIMITED
}
