package com.budgetowl.idempotency.persistence;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DeadlockLoserDataAccessException;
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
        try {
            jdbc.update(
                    """
                    DELETE FROM idempotency_keys
                     WHERE household_id = ? AND user_id = ? AND idem_key = ? AND created_at < ?
                    """,
                    householdId,
                    userId,
                    key,
                    at(olderThan));
        } catch (DataAccessException failure) {
            throw lockFailure(failure);
        }
    }

    /**
     * {@code SET LOCAL lock_timeout}: for the rest of this transaction only. A duplicate that waits
     * on the unique index is bounded by it, and gets the lock-not-granted failure that becomes
     * {@code 409 record-busy}.
     *
     * @param timeout written as whole milliseconds, so the statement is never built from text
     */
    public void boundTheWait(Duration timeout) {
        jdbc.execute("SET LOCAL lock_timeout = " + timeout.toMillis());
    }

    /** Puts the transaction's lock wait back to the database's own setting. */
    public void restoreTheWait() {
        jdbc.execute("SET LOCAL lock_timeout TO DEFAULT");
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
        int inserted;
        try {
            inserted = insert(id, householdId, userId, key, fingerprint, createdAt);
        } catch (DataAccessException failure) {
            throw lockFailure(failure);
        }
        return inserted == 1;
    }

    private int insert(
            UUID id,
            UUID householdId,
            UUID userId,
            String key,
            String fingerprint,
            Instant createdAt) {
        return jdbc.update(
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
    }

    /**
     * PostgreSQL's "lock not available" (55P03, the {@code lock_timeout} firing) and deadlock
     * (40P01) reach here as a generic {@code UncategorizedSQLException}, which would be a 500. They
     * are retryable answers, so they are named as such for {@code ApiExceptionHandler}'s {@code 409
     * record-busy}. Anything else is rethrown as it was.
     */
    private static DataAccessException lockFailure(DataAccessException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                if ("55P03".equals(sql.getSQLState())) {
                    return new CannotAcquireLockException("idempotency key is held", failure);
                }
                if ("40P01".equals(sql.getSQLState())) {
                    return new DeadlockLoserDataAccessException(
                            "idempotency key deadlock", failure);
                }
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return failure;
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
