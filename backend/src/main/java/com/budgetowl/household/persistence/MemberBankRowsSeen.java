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

    /**
     * Moves it forward to {@code through}, never back and never past now: a client's clock cannot
     * hide rows that have not been written yet.
     */
    public void markSeen(UUID householdId, UUID userId, Instant through) {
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
}
