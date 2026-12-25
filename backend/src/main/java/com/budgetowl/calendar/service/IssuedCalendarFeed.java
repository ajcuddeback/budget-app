package com.budgetowl.calendar.service;

import java.time.Instant;
import java.util.UUID;

/**
 * A link just made: the one time its token leaves the server.
 *
 * @param secretPath {@code /cal/<token>.ics}. A path, not a URL: the client adds its own origin, so
 *     no link is ever built from a {@code Host} header a caller chose (ADR-0075)
 */
public record IssuedCalendarFeed(
        UUID id, String secretPath, Instant createdAt, boolean includeAmounts) {

    /** Redacted: the path is the credential. */
    @Override
    public String toString() {
        return "IssuedCalendarFeed[id=" + id + "]";
    }
}
