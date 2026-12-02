package com.budgetowl.debt.persistence;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Every anchor a debt has had: append-only (V47). {@code debts} keeps the current one and stays the
 * source of truth for today; this is what the net worth history reads a past day from.
 *
 * <p>Plain JDBC, because the row is written from inside Hibernate's flush, on the writing
 * transaction's own connection, so it commits or rolls back with the anchor it records. Every
 * statement takes the household id. Amounts are never logged.
 */
@Repository
public class DebtAnchorRepository {

    /** One anchor, as it was set. */
    public record Anchor(
            UUID debtId,
            LocalDate anchorDate,
            BigDecimal balance,
            String source,
            java.time.Instant writtenAt) {

        @Override
        public String toString() {
            return "Anchor[debtId=" + debtId + ", anchorDate=" + anchorDate + "]";
        }
    }

    private final JdbcTemplate jdbc;

    public DebtAnchorRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Appends an anchor. There is no update and no delete: a debt's deletion cascades. */
    public void append(
            UUID householdId, UUID debtId, LocalDate date, BigDecimal balance, String source) {
        jdbc.update(
                "INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source)"
                        + " VALUES (?, ?, ?, ?, ?)",
                householdId,
                debtId,
                Date.valueOf(date),
                balance,
                source);
    }

    /** The earliest anchor date a debt has had, or null when none is kept. */
    public LocalDate earliest(UUID householdId, UUID debtId) {
        return jdbc.queryForObject(
                "SELECT min(anchor_date) FROM debt_anchors WHERE household_id = ? AND debt_id = ?",
                LocalDate.class,
                householdId,
                debtId);
    }

    /** Every anchor of every debt in the household, oldest date first, then oldest written. */
    public List<Anchor> findAll(UUID householdId) {
        return jdbc.query(
                "SELECT debt_id, anchor_date, balance, source, created_at FROM debt_anchors"
                        + " WHERE household_id = ? ORDER BY anchor_date ASC, created_at ASC, id ASC",
                (row, number) ->
                        new Anchor(
                                row.getObject("debt_id", UUID.class),
                                row.getObject("anchor_date", LocalDate.class),
                                row.getBigDecimal("balance"),
                                row.getString("source"),
                                row.getTimestamp("created_at").toInstant()),
                householdId);
    }
}
