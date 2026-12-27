package com.budgetowl.bank.persistence;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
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
 * What the provider said and what has been done about it: the last account list, the rows already
 * processed, the rows that could not be read, and the ledger rows a relink may move.
 *
 * <p>Plain JDBC, for the conflict clauses and the batches. Every statement filters on the household
 * and every value is bound.
 */
@Repository
public class BankFeedStore {

    /** One account as the provider listed it. */
    public record ListedAccount(
            String accountHash,
            String bankName,
            String accountName,
            String lastFour,
            String currency,
            BigDecimal balance,
            Instant balanceAt) {

        @Override
        public String toString() {
            return "ListedAccount[redacted]";
        }
    }

    /** A processed row and the ledger row it became, if one is still there. */
    public record Seen(String transactionHash, UUID transactionId) {

        @Override
        public String toString() {
            return "Seen[redacted]";
        }
    }

    /** A synced row a relink could move, and whether it may be. */
    public record SyncedElsewhere(
            UUID transactionId,
            LocalDate date,
            String payee,
            BigDecimal amount,
            String currency,
            boolean transfer,
            boolean reconciled,
            boolean movable) {

        @Override
        public String toString() {
            return "SyncedElsewhere[redacted]";
        }
    }

    private final JdbcTemplate jdbc;

    public BankFeedStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------- the account list

    public void replaceAccounts(UUID householdId, UUID connectionId, List<ListedAccount> accounts) {
        jdbc.update(
                "DELETE FROM bank_provider_accounts WHERE household_id = ? AND connection_id = ?",
                householdId,
                connectionId);
        List<Object[]> rows = new ArrayList<>(accounts.size());
        for (int position = 0; position < accounts.size(); position++) {
            ListedAccount account = accounts.get(position);
            rows.add(
                    new Object[] {
                        householdId,
                        connectionId,
                        account.accountHash(),
                        account.bankName(),
                        account.accountName(),
                        account.lastFour(),
                        account.currency(),
                        account.balance(),
                        timestamp(account.balanceAt()),
                        position
                    });
        }
        jdbc.batchUpdate(
                """
                INSERT INTO bank_provider_accounts (household_id, connection_id, account_hash,
                    bank_name, account_name, last_four, currency, balance, balance_at, position)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                rows,
                new int[] {
                    Types.OTHER,
                    Types.OTHER,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.VARCHAR,
                    Types.NUMERIC,
                    Types.TIMESTAMP,
                    Types.INTEGER
                });
    }

    public List<ListedAccount> accounts(UUID householdId, UUID connectionId) {
        return jdbc.query(
                """
                SELECT account_hash, bank_name, account_name, last_four, currency, balance,
                       balance_at
                  FROM bank_provider_accounts
                 WHERE household_id = ? AND connection_id = ?
                 ORDER BY position
                """,
                (row, index) ->
                        new ListedAccount(
                                row.getString("account_hash"),
                                row.getString("bank_name"),
                                row.getString("account_name"),
                                row.getString("last_four"),
                                row.getString("currency"),
                                row.getBigDecimal("balance"),
                                instant(row.getTimestamp("balance_at"))),
                householdId,
                connectionId);
    }

    // ------------------------------------------------------------------------- seen rows

    /** Which of these provider rows were already written, adopted or answered (rule 21). */
    public Map<String, Seen> seen(
            UUID householdId, String accountHash, Collection<String> transactionHashes) {
        Map<String, Seen> found = new HashMap<>();
        jdbc.query(
                """
                SELECT provider_txn_hash, transaction_id
                  FROM bank_seen_transactions
                 WHERE household_id = ? AND provider_account_hash = ?
                   AND provider_txn_hash = ANY (?)
                """,
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setString(2, accountHash);
                    statement.setArray(3, textArray(statement.getConnection(), transactionHashes));
                },
                row -> {
                    String hash = row.getString("provider_txn_hash");
                    found.put(hash, new Seen(hash, row.getObject("transaction_id", UUID.class)));
                });
        return found;
    }

    /**
     * @param written true when the sync wrote the ledger row, so a relink may move it
     */
    public void remember(UUID householdId, String accountHash, List<Seen> rows, boolean written) {
        List<Object[]> values = new ArrayList<>(rows.size());
        for (Seen row : rows) {
            values.add(
                    new Object[] {
                        householdId,
                        accountHash,
                        row.transactionHash(),
                        row.transactionId(),
                        written
                    });
        }
        jdbc.batchUpdate(
                """
                INSERT INTO bank_seen_transactions (household_id, provider_account_hash,
                    provider_txn_hash, transaction_id, written)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                values,
                new int[] {Types.OTHER, Types.VARCHAR, Types.VARCHAR, Types.OTHER, Types.BOOLEAN});
    }

