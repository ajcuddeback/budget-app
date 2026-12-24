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
 * A member's private calendar link (ADR-0075).
 *
 * <p><b>The token is never stored and never readable.</b> Only its lowercase-hex SHA-256 lives
 * here, written once and with no accessor that a response could reach for; {@code
 * ck_calendar_feeds_token_hash_sha256} makes a plaintext token unwritable.
 *
 * <p>The row belongs to a membership ({@code fk_calendar_feeds_member}, cascading from {@code
 * household_members}): removing the member deletes it, which is what makes "a removed member's
 * calendar stops" structural rather than something a service has to remember.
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

    /**
     * Whether {@code presentedHash} is this link's, compared in constant time. The lookup already
     * matched on the hash; this is the second, timing-independent check ADR-0075 asks for.
     */
    public boolean matches(String presentedHash) {
        return java.security.MessageDigest.isEqual(
                tokenHash.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                presentedHash.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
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
