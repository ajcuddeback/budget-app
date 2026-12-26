package com.budgetowl.bank.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The bookkeeping around connections: the quota, sync runs, events, acknowledgements and the
 * restore marker. Plain JDBC: append-only rows and counts.
 *
 * <p>Methods that are not about one household say so: the scheduler, the key rotation and the
 * instance administrator's event list work across the instance and return no financial data.
 */
@Repository
public class BankRecords {

    /** A connection to work on; the household comes from its row (control C2). */
    public record Target(UUID connectionId, UUID householdId) {}

    /** The counted calls of one connection since some instant, and the oldest of each sort. */
    public record Usage(
            int total,
            int notScheduled,
            int syncNow,
            Instant lastSyncNow,
            Instant oldest,
            Instant oldestNotScheduled,
            Instant oldestSyncNow) {}

    /** One logged event. Counts only. */
    public record Event(
            long id,
            UUID householdId,
            UUID connectionId,
            UUID actorUserId,
            String event,
            Instant occurredAt,
            int written,
            int skipped,
            int held,
            int rejected) {}

    private final JdbcTemplate jdbc;

    public BankRecords(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------------------- quota

    /** Makes claim counting atomic for a household, until the transaction ends. */
    public void lockQuota(UUID householdId) {
        jdbc.query(
                "SELECT pg_advisory_xact_lock(hashtext(?))",
                row -> {},
                "budgetowl:bank-claims:" + householdId);
    }

    public List<Instant> claimsSince(UUID householdId, Instant since) {
        return jdbc.query(
                "SELECT called_at FROM bank_provider_calls"
                        + " WHERE household_id = ? AND kind = 'CLAIM' AND called_at > ?"
                        + " ORDER BY called_at",
                (row, index) -> row.getTimestamp(1).toInstant(),
                householdId,
                Timestamp.from(since));
    }

    public Usage usageSince(UUID householdId, UUID connectionId, Instant since) {
        return jdbc.queryForObject(
                """
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE kind <> 'SCHEDULE') AS not_scheduled,
                       count(*) FILTER (WHERE kind = 'SYNC_NOW') AS sync_now,
                       max(called_at) FILTER (WHERE kind = 'SYNC_NOW') AS last_sync_now,
                       min(called_at) AS oldest,
                       min(called_at) FILTER (WHERE kind <> 'SCHEDULE') AS oldest_not_scheduled,
                       min(called_at) FILTER (WHERE kind = 'SYNC_NOW') AS oldest_sync_now
                  FROM bank_provider_calls
                 WHERE household_id = ? AND connection_id = ? AND called_at > ?
                """,
                (row, index) ->
                        new Usage(
                                row.getInt("total"),
                                row.getInt("not_scheduled"),
                                row.getInt("sync_now"),
                                instant(row.getTimestamp("last_sync_now")),
                                instant(row.getTimestamp("oldest")),
                                instant(row.getTimestamp("oldest_not_scheduled")),
                                instant(row.getTimestamp("oldest_sync_now"))),
                householdId,
                connectionId,
                Timestamp.from(since));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    public void countCall(UUID householdId, UUID connectionId, String kind, Instant at) {
        jdbc.update(
                "INSERT INTO bank_provider_calls (household_id, connection_id, kind, called_at)"
                        + " VALUES (?, ?, ?, ?)",
                householdId,
                connectionId,
                kind,
                Timestamp.from(at));
    }

    /** Removes the latest counted call of {@code kind} since {@code since}, if there is one. */
    public void uncountCall(UUID householdId, UUID connectionId, String kind, Instant since) {
        jdbc.update(
                """
                DELETE FROM bank_provider_calls
                 WHERE id = (SELECT id FROM bank_provider_calls
                              WHERE household_id = ? AND connection_id = ? AND kind = ?
                                AND called_at >= ?
                              ORDER BY id DESC LIMIT 1)
                """,
                householdId,
                connectionId,
                kind,
                // The column keeps microseconds; the instant may carry nanoseconds.
                Timestamp.from(since.minusMillis(1)));
    }

    public void forgetCallsBefore(UUID householdId, Instant before) {
        jdbc.update(
                "DELETE FROM bank_provider_calls WHERE household_id = ? AND called_at < ?",
                householdId,
                Timestamp.from(before));
    }

    // -------------------------------------------------------------------------------- runs

    public void startRun(UUID id, UUID householdId, UUID connectionId, String trigger, Instant at) {
        jdbc.update(
                "INSERT INTO bank_sync_runs (id, household_id, connection_id, trigger, started_at)"
                        + " VALUES (?, ?, ?, ?, ?)",
                id,
                householdId,
                connectionId,
                trigger,
                Timestamp.from(at));
    }

    public void endRun(
            UUID householdId,
            UUID id,
            String outcome,
            int written,
            int skipped,
            int held,
            int rejected,
            Instant at) {
        jdbc.update(
                "UPDATE bank_sync_runs SET ended_at = ?, outcome = ?, written = ?, skipped = ?,"
                        + " held = ?, rejected = ? WHERE household_id = ? AND id = ?",
                Timestamp.from(at),
                outcome,
                written,
                skipped,
                held,
                rejected,
                householdId,
                id);
    }

    // ------------------------------------------------------------------------------ events

    public void event(
            UUID householdId,
            UUID connectionId,
            UUID actorUserId,
            String event,
            Instant at,
            int written,
            int skipped,
            int held,
            int rejected) {
        jdbc.update(
                "INSERT INTO bank_connection_events (household_id, connection_id, actor_user_id,"
                        + " event, occurred_at, written, skipped, held, rejected)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                householdId,
                connectionId,
                actorUserId,
                event,
                Timestamp.from(at),
                written,
                skipped,
                held,
                rejected);
    }

    /** Across the instance, newest first: for the instance administrator only. */
    public List<Event> events(int limit, long offset) {
        return jdbc.query(
                "SELECT id, household_id, connection_id, actor_user_id, event, occurred_at,"
                        + " written, skipped, held, rejected FROM bank_connection_events"
                        + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?",
                (row, index) ->
                        new Event(
                                row.getLong("id"),
                                row.getObject("household_id", UUID.class),
                                row.getObject("connection_id", UUID.class),
                                row.getObject("actor_user_id", UUID.class),
                                row.getString("event"),
                                row.getTimestamp("occurred_at").toInstant(),
                                row.getInt("written"),
                                row.getInt("skipped"),
                                row.getInt("held"),
                                row.getInt("rejected")),
                limit,
                offset);
    }

    public long eventCount() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM bank_connection_events", Long.class);
        return count == null ? 0 : count;
    }

    // ------------------------------------------------------------------- acknowledgements

    public boolean acknowledged(UUID userId, UUID householdId, int textVersion) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM connection_acknowledgements WHERE user_id = ?"
                                + " AND household_id = ? AND text_version = ?)",
                        Boolean.class,
                        userId,
                        householdId,
                        textVersion));
    }

    public void acknowledge(UUID userId, UUID householdId, int textVersion, Instant at) {
        jdbc.update(
                "INSERT INTO connection_acknowledgements (user_id, household_id, text_version,"
                        + " acknowledged_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                userId,
                householdId,
                textVersion,
                Timestamp.from(at));
    }

    // ------------------------------------------------------------------------ the instance

    /**
     * This database's restore marker as it is stored, or none. Only reads, so a check of a
     * connection's state may call it inside a read-only transaction (#174); a check never makes
     * one. None means no connection has been made, reconnected or resumed since this database was
     * created or restored (a backup leaves the marker out), and every connection then reads as
     * suspended by a restore (rule 4b).
     */
    public Optional<UUID> storedRestoreMarker() {
        return jdbc
                .queryForList("SELECT marker FROM instance_restore_marker WHERE id = 1", UUID.class)
                .stream()
                .findFirst();
    }

    /**
     * This database's restore marker, made if there is none: by connect, reconnect or resume, which
     * stamp it on the connection; never by a check. A restore loses it (a backup leaves it out), so
     * a restored database makes a new one and every older connection stops matching.
     */
    public UUID restoreMarker() {
        jdbc.update(
                "INSERT INTO instance_restore_marker (id, marker) VALUES (1, ?)"
                        + " ON CONFLICT (id) DO NOTHING",
                UUID.randomUUID());
        return jdbc.queryForObject(
                "SELECT marker FROM instance_restore_marker WHERE id = 1", UUID.class);
    }

    /** Every connection on the instance. */
    public List<Target> everyConnection() {
        return jdbc.query(
                "SELECT id, household_id FROM bank_connections ORDER BY created_at, id",
                (row, index) ->
                        new Target(
                                row.getObject("id", UUID.class),
                                row.getObject("household_id", UUID.class)));
    }

    /** Connections the schedule should sync now (rules 13 and 33). */
    public List<Target> dueConnections(Instant lastSyncBefore, Instant now) {
        return jdbc.query(
                """
                SELECT c.id, c.household_id FROM bank_connections c
                 WHERE c.status IN ('OK', 'PARTIAL', 'PROVIDER_DOWN', 'KEY_UNAVAILABLE',
                                    'RATE_LIMITED')
                   AND (c.last_sync_at IS NULL OR c.last_sync_at <= ?)
                   AND (c.rate_limited_until IS NULL OR c.rate_limited_until <= ?)
                   AND (EXISTS (SELECT 1 FROM bank_account_links l
                                 WHERE l.connection_id = c.id AND l.household_id = c.household_id)
                        OR EXISTS (SELECT 1 FROM bank_investment_links i
                                 WHERE i.connection_id = c.id AND i.household_id = c.household_id)
                        OR EXISTS (SELECT 1 FROM bank_loan_links o
                                 WHERE o.connection_id = c.id AND o.household_id = c.household_id))
                 ORDER BY c.last_sync_at NULLS FIRST, c.id
                """,
                (row, index) ->
                        new Target(
                                row.getObject("id", UUID.class),
                                row.getObject("household_id", UUID.class)),
                Timestamp.from(lastSyncBefore),
                Timestamp.from(now));
    }

    /**
     * Replaces one sealed credential, only if it is still the one that was read, so a rotation run
     * twice or beside a reconnect changes nothing it should not (control C13).
     */
    public boolean reseal(
            UUID householdId,
            UUID connectionId,
            String oldKeyId,
            byte[] ciphertext,
            byte[] nonce,
            String keyId) {
        return jdbc.update(
                        "UPDATE bank_connections SET secret = ?, nonce = ?, key_id = ?"
                                + " WHERE household_id = ? AND id = ? AND key_id = ?",
                        ciphertext,
                        nonce,
                        keyId,
                        householdId,
                        connectionId,
                        oldKeyId)
                == 1;
    }
}