    /** Somebody answered about this row: what it became, and never ask again. */
    public void answered(UUID householdId, String accountHash, Seen row, boolean written) {
        jdbc.update(
                "INSERT INTO bank_seen_transactions (household_id, provider_account_hash,"
                        + " provider_txn_hash, transaction_id, written, answered)"
                        + " VALUES (?, ?, ?, ?, ?, true)"
                        + " ON CONFLICT (household_id, provider_account_hash, provider_txn_hash)"
                        + " DO UPDATE SET transaction_id = EXCLUDED.transaction_id,"
                        + " written = EXCLUDED.written, answered = true",
                householdId,
                accountHash,
                row.transactionHash(),
                row.transactionId(),
                written);
    }

    /** A synced row a newly recorded one may turn out to be. */
    public record Unasked(
            String transactionHash,
            UUID transactionId,
            String externalId,
            LocalDate date,
            BigDecimal amount,
            String payee,
            String note) {

        @Override
        public String toString() {
            return "Unasked[redacted]";
        }
    }

    /**
     * The rows this bank account's sync wrote into an account that nothing uses, nobody has been
     * asked about and no open question names.
     */
    public List<Unasked> unaskedRows(
            UUID householdId,
            String accountHash,
            UUID accountId,
            String currency,
            LocalDate from,
            LocalDate to) {
        return jdbc.query(
                "SELECT seen.provider_txn_hash, t.id, t.external_id, t.date, t.amount, t.note,"
                        + " p.name AS payee"
                        + " FROM bank_seen_transactions seen"
                        + " JOIN transactions t ON t.id = seen.transaction_id"
                        + " AND t.household_id = seen.household_id"
                        + " LEFT JOIN payees p ON p.id = t.payee_id"
                        + " AND p.household_id = t.household_id"
                        + " WHERE seen.household_id = ? AND seen.provider_account_hash = ?"
                        + " AND seen.written AND NOT seen.answered AND t.account_id = ?"
                        + " AND t.external_id LIKE 'sfin1:%' AND t.date >= ? AND t.date <= ?"
                        + " AND NOT EXISTS (SELECT 1 FROM bank_pending_matches q"
                        + " WHERE q.household_id = t.household_id"
                        + " AND q.written_transaction_id = t.id) AND "
                        + MOVABLE
                        + " ORDER BY t.date, t.id",
                (row, index) ->
                        new Unasked(
                                row.getString("provider_txn_hash"),
                                row.getObject("id", UUID.class),
                                row.getString("external_id"),
                                row.getObject("date", LocalDate.class),
                                row.getBigDecimal("amount"),
                                row.getString("payee"),
                                row.getString("note")),
                householdId,
                accountHash,
                accountId,
                from,
                to,
                currency);
    }

    /** Whether nothing uses a synced row, so that an answer may still remove it. */
    public boolean unused(UUID householdId, UUID transactionId, String currency) {
        return !jdbc.queryForList(
                        "SELECT t.id FROM transactions t WHERE t.household_id = ? AND t.id = ? AND "
                                + MOVABLE,
                        UUID.class,
                        householdId,
                        transactionId,
                        currency)
                .isEmpty();
    }

    /**
     * The lock a sync's write holds on the account (the strength Hibernate takes), so a row
     * recorded while a sync is writing waits and then sees what it wrote.
     */
    public void lockAccount(UUID householdId, UUID accountId) {
        jdbc.query(
                "SELECT id FROM accounts WHERE household_id = ? AND id = ? FOR NO KEY UPDATE",
                row -> {},
                householdId,
                accountId);
    }

    // ------------------------------------------------------------------ new rows (rule 33d)

    /**
     * Rows a sync wrote into one account after a member last looked: how many, the dates they were
     * filed under, and whether any is dated before a row that was already there, where a person
     * would not look for it.
     */
    public record NewRows(int count, LocalDate earliest, LocalDate latest, boolean buried) {

