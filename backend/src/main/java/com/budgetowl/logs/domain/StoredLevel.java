package com.budgetowl.logs.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A level the administrator raised for the app or one area, as stored in {@code log_levels} (V98).
 * Only Debug or Trace: Info is the default and is never stored, and nothing is ever set quieter.
 *
 * @param expiresAt when it ends by itself; always set
 */
public record StoredLevel(
        LevelScope scope, Severity level, Instant expiresAt, Instant changedAt, UUID changedBy) {

    public StoredLevel {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(level, "level");
        if (!level.expires() || expiresAt == null) {
            throw new IllegalArgumentException("only Debug or Trace is stored, and it expires");
        }
    }

    /** Whether it has ended by {@code now}. */
    public boolean expiredAt(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }
}
