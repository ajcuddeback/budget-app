package com.budgetowl.logs.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A level the administrator set for the app or one area, as stored in {@code log_levels} (V100).
 *
 * @param expiresAt when Debug or Trace ends by itself; null for the quieter levels, which never do
 */
public record StoredLevel(
        LevelScope scope, Severity level, Instant expiresAt, Instant changedAt, UUID changedBy) {

    public StoredLevel {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(level, "level");
        if (level.expires() != (expiresAt != null)) {
            throw new IllegalArgumentException("Debug and Trace expire; other levels do not");
        }
    }

    /** Whether it has ended by {@code now}. */
    public boolean expiredAt(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }
}
