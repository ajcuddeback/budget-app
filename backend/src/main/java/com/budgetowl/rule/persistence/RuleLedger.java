package com.budgetowl.rule.persistence;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.investmove.persistence.MovedRows;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What rules read and record beside the rule rows themselves (docs/features/transaction-rules.md):
 * names for the list, the past rows that still need a category, and <em>Apply to past rows</em>'s
 * runs for their undo.
 *
 * <p>Plain JDBC, every statement bound and every one naming the household. Nothing from a payee or
 * a rule is concatenated into SQL; a rule's text is matched with {@code strpos} and {@code =} on
 * {@code lower()}, never {@code LIKE}, so it needs no escaping.
 */
@Repository
public class RuleLedger {

    private final JdbcTemplate jdbc;

    public RuleLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Payee names by id, for rules that name a payee. */
    public Map<UUID, String> payeeNames(UUID householdId, Collection<UUID> ids) {
        Map<UUID, String> names = new HashMap<>();
        if (ids.isEmpty()) {
            return names;
        }
        jdbc.query(
                "SELECT id, name FROM payees WHERE household_id = ? AND id = ANY (?)",
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setArray(
                            2,
                            statement
                                    .getConnection()
                                    .createArrayOf("uuid", ids.toArray(UUID[]::new)));
                },
                row -> {
                    names.put(row.getObject("id", UUID.class), row.getString("name"));
                });
        return names;
    }

    /** A category as a rule needs it. */
    public record CategoryName(UUID id, String name, boolean archived) {

        @Override
        public String toString() {
            return "CategoryName[id=" + id + "]";
        }
    }

    public Map<UUID, CategoryName> categories(UUID householdId) {
        Map<UUID, CategoryName> found = new HashMap<>();
        jdbc.query(
                "SELECT id, name, archived FROM categories WHERE household_id = ?",
                row -> {
                    UUID id = row.getObject("id", UUID.class);
                    found.put(
                            id,
                            new CategoryName(
                                    id, row.getString("name"), row.getBoolean("archived")));
                },
                householdId);
        return found;
    }

    public Map<UUID, String> accountNames(UUID householdId) {
        Map<UUID, String> found = new HashMap<>();
        jdbc.query(
                "SELECT id, name FROM accounts WHERE household_id = ?",
                row -> {
                    found.put(row.getObject("id", UUID.class), row.getString("name"));
                },
                householdId);
        return found;
    }

    /** The household's investments by id, for the rules that file rows to one (#161). */
    public Map<UUID, String> investmentNames(UUID householdId) {
        Map<UUID, String> found = new HashMap<>();
        jdbc.query(
                "SELECT id, name FROM assets WHERE household_id = ? AND kind = 'INVESTMENT'",
                row -> {
                    found.put(row.getObject("id", UUID.class), row.getString("name"));
                },
                householdId);
        return found;
    }

    /** Whether this is one of the household's investments, not sold. */
    public boolean isInvestment(UUID householdId, UUID assetId) {
        Integer found =
                jdbc.queryForObject(
                        "SELECT count(*) FROM assets WHERE household_id = ? AND id = ?"
                                + " AND kind = 'INVESTMENT' AND sold_on IS NULL",
                        Integer.class,
                        householdId,
                        assetId);
        return found != null && found > 0;
    }

    /** A past row that still needs a category, as a rule sees it. */
    public record PastRow(
            UUID id,
            UUID accountId,
            LocalDate date,
            BigDecimal amount,
            UUID payeeId,
            String payeeName) {

        @Override
        public String toString() {
            return "PastRow[id=" + id + "]";
        }
    }

    /**
     * Rows that still need a category and whose payee meets this rule's text, account and range,
     * newest first. "Still needs a category" is the strictest reading (rule 8): no category, not a
     * transfer leg, not a balance correction, not part of a card payment, not filed in an envelope,
     * and not split (#96): a split row has no category of its own because its lines carry them, and
     * filing it under one would break the split (V85's trigger refuses it at commit).
     *
     * @param folded the rule's text, already lower-cased; the caller re-checks every row in Java,
     *     so a difference between PostgreSQL's {@code lower} and Java's only ever leaves a row out
     */
    public List<PastRow> needingACategory(
            UUID householdId,
            RuleMatchKind kind,
            String folded,
            UUID accountId,
            BigDecimal amountMin,
            BigDecimal amountMax,
            int limit) {
        String textTest =
                switch (kind) {
                    case CONTAINS -> "strpos(lower(p.name), ?) > 0";
                    case STARTS_WITH -> "left(lower(p.name), length(?)) = ?";
                    case EXACT -> "lower(p.name) = ?";
                };
        List<Object> arguments = new ArrayList<>();
        arguments.add(householdId);
        arguments.add(householdId);
        arguments.add(folded);
        if (kind == RuleMatchKind.STARTS_WITH) {
            arguments.add(folded);
        }
        StringBuilder sql =
                new StringBuilder(
                        """
                        SELECT t.id, t.account_id, t.date, t.amount, t.payee_id, p.name
                          FROM transactions t
                          JOIN payees p ON p.id = t.payee_id AND p.household_id = ?
                         WHERE t.household_id = ?
                           AND t.category_id IS NULL
                           AND t.transfer_group_id IS NULL
                           AND t.card_payment_group_id IS NULL
                           AND NOT t.balance_correction
                           AND NOT EXISTS (SELECT 1 FROM envelope_entries e
                                            WHERE e.household_id = t.household_id
                                              AND e.transaction_id = t.id)
                           AND NOT EXISTS (SELECT 1 FROM transaction_splits s
                                            WHERE s.household_id = t.household_id
                                              AND s.transaction_id = t.id)
                           AND"""
                                + MovedRows.NOT_MOVED_SQL
                                + """
                           AND\s""");
        sql.append(textTest);
        if (accountId != null) {
            sql.append(" AND t.account_id = ?");
            arguments.add(accountId);
        }
        if (amountMin != null) {
            sql.append(" AND abs(t.amount) >= ?");
            arguments.add(amountMin);
        }
        if (amountMax != null) {
            sql.append(" AND abs(t.amount) <= ?");
            arguments.add(amountMax);
        }
        sql.append(" ORDER BY t.date DESC, t.id DESC LIMIT ?");
        arguments.add(limit);
        return jdbc.query(
                sql.toString(),
                (row, index) ->
                        new PastRow(
                                row.getObject("id", UUID.class),
                                row.getObject("account_id", UUID.class),
                                row.getObject("date", LocalDate.class),
                                row.getBigDecimal("amount"),
                                row.getObject("payee_id", UUID.class),
                                row.getString("name")),
                arguments.toArray());
    }

    /** Whether an envelope entry now names the row; checked again under the row's lock. */
    public boolean filedInAnEnvelope(UUID householdId, UUID transactionId) {
        Boolean found =
                jdbc.queryForObject(
                        """
                        SELECT EXISTS (SELECT 1 FROM envelope_entries
                                        WHERE household_id = ? AND transaction_id = ?)
                        """,
                        Boolean.class,
                        householdId,
                        transactionId);
        return Boolean.TRUE.equals(found);
    }

    /** Whether the row is split into lines (#96); checked again under the row's lock. */
    public boolean split(UUID householdId, UUID transactionId) {
        Boolean found =
                jdbc.queryForObject(
                        """
                        SELECT EXISTS (SELECT 1 FROM transaction_splits
                                        WHERE household_id = ? AND transaction_id = ?)
                        """,
                        Boolean.class,
                        householdId,
                        transactionId);
        return Boolean.TRUE.equals(found);
    }

    // ------------------------------------------------------------------------------------ runs

    /** One run of Apply to past rows. */
    public record Run(UUID id, UUID ruleId, int filed, Instant createdAt, Instant undoneAt) {}

    /** What one row was, and what a run set. */
    public record RunRow(
            UUID transactionId, UUID previousPayeeId, UUID setCategoryId, UUID setPayeeId) {}

    public void recordRun(
            UUID householdId, UUID runId, UUID ruleId, UUID actorId, List<RunRow> rows) {
        jdbc.update(
                """
                INSERT INTO rule_runs (id, household_id, rule_id, filed, created_by)
                VALUES (?, ?, ?, ?, ?)
                """,
                runId,
                householdId,
                ruleId,
                rows.size(),
                actorId);
        jdbc.batchUpdate(
                """
                INSERT INTO rule_run_rows (run_id, household_id, transaction_id,
                                           previous_payee_id, set_category_id, set_payee_id)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                rows,
                500,
                (statement, row) -> {
                    statement.setObject(1, runId);
                    statement.setObject(2, householdId);
                    statement.setObject(3, row.transactionId());
                    statement.setObject(4, row.previousPayeeId());
                    statement.setObject(5, row.setCategoryId());
                    statement.setObject(6, row.setPayeeId());
                });
    }

    /** The run, locked {@code FOR UPDATE} so two undos of it queue. */
    public Optional<Run> runForUpdate(UUID householdId, UUID runId) {
        List<Run> found =
                jdbc.query(
                        """
                        SELECT id, rule_id, filed, created_at, undone_at FROM rule_runs
                         WHERE household_id = ? AND id = ? FOR UPDATE
                        """,
                        (row, index) -> run(row),
                        householdId,
                        runId);
        return found.stream().findFirst();
    }

    public List<RunRow> runRows(UUID householdId, UUID runId) {
        return jdbc.query(
                """
                SELECT transaction_id, previous_payee_id, set_category_id, set_payee_id
                  FROM rule_run_rows WHERE household_id = ? AND run_id = ?
                 ORDER BY transaction_id
                """,
                (row, index) ->
                        new RunRow(
                                row.getObject("transaction_id", UUID.class),
                                row.getObject("previous_payee_id", UUID.class),
                                row.getObject("set_category_id", UUID.class),
                                row.getObject("set_payee_id", UUID.class)),
                householdId,
                runId);
    }

    public void markUndone(UUID householdId, UUID runId) {
        jdbc.update(
                """
                UPDATE rule_runs SET undone_at = now(), updated_at = now(), version = version + 1
                 WHERE household_id = ? AND id = ?
                """,
                householdId,
                runId);
    }

    /** Each rule's latest run that has not been undone, for the list's Undo. */
    public Map<UUID, Run> latestRuns(UUID householdId) {
        Map<UUID, Run> found = new HashMap<>();
        jdbc.query(
                """
                SELECT DISTINCT ON (rule_id) id, rule_id, filed, created_at, undone_at
                  FROM rule_runs
                 WHERE household_id = ? AND undone_at IS NULL
                 ORDER BY rule_id, created_at DESC, id DESC
                """,
                row -> {
                    Run run = run(row);
                    found.put(run.ruleId(), run);
                },
                householdId);
        return found;
    }

    private static Run run(java.sql.ResultSet row) throws java.sql.SQLException {
        Timestamp undone = row.getTimestamp("undone_at");
        return new Run(
                row.getObject("id", UUID.class),
                row.getObject("rule_id", UUID.class),
                row.getInt("filed"),
                row.getTimestamp("created_at").toInstant(),
                undone == null ? null : undone.toInstant());
    }
}
