package com.budgetowl.bank.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Rows somebody recorded that carry no bank line yet: no {@code external_id} (neither synced nor
 * adopted) and not written by an import. Every query names a household and binds every value.
 *
 * <p>Used by "Same one?" for a changed amount (rule 22a) and by the account's balance gap (rule
 * 32b). Nothing here writes.
 */
@Repository
public class RecordedRows {

    /** Recorded by a person, not a statement line of its own, and not a balance correction. */
    private static final String UNMATCHED =
            """
            t.external_id IS NULL AND t.import_batch_id IS NULL AND NOT t.balance_correction
            """;

    private final JdbcTemplate jdbc;

    public RecordedRows(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A recorded row and its payee's name, if it has one. */
    public record Row(UUID id, LocalDate date, BigDecimal amount, String payeeName) {

        /** Carries an amount and a payee; never printed. */
        @Override
        public String toString() {
            return "Row[" + id + "]";
        }
    }

    /** One account's unmatched rows between two dates, oldest first. */
    public List<Row> near(UUID householdId, UUID accountId, LocalDate from, LocalDate to) {
        return jdbc.query(
                "SELECT t.id, t.date, t.amount, p.name AS payee FROM transactions t"
                        + " LEFT JOIN payees p ON p.id = t.payee_id"
                        + " AND p.household_id = t.household_id"
                        + " WHERE t.household_id = ? AND t.account_id = ?"
                        + " AND t.date >= ? AND t.date <= ? AND "
                        + UNMATCHED
                        + " ORDER BY t.date, t.created_at, t.id",
                (row, index) -> row(row),
                householdId,
                accountId,
                from,
                to);
    }

    /** These rows, where they are unmatched. */
    public List<Row> unmatched(UUID householdId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query(
                "SELECT t.id, t.date, t.amount, p.name AS payee FROM transactions t"
                        + " LEFT JOIN payees p ON p.id = t.payee_id"
                        + " AND p.household_id = t.household_id"
                        + " WHERE t.household_id = ? AND t.id = ANY (?) AND "
                        + UNMATCHED
                        + " ORDER BY t.date, t.created_at, t.id",
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setArray(
                            2,
                            statement
                                    .getConnection()
                                    .createArrayOf("uuid", ids.toArray(UUID[]::new)));
                },
                (row, index) -> row(row));
    }

