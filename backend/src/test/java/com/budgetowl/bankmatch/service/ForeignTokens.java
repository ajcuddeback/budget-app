package com.budgetowl.bankmatch.service;

import java.util.UUID;

/** Lets an HTTP test hold a genuinely signed token of a household that is not the caller's. */
public final class ForeignTokens {

    private ForeignTokens() {}

    public static String issue(BankMatchTokens tokens, UUID transactionId) {
        return tokens.issue(UUID.randomUUID(), transactionId, 0);
    }
}
