package com.budgetowl.household.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * When a member last looked at the rows a bank sync wrote (#184, bank-connections.md rule 33d).
 * Rows written after it show "New" to that member, and to nobody else.
 *
 * <p>A member who has never looked has seen everything written before they joined. Every statement
 * names the household and the user, so a member can only read or move their own.
 */
@Repository
public class MemberBankRowsSeen {

    /** Later than any row: a database can store it, unlike {@link Instant#MAX}. */
    public static final Instant NEVER = Instant.parse("9999-12-31T00:00:00Z");

    /** The earliest mark a member may set (#184): nothing a bank sync wrote is older. */
    public static final Instant EARLIEST_MARK = Instant.EPOCH;

    /** The latest mark a member may ask for: the last moment of 9999-12-31. */
    public static final Instant LATEST_MARK = Instant.parse("9999-12-31T23:59:59.999999999Z");

    private final JdbcTemplate jdbc;

    public MemberBankRowsSeen(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @return when this member last looked; {@link #NEVER} for somebody who is not a member, so
     *     nothing is ever New to them
     */
    public Instant seenAt(UUID householdId, UUID userId) {
        return jdbc
                .query(
                        """
                        SELECT coalesce(bank_rows_seen_at, joined_at) AS seen
                          FROM household_members WHERE household_id = ? AND user_id = ?
                        """,
                        (row, index) -> row.getTimestamp("seen").toInstant(),
                        householdId,
                        userId)
                .stream()
                .findFirst()
                .orElse(NEVER);
    }

    /** Whether {@code through} is a mark a member may ask for, from 1970 to the end of 9999. */
    public static boolean isMarkable(Instant through) {
        return !through.isBefore(EARLIEST_MARK) && !through.isAfter(LATEST_MARK);
    }

    /**
     * Moves it forward to {@code through}, never back and never past now: a client's clock cannot
     * hide rows that have not been written yet.
     *
     * @throws IllegalArgumentException for a {@code through} outside {@link #isMarkable}: the web
     *     edge refuses it first, and a timestamp that far out is not one to hand the database
     */
    public void markSeen(UUID householdId, UUID userId, Instant through) {
        if (!isMarkable(through)) {
            throw new IllegalArgumentException("seen mark out of range for userId=" + userId);
        }
        jdbc.update(
                """
                UPDATE household_members
                   SET bank_rows_seen_at = greatest(coalesce(bank_rows_seen_at, joined_at),
                                                    least(?, now()))
                 WHERE household_id = ? AND user_id = ?
                """,
                Timestamp.from(through),
                householdId,
                userId);
    }

    /** Which of these rows a bank sync wrote after {@code since}: New to whoever's mark it is. */
    public java.util.Set<UUID> newAmong(
            UUID householdId, Instant since, java.util.Collection<UUID> transactionIds) {
        java.util.Set<UUID> found = new java.util.HashSet<>();
        if (transactionIds.isEmpty()) {
            return found;
        }
        jdbc.query(
                """
                SELECT transaction_id FROM bank_seen_transactions
                 WHERE household_id = ? AND written AND created_at > ?
                   AND transaction_id = ANY (?)
                """,
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setTimestamp(2, Timestamp.from(since));
                    statement.setArray(
                            3,
                            statement
                                    .getConnection()
                                    .createArrayOf("uuid", transactionIds.toArray(UUID[]::new)));
                },
                row -> {
                    found.add(row.getObject("transaction_id", UUID.class));
                });
        return found;
    }
}