    /**
     * What keeps each of these rows' amount where it is, if anything (rule 22a): what a plan item,
     * a card, a transfer or a reconciled statement recorded is theirs to change, not a bank
     * question's. A split row's lines must add up to it (#96, else the deferred trigger refuses the
     * commit), and money moved to an investment set the investment's value by it (#161). An
     * envelope entry is not on the list: its amount follows the row's, as an edit does. A row
     * absent from the answer is free.
     */
    public Map<UUID, String> amountHolds(UUID householdId, Collection<UUID> ids) {
        Map<UUID, String> holds = new HashMap<>();
        if (ids.isEmpty()) {
            return holds;
        }
        jdbc.query(
                """
                SELECT id, hold FROM (
                  SELECT t.id, CASE
                    WHEN t.transfer_group_id IS NOT NULL THEN 'TRANSFER'
                    WHEN t.status = 'RECONCILED' THEN 'RECONCILED'
                    WHEN EXISTS (SELECT 1 FROM bill_occurrences b
                                  WHERE b.household_id = t.household_id
                                    AND b.transaction_id = t.id) THEN 'BILL'
                    WHEN EXISTS (SELECT 1 FROM debt_payments d
                                  WHERE d.household_id = t.household_id
                                    AND (d.transaction_id = t.id
                                         OR d.plan_link_transaction_id = t.id)) THEN 'DEBT'
                    WHEN EXISTS (SELECT 1 FROM goal_contributions g
                                  WHERE g.household_id = t.household_id
                                    AND g.transaction_id = t.id) THEN 'GOAL'
                    WHEN EXISTS (SELECT 1 FROM income_receipts r
                                  WHERE r.household_id = t.household_id
                                    AND r.transaction_id = t.id) THEN 'PAYCHECK'
                    WHEN t.card_payment_group_id IS NOT NULL
                      OR EXISTS (SELECT 1 FROM card_item_payments c
                                  WHERE c.household_id = t.household_id
                                    AND (c.item_id = t.id OR c.payment_id = t.id))
                      OR EXISTS (SELECT 1 FROM card_cash_backs k
                                  WHERE k.household_id = t.household_id
                                    AND k.transaction_id = t.id) THEN 'CARD'
                    WHEN EXISTS (SELECT 1 FROM transaction_splits sp
                                  WHERE sp.household_id = t.household_id
                                    AND sp.transaction_id = t.id) THEN 'SPLIT'
                    WHEN EXISTS (SELECT 1 FROM investment_moves v
                                  WHERE v.household_id = t.household_id
                                    AND v.transaction_id = t.id) THEN 'INVESTMENT'
                    WHEN t.card_charge IS NOT NULL
                      OR t.amount > 0 AND EXISTS (SELECT 1 FROM envelope_entries e
                                  WHERE e.household_id = t.household_id
                                    AND e.transaction_id = t.id)
                      OR EXISTS (SELECT 1 FROM metal_entries m
                                  WHERE m.household_id = t.household_id
                                    AND m.transaction_id = t.id)
                      OR EXISTS (SELECT 1 FROM assets s
                                  WHERE s.household_id = t.household_id
                                    AND s.sold_transaction_id = t.id) THEN 'OTHER'
                    END AS hold
                  FROM transactions t
                  WHERE t.household_id = ? AND t.id = ANY (?)
                ) held WHERE hold IS NOT NULL
                """,
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setArray(
                            2,
                            statement
                                    .getConnection()
                                    .createArrayOf("uuid", ids.toArray(UUID[]::new)));
                },
                row -> {
                    holds.put(row.getObject("id", UUID.class), row.getString("hold"));
                });
        return holds;
    }

    /** How many unmatched rows a span holds, and what they add up to. */
    public record Tally(long count, BigDecimal total) {

        @Override
        public String toString() {
            return "Tally[" + count + "]";
        }
    }

    /**
     * Unmatched, not reconciled rows in one account dated from {@code from} to {@code to}, both
     * included, newest first, at most {@code limit} of them.
     */
    public List<Row> unmatchedIn(
            UUID householdId, UUID accountId, LocalDate from, LocalDate to, int limit) {
        return jdbc.query(
                "SELECT t.id, t.date, t.amount, p.name AS payee FROM transactions t"
                        + " LEFT JOIN payees p ON p.id = t.payee_id"
                        + " AND p.household_id = t.household_id"
                        + " WHERE t.household_id = ? AND t.account_id = ?"
                        + " AND t.status <> 'RECONCILED'"
                        + " AND t.date >= ? AND t.date <= ? AND "
                        + UNMATCHED
                        + " ORDER BY t.date DESC, t.created_at DESC, t.id DESC LIMIT ?",
                (row, index) -> row(row),
                householdId,
                accountId,
                from,
                to,
                limit);
    }

    /** The count and sum of what {@link #unmatchedIn} lists, without the limit. */
    public Tally tally(UUID householdId, UUID accountId, LocalDate from, LocalDate to) {
        return jdbc.queryForObject(
                "SELECT count(*) AS rows, coalesce(sum(t.amount), 0) AS total"
                        + " FROM transactions t"
                        + " WHERE t.household_id = ? AND t.account_id = ?"
                        + " AND t.status <> 'RECONCILED'"
                        + " AND t.date >= ? AND t.date <= ? AND "
                        + UNMATCHED,
                (row, index) -> new Tally(row.getLong("rows"), row.getBigDecimal("total")),
                householdId,
                accountId,
                from,
                to);
    }

    private static Row row(java.sql.ResultSet row) throws java.sql.SQLException {
        return new Row(
                row.getObject("id", UUID.class),
                row.getObject("date", LocalDate.class),
                row.getBigDecimal("amount"),
                row.getString("payee"));
    }
}
