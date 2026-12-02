package com.budgetowl.networth.persistence;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The cached daily net worth of a household (docs/features/net-worth-history.md, ADR-0055).
 *
 * <p><b>Every method takes the {@code householdId}</b> and puts it in the {@code WHERE} of every
 * statement, so rebuilding one household can neither read nor write another's rows. Plain JDBC
 * because the rows are written and read in bulk, and there is no entity to hand a caller: these
 * records are what leaves, and none of them is a response body.
 *
 * <p>Amounts are never logged.
 */
@Repository
public class NetWorthPointRepository {

    /** One cached day. */
    public record StoredPoint(
            LocalDate day,
            BigDecimal netWorth,
            BigDecimal assets,
            BigDecimal accounts,
            BigDecimal debts) {}

    /** One row of a day's breakdown: {@code part} is ASSET, ACCOUNT or DEBT. */
    public record PartRow(String part, String type, BigDecimal amount) {}

    /** A day to be cached, with its breakdown. */
    public record NewPoint(
            LocalDate day,
            BigDecimal netWorth,
            BigDecimal assets,
            BigDecimal accounts,
            BigDecimal debts,
            List<PartRow> parts) {

        public NewPoint {
            parts = List.copyOf(parts);
        }
    }

    private final JdbcTemplate jdbc;

    public NetWorthPointRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Every cached day from {@code from} to {@code to}, oldest first. */
    public List<StoredPoint> findBetween(UUID householdId, LocalDate from, LocalDate to) {
        return jdbc.query(
                "SELECT day, net_worth, assets, accounts, debts FROM net_worth_points"
                        + " WHERE household_id = ? AND day >= ? AND day <= ? ORDER BY day ASC",
                (row, number) -> stored(row),
                householdId,
                Date.valueOf(from),
                Date.valueOf(to));
    }

    /** The last cached day of each month within the range, oldest first. */
    public List<StoredPoint> findMonthEnds(UUID householdId, LocalDate from, LocalDate to) {
        return jdbc.query(
                "SELECT DISTINCT ON (date_trunc('month', day))"
                        + " day, net_worth, assets, accounts, debts FROM net_worth_points"
                        + " WHERE household_id = ? AND day >= ? AND day <= ?"
                        + " ORDER BY date_trunc('month', day) ASC, day DESC",
                (row, number) -> stored(row),
                householdId,
                Date.valueOf(from),
                Date.valueOf(to));
    }

    /** Where history starts, as the last rebuild found it. */
    public record StoredStart(LocalDate startsOn, String part, UUID itemId) {}

    /** The household's start as last written; empty before its first rebuild. */
    public Optional<StoredStart> findStart(UUID householdId) {
        List<StoredStart> found =
                jdbc.query(
                        "SELECT starts_on, part, item_id FROM net_worth_starts"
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
                "INSERT INTO net_worth_starts (household_id, starts_on, part, item_id)"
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

    /** The earliest cached day, if any. */
    public Optional<LocalDate> earliestDay(UUID householdId) {
        List<LocalDate> found =
                jdbc.query(
                        "SELECT min(day) AS day FROM net_worth_points WHERE household_id = ?",
                        (row, number) -> row.getObject("day", LocalDate.class),
                        householdId);
        return found.isEmpty() || found.getFirst() == null
                ? Optional.empty()
                : Optional.of(found.getFirst());
    }

    /** Removes every cached day before {@code day}: before history starts, nothing is shown. */
    public int deleteBefore(UUID householdId, LocalDate day) {
        return jdbc.update(
                "DELETE FROM net_worth_points WHERE household_id = ? AND day < ?",
                householdId,
                Date.valueOf(day));
    }

    /** Removes every cached day from {@code day} on, ready to be written again. */
    public int deleteFrom(UUID householdId, LocalDate day) {
        return jdbc.update(
                "DELETE FROM net_worth_points WHERE household_id = ? AND day >= ?",
                householdId,
                Date.valueOf(day));
    }

    /** Removes the household's whole cache. */
    public int deleteAll(UUID householdId) {
        return jdbc.update("DELETE FROM net_worth_points WHERE household_id = ?", householdId);
    }

    /** The parts of one cached day, for the response's last point. */
    public List<PartRow> findParts(UUID householdId, LocalDate day) {
        return jdbc.query(
                "SELECT part, type, amount FROM net_worth_point_parts"
                        + " WHERE household_id = ? AND day = ? ORDER BY part ASC, type ASC",
                (row, number) ->
                        new PartRow(
                                row.getString("part"),
                                row.getString("type"),
                                row.getBigDecimal("amount")),
                householdId,
                Date.valueOf(day));
    }

    /** Writes the days, with their parts, for one household. */
    public void insertAll(UUID householdId, List<NewPoint> points) {
        if (points.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(
                "INSERT INTO net_worth_points"
                        + " (household_id, day, net_worth, assets, accounts, debts)"
                        + " VALUES (?, ?, ?, ?, ?, ?)",
                points,
                500,
                (statement, point) -> {
                    statement.setObject(1, householdId);
                    statement.setDate(2, Date.valueOf(point.day()));
                    statement.setBigDecimal(3, point.netWorth());
                    statement.setBigDecimal(4, point.assets());
                    statement.setBigDecimal(5, point.accounts());
                    statement.setBigDecimal(6, point.debts());
                });
        List<Object[]> parts = new ArrayList<>();
        for (NewPoint point : points) {
            for (PartRow part : point.parts()) {
                parts.add(
                        new Object[] {
                            householdId,
                            Date.valueOf(point.day()),
                            part.part(),
                            part.type(),
                            part.amount()
                        });
            }
        }
        if (!parts.isEmpty()) {
            jdbc.batchUpdate(
                    "INSERT INTO net_worth_point_parts"
                            + " (household_id, day, part, type, amount) VALUES (?, ?, ?, ?, ?)",
                    parts);
        }
    }

    private static StoredPoint stored(java.sql.ResultSet row) throws java.sql.SQLException {
        return new StoredPoint(
                row.getObject("day", LocalDate.class),
                row.getBigDecimal("net_worth"),
                row.getBigDecimal("assets"),
                row.getBigDecimal("accounts"),
                row.getBigDecimal("debts"));
    }
}
