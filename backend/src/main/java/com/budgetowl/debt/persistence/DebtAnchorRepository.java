package com.budgetowl.debt.persistence;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Every anchor a debt has had (V47). Never updated. A household can remove an old statement it
 * added for an earlier date (V48, #73), and any other kept anchor except the debt's current one
 * (#74), which is how a mistyped date stops being read. {@code debts} keeps the current one and
 * stays the source of truth for today; this is what the net worth history reads a past day from.
 *
 * <p>Plain JDBC, because the row is written from inside Hibernate's flush, on the writing
 * transaction's own connection, so it commits or rolls back with the anchor it records. Every
 * statement takes the household id. Amounts are never logged.
 */
@Repository
public class DebtAnchorRepository {

    /**
     * The source of an old statement a household added for an earlier date (#73): the only kind of
     * anchor that supersedes nothing.
     */
    public static final String PAST_STATEMENT = "PAST_STATEMENT";

    /** One anchor, as it was set. */
    public record Anchor(
            UUID id,
            UUID debtId,
            LocalDate anchorDate,
            BigDecimal balance,
            String source,
            java.time.Instant writtenAt) {

        /** Whether it is an old statement, which supersedes nothing. */
        public boolean isPastStatement() {
            return PAST_STATEMENT.equals(source);
        }

        @Override
        public String toString() {
            return "Anchor[debtId=" + debtId + ", anchorDate=" + anchorDate + "]";
        }
    }

    private final JdbcTemplate jdbc;

    public DebtAnchorRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Appends an anchor. There is no update; a household removes any but the current one, and a
     * debt's deletion cascades.
     */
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
                "SELECT id, debt_id, anchor_date, balance, source, created_at FROM debt_anchors"
                        + " WHERE household_id = ? ORDER BY anchor_date ASC, created_at ASC, id ASC",
                (row, number) -> anchor(row),
                householdId);
    }

    /** One debt's kept anchors, oldest date first, then oldest written. */
    public List<Anchor> findForDebt(UUID householdId, UUID debtId) {
        return jdbc.query(
                "SELECT id, debt_id, anchor_date, balance, source, created_at FROM debt_anchors"
                        + " WHERE household_id = ? AND debt_id = ?"
                        + " ORDER BY anchor_date ASC, created_at ASC, id ASC",
                (row, number) -> anchor(row),
                householdId,
                debtId);
    }

    /** Appends an old statement and returns its id. */
    public UUID appendPastStatement(
            UUID householdId, UUID debtId, LocalDate date, BigDecimal balance) {
        return jdbc.queryForObject(
                "INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source)"
                        + " VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class,
                householdId,
                debtId,
                Date.valueOf(date),
                balance,
                PAST_STATEMENT);
    }

    /** How many old statements the debt has. */
    public long countPastStatements(UUID householdId, UUID debtId) {
        Long count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM debt_anchors"
                                + " WHERE household_id = ? AND debt_id = ? AND source = ?",
                        Long.class,
                        householdId,
                        debtId,
                        PAST_STATEMENT);
        return count == null ? 0 : count;
    }

    /**
     * Removes one kept anchor that is not {@code currentId}: an old statement (#73), a confirmation
     * since replaced, or the balance the debt was created with (#74). The current anchor is in the
     * {@code WHERE}, so it can never be removed through here whatever id is given. Scoped by
     * household and debt as well as id.
     *
     * @param currentId the anchor {@code debts} holds today, worked out under the debt's lock, or
     *     null when the debt keeps none but old statements; then only an old statement can go, so a
     *     caller that lost track of the current anchor can never remove a confirmed one
     * @return the removed row's date, or empty when no such anchor exists or it is the current one
     */
    public Optional<LocalDate> deleteSuperseded(
            UUID householdId, UUID debtId, UUID anchorId, UUID currentId) {
        List<LocalDate> removed =
                jdbc.query(
                        "DELETE FROM debt_anchors WHERE id = ? AND household_id = ?"
                                + " AND debt_id = ? AND id IS DISTINCT FROM ?"
                                + " AND (?::uuid IS NOT NULL OR source = ?) RETURNING anchor_date",
                        (row, number) -> row.getObject("anchor_date", LocalDate.class),
                        anchorId,
                        householdId,
                        debtId,
                        currentId,
                        currentId,
                        PAST_STATEMENT);
        return removed.stream().findFirst();
    }

    private static Anchor anchor(java.sql.ResultSet row) throws java.sql.SQLException {
        return new Anchor(
                row.getObject("id", UUID.class),
                row.getObject("debt_id", UUID.class),
                row.getObject("anchor_date", LocalDate.class),
                row.getBigDecimal("balance"),
                row.getString("source"),
                row.getTimestamp("created_at").toInstant());
    }
}