        @Override
        public String toString() {
            return "NewRows[" + count + "]";
        }
    }

    /**
     * A new row is one a sync wrote (rule 21's {@code written}) after {@code since}; a row adopted
     * by Same one was typed by a person, so it is never new. Accounts with none are absent.
     */
    public Map<UUID, NewRows> newRows(
            UUID householdId, Collection<UUID> accountIds, Instant since) {
        Map<UUID, NewRows> found = new HashMap<>();
        if (accountIds.isEmpty()) {
            return found;
        }
        jdbc.query(
                """
                SELECT account_id,
                       count(*) FILTER (WHERE fresh) AS rows,
                       min(date) FILTER (WHERE fresh) AS earliest,
                       max(date) FILTER (WHERE fresh) AS latest,
                       max(date) FILTER (WHERE NOT fresh) AS prior
                  FROM (SELECT t.account_id, t.date,
                               EXISTS (SELECT 1 FROM bank_seen_transactions s
                                        WHERE s.household_id = t.household_id
                                          AND s.transaction_id = t.id
                                          AND s.written AND s.created_at > ?) AS fresh
                          FROM transactions t
                         WHERE t.household_id = ? AND t.account_id = ANY (?)) t
                 GROUP BY account_id
                HAVING count(*) FILTER (WHERE fresh) > 0
                """,
                statement -> {
                    statement.setTimestamp(1, Timestamp.from(since));
                    statement.setObject(2, householdId);
                    statement.setArray(
                            3,
                            statement
                                    .getConnection()
                                    .createArrayOf("uuid", accountIds.toArray(UUID[]::new)));
                },
                row -> {
                    LocalDate earliest = row.getDate("earliest").toLocalDate();
                    java.sql.Date prior = row.getDate("prior");
                    found.put(
                            row.getObject("account_id", UUID.class),
                            new NewRows(
                                    row.getInt("rows"),
                                    earliest,
                                    row.getDate("latest").toLocalDate(),
                                    prior != null && earliest.isBefore(prior.toLocalDate())));
                });
        return found;
    }

    // --------------------------------------------------------------------- rejected rows

