package com.budgetowl.rule.persistence;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.rule.domain.RecentMatches.Row;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What the Rules page reads beside the categorise rules (docs/features/rules.md): the recent rows,
 * the bills' statement names, the remembered bank-row answers and the counts.
 *
 * <p>Read-only plain JDBC, every statement bound and every one naming the household in each table
 * it joins (ADR-0017). Nothing from a request reaches SQL: these reads take no parameter but the
 * caller's household.
 */
@Repository
public class RuleOverviewLedger {

    private final JdbcTemplate jdbc;

    public RuleOverviewLedger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The newest rows with a payee from a date on: not a transfer leg and not a balance correction.
     */
    public List<Row> recentRows(UUID householdId, LocalDate from, int limit) {
        return jdbc.query(
                """
                SELECT t.date, t.amount, a.currency, t.account_id, p.name
                  FROM transactions t
                  JOIN accounts a ON a.household_id = t.household_id AND a.id = t.account_id
                  JOIN payees p ON p.household_id = t.household_id AND p.id = t.payee_id
                 WHERE t.household_id = ?
                   AND t.date >= ?
                   AND t.transfer_group_id IS NULL
                   AND t.balance_correction = false
                 ORDER BY t.date DESC, t.created_at DESC, t.id ASC
                 LIMIT ?
                """,
                (row, index) ->
                        new Row(
                                row.getObject("date", LocalDate.class),
                                row.getBigDecimal("amount"),
                                row.getString("currency"),
                                row.getObject("account_id", UUID.class),
                                row.getString("name")),
                householdId,
                from,
                limit);
    }

    /**
     * A statement name with what the page says about its bill.
     *
     * @param tolerance the bill's give or take, or null
     * @param debtName a debt this bill pays, or null
     */
    public record NameRow(
            UUID id,
            UUID billId,
            String billName,
            boolean billActive,
            BigDecimal expectedAmount,
            boolean amountVaries,
            BigDecimal tolerance,
            RuleMatchKind matchKind,
            String matchText,
            UUID accountId,
            String accountName,
            boolean remembered,
            String debtName) {

        @Override
        public String toString() {
            return "NameRow[id=" + id + "]";
        }
    }

    /**
     * Every statement name, by bill name and then text. Bounded by the household's cap on names
     * (1,000), so one list.
     */
    public List<NameRow> statementNames(UUID householdId) {
        return jdbc.query(
                """
                SELECT n.id, n.bill_id, b.name AS bill_name, b.active, b.expected_amount,
                       b.amount_varies, b.tolerance, n.match_kind, n.match_text, n.account_id,
                       a.name AS account_name, n.charge_rule_id IS NOT NULL AS remembered,
                       (SELECT d.name FROM debts d
                         WHERE d.household_id = n.household_id AND d.bill_id = b.id
                           AND d.archived = false
                         ORDER BY lower(d.name), d.id
                         LIMIT 1) AS debt_name
                  FROM bill_statement_names n
                  JOIN bills b ON b.household_id = n.household_id AND b.id = n.bill_id
                  LEFT JOIN accounts a ON a.household_id = n.household_id AND a.id = n.account_id
                 WHERE n.household_id = ?
                 ORDER BY lower(b.name), b.id, lower(n.match_text), n.id
                """,
                (row, index) ->
                        new NameRow(
                                row.getObject("id", UUID.class),
                                row.getObject("bill_id", UUID.class),
                                row.getString("bill_name"),
                                row.getBoolean("active"),
                                row.getBigDecimal("expected_amount"),
                                row.getBoolean("amount_varies"),
                                row.getBigDecimal("tolerance"),
                                RuleMatchKind.valueOf(row.getString("match_kind")),
                                row.getString("match_text"),
                                row.getObject("account_id", UUID.class),
                                row.getString("account_name"),
                                row.getBoolean("remembered"),
                                row.getString("debt_name")),
                householdId);
    }

    /** A remembered answer about one bank row, with the row as the page shows it. */
    public record AnswerRow(
            UUID transactionId,
            String answer,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            String accountName) {

        @Override
        public String toString() {
            return "AnswerRow[" + transactionId + "]";
        }
    }

    /** The remembered answers, newest row first, at most {@code limit}. */
    public List<AnswerRow> bankAnswers(UUID householdId, int limit) {
        return jdbc.query(
                """
                SELECT r.transaction_id, r.answer, t.date, t.amount, a.currency,
                       p.name AS payee_name, a.name AS account_name
                  FROM bank_row_answers r
                  JOIN transactions t ON t.household_id = r.household_id AND t.id = r.transaction_id
                  JOIN accounts a ON a.household_id = t.household_id AND a.id = t.account_id
                  LEFT JOIN payees p ON p.household_id = t.household_id AND p.id = t.payee_id
                 WHERE r.household_id = ?
                 ORDER BY t.date DESC, r.created_at DESC, r.id ASC
                 LIMIT ?
                """,
                (row, index) ->
                        new AnswerRow(
                                row.getObject("transaction_id", UUID.class),
                                row.getString("answer"),
                                row.getObject("date", LocalDate.class),
                                row.getBigDecimal("amount"),
                                row.getString("currency"),
                                row.getString("payee_name"),
                                row.getString("account_name")),
                householdId,
                limit);
    }

    /** How many rules of every kind, and whether a bank is connected, in one statement. */
    public record Counts(
            int categorise, int statementNames, int bankAnswers, boolean bankConnected) {

        public int total() {
            return categorise + statementNames + bankAnswers;
        }
    }

    public Counts counts(UUID householdId) {
        return jdbc.queryForObject(
                """
                SELECT (SELECT count(*) FROM payee_rules WHERE household_id = ?) AS categorise,
                       (SELECT count(*) FROM bill_statement_names WHERE household_id = ?)
                           AS statement_names,
                       (SELECT count(*) FROM bank_row_answers WHERE household_id = ?)
                           AS bank_answers,
                       EXISTS (SELECT 1 FROM bank_connections WHERE household_id = ?)
                           AS bank_connected
                """,
                (row, index) ->
                        new Counts(
                                row.getInt("categorise"),
                                row.getInt("statement_names"),
                                row.getInt("bank_answers"),
                                row.getBoolean("bank_connected")),
                householdId,
                householdId,
                householdId,
                householdId);
    }
}
