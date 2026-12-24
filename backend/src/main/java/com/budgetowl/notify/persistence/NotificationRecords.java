package com.budgetowl.notify.persistence;

import com.budgetowl.notify.domain.DeliveryStatus;
import com.budgetowl.notify.domain.NotificationEvent;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The delivery ledger (ADR-0074 decision 6) and the scheduler's list of destinations. Plain JDBC,
 * because a claim has to be one atomic statement: {@code INSERT ... ON CONFLICT DO NOTHING} on the
 * unique {@code (user_id, alert_key)}, or an {@code UPDATE} conditional on the row's state. Two
 * processes, or a run and a restart, cannot both win one.
 *
 * <p>Methods that are not about one household say so: the scheduler works across the instance and
 * reads no financial data here.
 */
@Repository
public class NotificationRecords {

    /** A member with a destination; the household comes from the row. */
    public record Target(UUID userId, UUID householdId) {}

    private final JdbcTemplate jdbc;

    public NotificationRecords(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Across the instance: every member who has a destination saved, in a stable order. */
    public List<Target> everyDestination() {
        return jdbc.query(
                "SELECT user_id, household_id FROM notification_settings"
                        + " WHERE destination_kind IS NOT NULL ORDER BY user_id",
                (row, index) ->
                        new Target(row.getObject(1, UUID.class), row.getObject(2, UUID.class)));
    }

    /** How each of these alerts stands for the member, by key; an alert never claimed is absent. */
    public Map<String, DeliveryStatus> statuses(
            UUID householdId, UUID userId, List<String> alertKeys) {
        if (alertKeys.isEmpty()) {
            return Map.of();
        }
        return jdbc
                .query(
                        "SELECT alert_key, status FROM notification_deliveries"
                                + " WHERE household_id = ? AND user_id = ?"
                                + " AND alert_key = ANY (?)",
                        (row, index) ->
                                Map.entry(
                                        row.getString(1), DeliveryStatus.valueOf(row.getString(2))),
                        householdId,
                        userId,
                        alertKeys.toArray(String[]::new))
                .stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * Claims a new alert. True only for the caller that inserted the row.
     *
     * <p>Native SQL because the claim is the conflict clause: JPQL has no {@code ON CONFLICT}.
     */
    public boolean claimNew(
            UUID householdId, UUID userId, NotificationEvent kind, String alertKey, Instant now) {
        return jdbc.update(
                        "INSERT INTO notification_deliveries"
                                + " (id, user_id, household_id, kind, alert_key, status, attempts,"
                                + " created_at, updated_at)"
                                + " VALUES (?, ?, ?, ?, ?, 'SENDING', 1, ?, ?)"
                                + " ON CONFLICT (user_id, alert_key) DO NOTHING",
                        UUID.randomUUID(),
                        userId,
                        householdId,
                        kind.name(),
                        alertKey,
                        Timestamp.from(now),
                        Timestamp.from(now))
                == 1;
    }

    /**
     * Claims a failed alert for another try, if it is due and has tries left. True only for the
     * caller whose update moved it from {@code FAILED} to {@code SENDING}.
     */
    public boolean claimRetry(
            UUID householdId, UUID userId, String alertKey, int maximumAttempts, Instant now) {
        return jdbc.update(
                        "UPDATE notification_deliveries"
                                + " SET status = 'SENDING', attempts = attempts + 1, updated_at = ?"
                                + " WHERE household_id = ? AND user_id = ? AND alert_key = ?"
                                + " AND status = 'FAILED' AND attempts < ?"
                                + " AND (next_attempt_at IS NULL OR next_attempt_at <= ?)",
                        Timestamp.from(now),
                        householdId,
                        userId,
                        alertKey,
                        maximumAttempts,
                        Timestamp.from(now))
                == 1;
    }

    /** The claimed alerts arrived. */
    public void markSent(UUID householdId, UUID userId, List<String> alertKeys, Instant now) {
        jdbc.update(
                "UPDATE notification_deliveries SET status = 'SENT', next_attempt_at = NULL,"
                        + " updated_at = ? WHERE household_id = ? AND user_id = ?"
                        + " AND alert_key = ANY (?) AND status = 'SENDING'",
                Timestamp.from(now),
                householdId,
                userId,
                alertKeys.toArray(String[]::new));
    }

    /**
     * The claimed alerts did not arrive: tried again from {@code retryAt}, or given up once they
     * have had {@code maximumAttempts}.
     */
    public void markFailed(
            UUID householdId,
            UUID userId,
            List<String> alertKeys,
            int maximumAttempts,
            Instant retryAt,
            Instant now) {
        jdbc.update(
                "UPDATE notification_deliveries"
                        + " SET status = CASE WHEN attempts >= ? THEN 'GAVE_UP' ELSE 'FAILED' END,"
                        + " next_attempt_at = ?, updated_at = ?"
                        + " WHERE household_id = ? AND user_id = ? AND alert_key = ANY (?)"
                        + " AND status = 'SENDING'",
                maximumAttempts,
                Timestamp.from(retryAt),
                Timestamp.from(now),
                householdId,
                userId,
                alertKeys.toArray(String[]::new));
    }

    /**
     * The claimed alerts failed in a way that may have followed a delivery (a late or refused
     * answer): never tried again, so nothing is sent twice (ADR-0074 decision 6).
     */
    public void markGivenUp(UUID householdId, UUID userId, List<String> alertKeys, Instant now) {
        jdbc.update(
                "UPDATE notification_deliveries SET status = 'GAVE_UP', next_attempt_at = NULL,"
                        + " updated_at = ? WHERE household_id = ? AND user_id = ?"
                        + " AND alert_key = ANY (?) AND status = 'SENDING'",
                Timestamp.from(now),
                householdId,
                userId,
                alertKeys.toArray(String[]::new));
    }

    /** Across the instance: forgets claims made before {@code before} (rule 17). */
    public int purgeBefore(Instant before) {
        return jdbc.update(
                "DELETE FROM notification_deliveries WHERE created_at < ?", Timestamp.from(before));
    }
}
