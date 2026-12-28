package com.budgetowl.logs.domain;

import java.util.Objects;

/**
 * An {@link AdminAuditEvent} as the page lists it, with its actor's display name.
 *
 * @param actorName null once the account it names is gone: the record outlives the account
 */
public record AdminAuditEntry(AdminAuditEvent event, String actorName) {

    public AdminAuditEntry {
        Objects.requireNonNull(event, "event");
    }
}