    public void reject(UUID householdId, UUID linkId, String transactionHash, String reason) {
        jdbc.update(
                """
                INSERT INTO bank_rejected_rows (household_id, link_id, provider_txn_hash, reason)
                VALUES (?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                householdId,
                linkId,
                transactionHash,
                reason);
    }

    public Map<UUID, Integer> rejectedByLink(UUID householdId) {
        Map<UUID, Integer> counts = new HashMap<>();
        jdbc.query(
                """
                SELECT link_id, count(*) AS rows FROM bank_rejected_rows
                 WHERE household_id = ? AND NOT dismissed
                 GROUP BY link_id
                """,
                row -> {
                    counts.put(row.getObject("link_id", UUID.class), row.getInt("rows"));
                },
                householdId);
        return counts;
    }

    public void dismissRejected(UUID householdId, UUID linkId) {
        jdbc.update(
                "UPDATE bank_rejected_rows SET dismissed = true"
                        + " WHERE household_id = ? AND link_id = ?",
                householdId,
                linkId);
    }

    // ------------------------------------------------------------- accounts opened from a bank

    public void rememberOpenedFromBank(UUID householdId, UUID accountId, Instant cutoff) {
        jdbc.update(
                "INSERT INTO bank_opened_accounts (household_id, account_id, cutoff_at)"
                        + " VALUES (?, ?, ?)",
                householdId,
                accountId,
                timestamp(cutoff));
    }

    /** The accounts opened with a bank balance, and the instant of that balance. */
    public Map<UUID, Instant> openedFromBank(UUID householdId) {
        Map<UUID, Instant> opened = new HashMap<>();
        jdbc.query(
                "SELECT account_id, cutoff_at FROM bank_opened_accounts WHERE household_id = ?",
                row -> {
                    opened.put(
                            row.getObject("account_id", UUID.class),
                            instant(row.getTimestamp("cutoff_at")));
                },
                householdId);
        return opened;
    }

    // ------------------------------------------------------------------------- the ledger

    /** The date of the newest transaction in the account, if it has one (rule 8). */
    public Optional<LocalDate> newestTransactionDate(UUID householdId, UUID accountId) {
        return Optional.ofNullable(
                jdbc.queryForObject(
                        "SELECT max(date) FROM transactions"
                                + " WHERE household_id = ? AND account_id = ?",
                        LocalDate.class,
                        householdId,
                        accountId));
    }

    /**
     * Whether a ledger row {@code t} may be moved: not a transfer leg, not reconciled, linked to no
     * plan item or holding, and in the currency of the account it would go to. Used both to report
     * and inside the update itself.
     */
    private static final String MOVABLE =
            """
            (t.transfer_group_id IS NULL
             AND t.status <> 'RECONCILED'
             AND EXISTS (SELECT 1 FROM accounts a
                  WHERE a.household_id = t.household_id AND a.id = t.account_id
                    AND a.currency = ?)
             AND NOT EXISTS (SELECT 1 FROM envelope_entries e
                  WHERE e.household_id = t.household_id AND e.transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM bill_occurrences b
                  WHERE b.household_id = t.household_id AND b.transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM debt_payments d
                  WHERE d.household_id = t.household_id
                    AND (d.transaction_id = t.id OR d.plan_link_transaction_id = t.id))
             AND NOT EXISTS (SELECT 1 FROM goal_contributions g
                  WHERE g.household_id = t.household_id AND g.transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM income_receipts r
                  WHERE r.household_id = t.household_id AND r.transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM metal_entries m
                  WHERE m.household_id = t.household_id AND m.transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM assets s
                  WHERE s.household_id = t.household_id AND s.sold_transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM card_item_payments p
                  WHERE p.household_id = t.household_id
                    AND (p.item_id = t.id OR p.payment_id = t.id))
             AND NOT EXISTS (SELECT 1 FROM card_cash_backs k
                  WHERE k.household_id = t.household_id AND k.transaction_id = t.id)
             AND NOT EXISTS (SELECT 1 FROM investment_moves v
                  WHERE v.household_id = t.household_id AND v.transaction_id = t.id))
            """;

    /** Rows this bank account's sync wrote that now sit in another account than the target. */
    public List<SyncedElsewhere> syncedElsewhere(
            UUID householdId, String accountHash, UUID targetAccountId, String targetCurrency) {
        return jdbc.query(
                "SELECT t.id, t.date, t.amount, t.status, t.transfer_group_id, p.name AS payee,"
                        + " own.currency, "
                        + MOVABLE
                        + """
                         AS movable
                          FROM bank_seen_transactions seen
                          JOIN transactions t
                            ON t.id = seen.transaction_id AND t.household_id = seen.household_id
                          JOIN accounts own
                            ON own.id = t.account_id AND own.household_id = t.household_id
                          LEFT JOIN payees p
                            ON p.id = t.payee_id AND p.household_id = t.household_id
                         WHERE seen.household_id = ? AND seen.provider_account_hash = ?
                           AND seen.written AND t.account_id <> ?
                         ORDER BY t.date, t.id
                        """,
                (row, index) ->
                        new SyncedElsewhere(
                                row.getObject("id", UUID.class),
                                row.getObject("date", LocalDate.class),
                                row.getString("payee"),
                                row.getBigDecimal("amount"),
                                row.getString("currency"),
                                row.getObject("transfer_group_id") != null,
                                "RECONCILED".equals(row.getString("status")),
                                row.getBoolean("movable")),
                targetCurrency,
                householdId,
                accountHash,
                targetAccountId);
    }

    /**
     * Moves one synced row, if it is still movable. Its identity stays, so nothing is fetched or
     * written twice. Runs in the caller's transaction: the row is locked first, which waits for
     * anything attaching to it, and the update then checks again.
     *
     * @return false when something holds the row now
     */
    public boolean move(
            UUID householdId, UUID transactionId, UUID targetAccountId, String targetCurrency) {
        jdbc.query(
                "SELECT id FROM transactions WHERE household_id = ? AND id = ? FOR UPDATE",
                row -> {},
                householdId,
                transactionId);
        return jdbc.update(
                        "UPDATE transactions t SET account_id = ?, version = t.version + 1,"
                                + " updated_at = now() WHERE t.household_id = ? AND t.id = ? AND "
                                + MOVABLE,
                        targetAccountId,
                        householdId,
                        transactionId,
                        targetCurrency)
                == 1;
    }

    private static Array textArray(java.sql.Connection connection, Collection<String> values)
            throws SQLException {
        return connection.createArrayOf("text", values.toArray(String[]::new));
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
