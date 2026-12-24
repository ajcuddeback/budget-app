package com.budgetowl.bank.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * What a sealed credential belongs to. Unsealing under any other context fails, so a ciphertext
 * moved to another row cannot be read (ADR-0066).
 */
public record SecretContext(ProviderId provider, UUID connectionId, UUID householdId) {

    public SecretContext {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(householdId, "householdId");
    }
}
