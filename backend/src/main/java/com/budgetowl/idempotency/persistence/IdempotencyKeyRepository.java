package com.budgetowl.idempotency.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The {@code idempotency_keys} table (ADR-0063).
 *
 * <p>Plain SQL with bound parameters rather than a JPA entity: the one statement that matters, an
 * {@code INSERT ... ON CONFLICT DO NOTHING}, is the mechanism — a concurrent duplicate blocks on
 * the unique index until the first request commits — and an entity would only hide it. It runs on
 * the same connection as the request's JPA work, because the interceptor's transaction is a {@code
 * JpaTransactionManager} one.
 *
 * <p>Every method that reads or writes a key takes the household and the user; the key alone never
 * names a row.
 */
@Repository
public class IdempotencyKeyRepository {

    /**
     * What a repeated key finds. The status and body are null only for the inserting transaction.
     */
    public record StoredKey(
            UUID id, String requestFingerprint, Integer responseStatus, String responseBody) {

        public boolean isComplete() {
            return responseStatus != null && responseBody != null;
        }
    }

    private final JdbcTemplate jdbc;

    public IdempotencyKeyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Removes this key's row if it is older than the cutoff, so that a key older than the retention
     * behaves as new even when the purge has not reached it yet.
     */
    public void deleteIfOlderThan(UUID householdId, UUID userId, String key, Instant olderThan) {
        jdbc.update(
                """
                DELETE FROM idempotency_keys
                 WHERE household_id = ? AND user_id = ? AND idem_key = ? AND created_at < ?
                """,
                householdId,
                userId,
                key,
                at(olderThan));
    }

    /**
     * Claims the key. Blocks while another transaction holds an uncommitted row for the same key,
     * then either inserts (the other rolled back) or does nothing (the other committed).
     *
     * @return whether this call inserted the row
     */
    public boolean claim(
            UUID id,
            UUID householdId,
            UUID userId,
            String key,
            String fingerprint,
            Instant createdAt) {
        int inserted =
                jdbc.update(
                        """
                        INSERT INTO idempotency_keys
                               (id, household_id, user_id, idem_key, request_fingerprint, created_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON CONFLICT (household_id, user_id, idem_key) DO NOTHING
                        """,
                        id,
                        householdId,
                        userId,
                        key,
                        fingerprint,
                        at(createdAt));
        return inserted == 1;
    }

    public Optional<StoredKey> find(UUID householdId, UUID userId, String key) {
        return jdbc
                .query(
                        """
                        SELECT id, request_fingerprint, response_status, response_body
                          FROM idempotency_keys
                         WHERE household_id = ? AND user_id = ? AND idem_key = ?
                        """,
                        (row, number) ->
                                new StoredKey(
                                        row.getObject("id", UUID.class),
                                        row.getString("request_fingerprint"),
                                        row.getObject("response_status", Integer.class),
                                        row.getString("response_body")),
                        householdId,
                        userId,
                        key)
                .stream()
                .findFirst();
    }

    public void complete(
            UUID householdId, UUID userId, UUID id, int responseStatus, String responseBody) {
        int updated =
                jdbc.update(
                        """
                        UPDATE idempotency_keys
                           SET response_status = ?, response_body = ?
                         WHERE id = ? AND household_id = ? AND user_id = ?
                        """,
                        responseStatus,
                        responseBody,
                        id,
                        householdId,
                        userId);
        if (updated != 1) {
            throw new IllegalStateException("the idempotency key row to complete is missing");
        }
    }

    /**
     * One bounded batch of the purge: at most {@code limit} rows older than the cutoff, oldest
     * first.
     *
     * @return how many were deleted
     */
    public int deleteBatchOlderThan(Instant olderThan, int limit) {
        return jdbc.update(
                """
                DELETE FROM idempotency_keys
                 WHERE id IN (SELECT id FROM idempotency_keys
                               WHERE created_at < ?
                               ORDER BY created_at
                               LIMIT ?)
                """,
                at(olderThan),
                limit);
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
