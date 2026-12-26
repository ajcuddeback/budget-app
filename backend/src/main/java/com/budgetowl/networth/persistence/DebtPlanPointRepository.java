package com.budgetowl.networth.persistence;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The cached daily total of the payoff plan, per currency (docs/features/debt-plan.md, "Actual
 * progress and the Today line", #73, ADR-0055), where it starts, and what was paid each month.
 *
 * <p><b>Every method takes the {@code householdId}</b> and puts it in the {@code WHERE} of every
 * statement, so rebuilding one household can neither read nor write another's rows. Plain JDBC for
 * the reason {@link NetWorthPointRepository} is. Amounts are never logged.
 */
@Repository
public class DebtPlanPointRepository {

    /** One cached day in one currency. */
    public record StoredPoint(LocalDate day, BigDecimal balance) {}

    /** A day to be cached. */
    public record NewPoint(LocalDate day, String currency, BigDecimal balance) {}

    /** Where the plan's history starts: {@code part} is PLAN or DEBT, {@code itemId} the debt. */
    public record StoredStart(LocalDate startsOn, String part, UUID itemId) {}

    /** What was paid toward the plan's debts in one calendar month. */
    public record MonthPaid(YearMonth month, BigDecimal paid) {}

    private final JdbcTemplate jdbc;

    public DebtPlanPointRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Every cached day in {@code currency} from {@code from} to {@code to}, oldest first. */
    public List<StoredPoint> findBetween(
            UUID householdId, String currency, LocalDate from, LocalDate to) {
        return jdbc.query(
                "SELECT day, balance FROM debt_plan_points"
                        + " WHERE household_id = ? AND currency = ? AND day >= ? AND day <= ?"
                        + " ORDER BY day ASC",
                (row, number) ->
                        new StoredPoint(
                                row.getObject("day", LocalDate.class),
                                row.getBigDecimal("balance")),
                householdId,
                currency,
                Date.valueOf(from),
                Date.valueOf(to));
    }

    /**
     * The last day of each month within the range, oldest first, and {@code first} itself: the day
     * history starts is shown even when it is not a month end.
     */
    public List<StoredPoint> findMonthEnds(
            UUID householdId, String currency, LocalDate first, LocalDate from, LocalDate to) {
        return jdbc.query(
                "SELECT day, balance FROM debt_plan_points"
                        + " WHERE household_id = ? AND currency = ? AND day >= ? AND day <= ?"
                        + " AND (day = (date_trunc('month', day::timestamp) + interval '1 month'"
                        + "                - interval '1 day')::date OR day = ?)"
                        + " ORDER BY day ASC",
                (row, number) ->
                        new StoredPoint(
                                row.getObject("day", LocalDate.class),
                                row.getBigDecimal("balance")),
                householdId,
                currency,
                Date.valueOf(from),
                Date.valueOf(to),
                Date.valueOf(first));
    }

    /** The household's start as last written; empty before its first rebuild. */
    public Optional<StoredStart> findStart(UUID householdId) {
        List<StoredStart> found =
                jdbc.query(
                        "SELECT starts_on, part, item_id FROM debt_plan_starts"
                                + " WHERE household_id = ?",
                        (row, number) ->
                                new StoredStart(
                                        row.getObject("starts_on", LocalDate.class),
                                        row.getString("part"),
                                        row.getObject("item_id", UUID.class)),
                        householdId);
        return found.stream().findFirst();
    }

    /** Replaces the household's start. */
    public void saveStart(UUID householdId, LocalDate startsOn, String part, UUID itemId) {
        jdbc.update(
                "INSERT INTO debt_plan_starts (household_id, starts_on, part, item_id)"
                        + " VALUES (?, ?, ?, ?)"
                        + " ON CONFLICT (household_id) DO UPDATE SET starts_on = EXCLUDED.starts_on,"
                        + " part = EXCLUDED.part, item_id = EXCLUDED.item_id,"
                        + " computed_at = now()",
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setObject(2, startsOn, java.sql.Types.DATE);
                    statement.setString(3, part);
                    statement.setObject(4, itemId);
                });
    }

    /** The earliest cached day, in any currency, if any. */
    public Optional<LocalDate> earliestDay(UUID householdId) {
        List<LocalDate> found =
                jdbc.query(
                        "SELECT min(day) AS day FROM debt_plan_points WHERE household_id = ?",
                        (row, number) -> row.getObject("day", LocalDate.class),
                        householdId);
        return found.isEmpty() || found.getFirst() == null
                ? Optional.empty()
                : Optional.of(found.getFirst());
    }

    /** Removes every cached day before {@code day}: before history starts, nothing is shown. */
    public int deleteBefore(UUID householdId, LocalDate day) {
        return jdbc.update(
                "DELETE FROM debt_plan_points WHERE household_id = ? AND day < ?",
                householdId,
                Date.valueOf(day));
    }

    /** Removes every cached day from {@code day} on, ready to be written again. */
    public int deleteFrom(UUID householdId, LocalDate day) {
        return jdbc.update(
                "DELETE FROM debt_plan_points WHERE household_id = ? AND day >= ?",
                householdId,
                Date.valueOf(day));
    }

    /** Removes the household's whole cache. */
    public int deleteAll(UUID householdId) {
        return jdbc.update("DELETE FROM debt_plan_points WHERE household_id = ?", householdId);
    }

    /** Writes the days for one household. */
    public void insertAll(UUID householdId, List<NewPoint> points) {
        if (points.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(
                "INSERT INTO debt_plan_points (household_id, day, currency, balance)"
                        + " VALUES (?, ?, ?, ?)",
                points,
                500,
                (statement, point) -> {
                    statement.setObject(1, householdId);
                    statement.setDate(2, Date.valueOf(point.day()));
                    statement.setString(3, point.currency());
                    statement.setBigDecimal(4, point.balance());
                });
    }

    /**
     * What was paid toward the household's unarchived debts in {@code currency}, per calendar month
     * from {@code from} to {@code to}, oldest first, months with no payment left out. A statement
     * correction is not a payment and is not counted. Joined to the debt by id <em>and</em>
     * household, and both are in the {@code WHERE}.
     *
     * <p><b>A card in the plan is paid by what transfers into it</b> (#176, G10): it never gets a
     * debt payment, so its months add the transfer legs arriving on its account, the plan's own
     * rule for "paid this month" ({@code TransactionRepository#cardLedgers}).
     */
    public List<MonthPaid> paidByMonth(
            UUID householdId, String currency, LocalDate from, LocalDate to) {
        List<MonthPaid> found = new ArrayList<>();
        jdbc.query(
                "SELECT month, sum(paid) AS paid FROM ("
                        + " SELECT date_trunc('month', p.paid_date)::date AS month, p.amount AS paid"
                        + " FROM debt_payments p"
                        + " JOIN debts d ON d.id = p.debt_id AND d.household_id = p.household_id"
                        + " WHERE p.household_id = ? AND d.household_id = ?"
                        + " AND d.archived = false AND d.currency = ?"
                        + " AND p.provenance <> 'STATEMENT_CORRECTION'"
                        + " AND p.paid_date >= ? AND p.paid_date <= ?"
                        + " UNION ALL"
                        + " SELECT date_trunc('month', t.date)::date AS month, t.amount AS paid"
                        + " FROM transactions t"
                        + " JOIN debts d ON d.account_id = t.account_id"
                        + " AND d.household_id = t.household_id"
                        + " WHERE t.household_id = ? AND d.household_id = ?"
                        + " AND d.archived = false AND d.currency = ?"
                        + " AND d.balance_from_account = true"
                        + " AND t.amount > 0 AND t.transfer_group_id IS NOT NULL"
                        + " AND t.date >= ? AND t.date <= ?"
                        + ") paid GROUP BY 1 ORDER BY 1 ASC",
                (row) -> {
                    found.add(
                            new MonthPaid(
                                    YearMonth.from(row.getObject("month", LocalDate.class)),
                                    row.getBigDecimal("paid")));
                },
                householdId,
                householdId,
                currency,
                Date.valueOf(from),
                Date.valueOf(to),
                householdId,
                householdId,
                currency,
                Date.valueOf(from),
                Date.valueOf(to));
        return List.copyOf(found);
    }

    /**
     * Of what {@link #paidByMonth} counts, how much was the part of a payment that fulfils a
     * planned extra (ADR-0057), per calendar month; months with none left out. The same household,
     * debt, currency and date predicates, so it is always a part of that month's total.
     */
    public List<MonthPaid> plannedExtraByMonth(
            UUID householdId, String currency, LocalDate from, LocalDate to) {
        List<MonthPaid> found = new ArrayList<>();
        jdbc.query(
                "SELECT month, sum(paid) AS paid FROM ("
                        + " SELECT date_trunc('month', p.paid_date)::date AS month,"
                        + " p.planned_extra_part AS paid"
                        + " FROM debt_payments p"
                        + " JOIN debts d ON d.id = p.debt_id AND d.household_id = p.household_id"
                        + " WHERE p.household_id = ? AND d.household_id = ?"
                        + " AND d.archived = false AND d.currency = ?"
                        + " AND p.provenance <> 'STATEMENT_CORRECTION'"
                        + " AND p.planned_extra_part IS NOT NULL"
                        + " AND p.paid_date >= ? AND p.paid_date <= ?"
                        + " UNION ALL"
                        // A card in the plan's payment counted toward the planned extra (#172):
                        // the part on its leg, in the leg's month (#176, G10).
                        + " SELECT date_trunc('month', t.date)::date AS month, x.part AS paid"
                        + " FROM card_payment_extras x"
                        + " JOIN transactions t ON t.id = x.transaction_id"
                        + " AND t.household_id = x.household_id"
                        + " JOIN debts d ON d.id = x.debt_id AND d.household_id = x.household_id"
                        + " WHERE x.household_id = ? AND d.household_id = ?"
                        + " AND d.archived = false AND d.currency = ?"
                        + " AND d.balance_from_account = true AND x.part IS NOT NULL"
                        + " AND t.date >= ? AND t.date <= ?"
                        + ") parts GROUP BY 1 ORDER BY 1 ASC",
                (row) -> {
                    found.add(
                            new MonthPaid(
                                    YearMonth.from(row.getObject("month", LocalDate.class)),
                                    row.getBigDecimal("paid")));
                },
                householdId,
                householdId,
                currency,
                Date.valueOf(from),
                Date.valueOf(to),
                householdId,
                householdId,
                currency,
                Date.valueOf(from),
                Date.valueOf(to));
        return List.copyOf(found);
    }
}
