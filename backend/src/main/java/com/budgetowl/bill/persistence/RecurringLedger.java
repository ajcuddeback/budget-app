package com.budgetowl.bill.persistence;

import com.budgetowl.investmove.persistence.MovedRows;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What "Looks like a bill" reads (#98, docs/features/bills-and-income.md): a household's recent
 * outflows by payee and account, and what already covers a payee. Plain JDBC, every statement bound
 * and naming the household. It only selects, except for the "Not a bill" answers.
 */
@Repository
public class RecurringLedger {

    private final JdbcTemplate jdbc;

    public RecurringLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One outflow, as a size. */
    public record Outflow(
            UUID payeeId, UUID accountId, LocalDate date, BigDecimal size, UUID categoryId) {

        @Override
        public String toString() {
            return "Outflow[date=" + date + "]";
        }
    }

    /**
     * Outflows with a payee, in accounts of the household's own currency (a bill's), from {@code
     * since} to {@code until}: not transfer legs, not balance corrections. Newest first, at most
     * {@code limit}.
     */
    public List<Outflow> outflows(
            UUID householdId, String currency, LocalDate since, LocalDate until, int limit) {
        return jdbc.query(
                """
                SELECT t.payee_id, t.account_id, t.date, -t.amount AS size, t.category_id
                  FROM transactions t
                  JOIN accounts a ON a.id = t.account_id AND a.household_id = t.household_id
                 WHERE t.household_id = ?
                   AND a.currency = ?
                   AND t.amount < 0
                   AND t.payee_id IS NOT NULL
                   AND t.transfer_group_id IS NULL
                   AND NOT t.balance_correction
                   AND t.date >= ? AND t.date <= ?
                   AND"""
                        + MovedRows.NOT_MOVED_SQL
                        + """
                 ORDER BY t.date DESC, t.id DESC
                 LIMIT ?
                """,
                (row, index) ->
                        new Outflow(
                                row.getObject("payee_id", UUID.class),
                                row.getObject("account_id", UUID.class),
                                row.getObject("date", LocalDate.class),
                                row.getBigDecimal("size"),
                                row.getObject("category_id", UUID.class)),
                householdId,
                currency,
                since,
                until,
                limit);
    }

    /** A payee and account together. */
    public record PayeeAccount(UUID payeeId, UUID accountId) {}

    /**
     * Pairs a bill already covers: a charge rule maps them, or one of their charges since {@code
     * since} is attached to a bill occurrence.
     */
    public Set<PayeeAccount> covered(UUID householdId, LocalDate since) {
        Set<PayeeAccount> found = new HashSet<>();
        jdbc.query(
                """
                SELECT payee_id, account_id FROM charge_rules WHERE household_id = ?
                UNION
                SELECT t.payee_id, t.account_id
                  FROM bill_occurrences o
                  JOIN transactions t
                    ON t.id = o.transaction_id AND t.household_id = o.household_id
                 WHERE o.household_id = ? AND t.payee_id IS NOT NULL AND t.date >= ?
                """,
                row -> {
                    found.add(
                            new PayeeAccount(
                                    row.getObject("payee_id", UUID.class),
                                    row.getObject("account_id", UUID.class)));
                },
                householdId,
                householdId,
                since);
        return found;
    }

    /** Active bills' names, lower-cased: a payee named like one is already a bill. */
    public Set<String> billNames(UUID householdId) {
        return new HashSet<>(
                jdbc.queryForList(
                        "SELECT lower(name) FROM bills WHERE household_id = ? AND active",
                        String.class,
                        householdId));
    }

    public Set<UUID> dismissed(UUID householdId) {
        return new HashSet<>(
                jdbc.queryForList(
                        "SELECT payee_id FROM recurring_dismissals WHERE household_id = ?",
                        UUID.class,
                        householdId));
    }

    public Map<UUID, String> payeeNames(UUID householdId, Set<UUID> ids) {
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

    /** Whether the payee is this household's. */
    public boolean payeeExists(UUID householdId, UUID payeeId) {
        Boolean found =
                jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM payees WHERE household_id = ? AND id = ?)",
                        Boolean.class,
                        householdId,
                        payeeId);
        return Boolean.TRUE.equals(found);
    }

    /** "Not a bill": once per payee; a second answer changes nothing. */
    public void dismiss(UUID householdId, UUID payeeId, UUID actorId) {
        jdbc.update(
                """
                INSERT INTO recurring_dismissals (id, household_id, payee_id, created_by)
                VALUES (gen_random_uuid(), ?, ?, ?)
                ON CONFLICT (household_id, payee_id) DO NOTHING
                """,
                householdId,
                payeeId,
                actorId);
    }

    /** Takes "Not a bill" back. */
    public void undismiss(UUID householdId, UUID payeeId) {
        jdbc.update(
                "DELETE FROM recurring_dismissals WHERE household_id = ? AND payee_id = ?",
                householdId,
                payeeId);
    }
}
