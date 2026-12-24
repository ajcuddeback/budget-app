package com.budgetowl.calendar.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A member's private calendar link (ADR-0075). Holds the token's SHA-256 only, with no accessor;
 * the row cascades from its membership, so removing the member ends the link.
 */
@Entity
@Table(name = "calendar_feeds")
public class CalendarFeed implements HouseholdOwned {

    /**
     * Last used is written at most this often, so a calendar polling every few minutes is cheap.
     */
    public static final Duration LAST_USED_RESOLUTION = Duration.ofHours(1);

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, updatable = false)
    private String tokenHash;

    @Column(name = "include_amounts", nullable = false, updatable = false)
    private boolean includeAmounts;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    protected CalendarFeed() {
        // for JPA
    }

    /**
     * @param tokenHash lowercase-hex SHA-256 of the token; the token itself is the caller's to show
     *     once and forget
     */
    public static CalendarFeed issue(
            UUID householdId,
            UUID userId,
            String tokenHash,
            boolean includeAmounts,
            Instant createdAt) {
        CalendarFeed feed = new CalendarFeed();
        feed.id = UUID.randomUUID();
        feed.householdId = Objects.requireNonNull(householdId, "householdId");
        feed.userId = Objects.requireNonNull(userId, "userId");
        feed.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        feed.includeAmounts = includeAmounts;
        feed.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        return feed;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID userId() {
        return userId;
    }

    public boolean includesAmounts() {
        return includeAmounts;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant lastUsedAt() {
        return lastUsedAt;
    }

    /**
     * Records a fetch, at most once per {@link #LAST_USED_RESOLUTION}.
     *
     * @return whether anything changed, so the caller knows whether there is a write
     */
    public boolean markUsedAt(Instant now) {
        if (lastUsedAt != null && lastUsedAt.plus(LAST_USED_RESOLUTION).isAfter(now)) {
            return false;
        }
        this.lastUsedAt = now;
        return true;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CalendarFeed feed && id != null && id.equals(feed.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    /** Ids only: the hash is never printed. */
    @Override
    public String toString() {
        return "CalendarFeed[id=" + id + ", userId=" + userId + "]";
    }
}
