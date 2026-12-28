package com.budgetowl.bank.persistence;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Each link's current pending rows at the bank (rule 18d, ADR-0087): kept outside the ledger, so
 * nothing that adds up a balance, a budget, a bill or a debt can read them by accident.
 *
 * <p>Plain JDBC. Every statement filters on the household and every value is bound.
 */
@Repository
public class BankPendingStore {

    /** One pending row as stored. Amount and text are the household's: never logged. */
    public record Row(
            String transactionHash,
            LocalDate date,
            BigDecimal amount,
            String payee,
            String description) {

        @Override
        public String toString() {
            return "Row[redacted]";
        }
    }

    /** A link's pending rows, counted and summed. */
    public record Summary(int count, BigDecimal total) {

        public static final Summary NONE = new Summary(0, BigDecimal.ZERO);

        @Override
        public String toString() {
            return "Summary[" + count + "]";
        }
    }

    /** A pending row with the account it is pending in. */
    public record Listed(
            UUID id,
            UUID accountId,
            LocalDate date,
            BigDecimal amount,
            String payee,
            String description) {

        @Override
        public String toString() {
            return "Listed[" + id + "]";
        }
    }

    private final JdbcTemplate jdbc;

    public BankPendingStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The link's set becomes exactly {@code rows}: what is gone has posted or was dropped. */
    public void replace(UUID householdId, UUID linkId, List<Row> rows) {
        clear(householdId, linkId);
        List<Object[]> values = new ArrayList<>(rows.size());
        for (Row row : rows) {
            values.add(
                    new Object[] {
                        UUID.randomUUID(),
                        householdId,
                        linkId,
                        row.transactionHash(),
                        Date.valueOf(row.date()),
                        row.amount(),
                        row.payee(),
                        row.description()
                    });
        }
        jdbc.batchUpdate(
                """
                INSERT INTO bank_pending_rows (id, household_id, link_id, provider_txn_hash, date,
                    amount, payee, description)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                values,
                new int[] {
                    Types.OTHER,
                    Types.OTHER,
                    Types.OTHER,
                    Types.VARCHAR,
                    Types.DATE,
                    Types.NUMERIC,
                    Types.VARCHAR,
                    Types.VARCHAR
                });
    }

    public void clear(UUID householdId, UUID linkId) {
        jdbc.update(
                "DELETE FROM bank_pending_rows WHERE household_id = ? AND link_id = ?",
                householdId,
                linkId);
    }

    /** Count and total per link, for the links named; a link with none is absent. */
    public Map<UUID, Summary> summaries(UUID householdId, Collection<UUID> linkIds) {
        Map<UUID, Summary> found = new HashMap<>();
        if (linkIds.isEmpty()) {
            return found;
        }
        jdbc.query(
                """
                SELECT link_id, count(*) AS rows, sum(amount) AS total
                  FROM bank_pending_rows
                 WHERE household_id = ? AND link_id = ANY (?)
                 GROUP BY link_id
                """,
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setArray(
                            2,
                            statement
                                    .getConnection()
                                    .createArrayOf("uuid", linkIds.toArray(UUID[]::new)));
                },
                row -> {
                    found.put(
                            row.getObject("link_id", UUID.class),
                            new Summary(row.getInt("rows"), row.getBigDecimal("total")));
                });
        return found;
    }

    /**
     * The household's pending rows in linked accounts, newest first, at most {@code limit}: one
     * account's when {@code accountId} is given. The link is joined on the household too, so a row
     * can only ever be listed under its own household's account.
     */
    public List<Listed> list(UUID householdId, UUID accountId, int limit) {
        return jdbc.query(
                """
                SELECT p.id, l.account_id, p.date, p.amount, p.payee, p.description
                  FROM bank_pending_rows p
                  JOIN bank_account_links l ON l.id = p.link_id AND l.household_id = p.household_id
                 WHERE p.household_id = ? AND (?::uuid IS NULL OR l.account_id = ?::uuid)
                 ORDER BY p.date DESC, p.amount, p.id
                 LIMIT ?
                """,
                (row, index) ->
                        new Listed(
                                row.getObject("id", UUID.class),
                                row.getObject("account_id", UUID.class),
                                row.getDate("date").toLocalDate(),
                                row.getBigDecimal("amount"),
                                row.getString("payee"),
                                row.getString("description")),
                householdId,
                accountId,
                accountId,
                limit);
    }

    /** How many {@link #list} would return with no limit. */
    public int count(UUID householdId, UUID accountId) {
        Integer count =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM bank_pending_rows p
                          JOIN bank_account_links l
                            ON l.id = p.link_id AND l.household_id = p.household_id
                         WHERE p.household_id = ? AND (?::uuid IS NULL OR l.account_id = ?::uuid)
                        """,
                        Integer.class,
                        householdId,
                        accountId,
                        accountId);
        return count == null ? 0 : count;
    }

    /**
     * The household's links into one account: at most one (rule 7), as a list for the summaries.
     */
    public List<UUID> linkIdsOf(UUID householdId, UUID accountId) {
        return jdbc.queryForList(
                "SELECT id FROM bank_account_links WHERE household_id = ? AND account_id = ?",
                UUID.class,
                householdId,
                accountId);
    }
}
