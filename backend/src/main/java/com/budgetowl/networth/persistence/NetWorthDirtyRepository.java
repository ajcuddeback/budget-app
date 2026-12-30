package com.budgetowl.networth.persistence;

import com.budgetowl.instance.domain.Metal;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Which households' net worth histories are stale, and from which day
 * (docs/features/net-worth-history.md).
 *
 * <p>Plain JDBC because the whole point is two conflict clauses with no JPQL form: <em>keep the
 * earliest day, and null wins</em>, and <em>move {@code marked_at} on every mark</em>. Every
 * statement is bound; nothing is concatenated. The table is the job's own bookkeeping and holds no
 * financial figure, so reading all of it is the job's business and takes no household — which is
 * the one place this repository differs from every financial one.
 */
@Repository
public class NetWorthDirtyRepository {

    /** The same upsert for every way of marking, so the two rules live in one place. */
    private static final String ON_CONFLICT =
            """
            ON CONFLICT (household_id) DO UPDATE SET
                from_day = CASE WHEN net_worth_dirty.from_day IS NULL
                                  OR EXCLUDED.from_day IS NULL THEN NULL
                                ELSE LEAST(net_worth_dirty.from_day, EXCLUDED.from_day) END,
                marked_at = GREATEST(clock_timestamp(),
                                     net_worth_dirty.marked_at + interval '1 microsecond')
            """;

    /**
     * @param fromDay null: rebuild everything
     * @param markedAt moves on every mark; the job clears the row only if it has not moved
     */
    public record Dirty(UUID householdId, LocalDate fromDay, Instant markedAt) {}

    private final JdbcTemplate jdbc;

    public NetWorthDirtyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Every stale household, the longest-waiting first. */
    public List<Dirty> findAll() {
        return jdbc.query(
                "SELECT household_id, from_day, marked_at FROM net_worth_dirty"
                        + " ORDER BY marked_at ASC, household_id ASC",
                (row, number) ->
                        new Dirty(
                                row.getObject("household_id", UUID.class),
                                row.getObject("from_day", LocalDate.class),
                                row.getTimestamp("marked_at").toInstant()));
    }

    /** Whether a debt of the household takes its schedule from this bill. */
    public boolean debtIsLinkedToBill(UUID householdId, UUID billId) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM debts WHERE household_id = ? AND bill_id = ?)",
                        Boolean.class,
                        householdId,
                        billId));
    }

    /**
     * When an account of the household was created and the day of its earliest transaction: what
     * its first known day in the histories is read from. Empty when it is not the household's.
     *
     * @param firstTransaction null when it has none
     */
    public record AccountStart(Instant createdAt, LocalDate firstTransaction) {}

    /** See {@link AccountStart}. */
    public Optional<AccountStart> accountStart(UUID householdId, UUID accountId) {
        return jdbc
                .query(
                        "SELECT a.created_at, (SELECT MIN(t.date) FROM transactions t"
                                + " WHERE t.household_id = a.household_id"
                                + " AND t.account_id = a.id) AS first_day"
                                + " FROM accounts a WHERE a.id = ? AND a.household_id = ?",
                        (row, number) ->
                                new AccountStart(
                                        row.getTimestamp("created_at").toInstant(),
                                        row.getObject("first_day", LocalDate.class)),
                        accountId,
                        householdId)
                .stream()
                .findFirst();
    }

    /** The earliest {@code fromDay} wins, and null (everything) beats any day. */
    public void mark(UUID householdId, LocalDate fromDay) {
        jdbc.update(
                "INSERT INTO net_worth_dirty (household_id, from_day, marked_at)"
                        + " VALUES (?, ?, clock_timestamp()) "
                        + ON_CONFLICT,
                statement -> {
                    statement.setObject(1, householdId);
                    statement.setObject(2, fromDay, Types.DATE);
                });
    }

    /** The nightly safety net: every household, rebuilt in full. */
    public int markAll() {
        return jdbc.update(
                "INSERT INTO net_worth_dirty (household_id, from_day, marked_at)"
                        + " SELECT id, NULL, clock_timestamp() FROM households "
                        + ON_CONFLICT);
    }

    /** Every household holding a live-priced asset in {@code metal}, from the price's day. */
    public int markHoldersOf(Metal metal, LocalDate fromDay) {
        return jdbc.update(
                "INSERT INTO net_worth_dirty (household_id, from_day, marked_at)"
                        + " SELECT holder.household_id, ?, clock_timestamp()"
                        + "   FROM (SELECT DISTINCT household_id FROM assets"
                        + "          WHERE metal = ? AND valuation = 'LIVE_PRICE') holder "
                        + ON_CONFLICT,
                statement -> {
                    statement.setObject(1, fromDay, Types.DATE);
                    statement.setString(2, metal.name());
                });
    }

    /**
     * Every household holding {@code symbol} in a USD investment valued from its holdings, from the
     * price's day (#99, ADR-0071): the feed's prices are read for those alone.
     */
    public int markHoldersOfSymbol(String symbol, LocalDate fromDay) {
        return jdbc.update(
                "INSERT INTO net_worth_dirty (household_id, from_day, marked_at)"
                        + " SELECT holder.household_id, ?, clock_timestamp()"
                        + "   FROM (SELECT DISTINCT p.household_id FROM investment_positions p"
                        + "           JOIN assets a ON a.id = p.asset_id"
                        + "                        AND a.household_id = p.household_id"
                        + "          WHERE p.symbol = ? AND a.valuation = 'HOLDINGS'"
                        + "            AND a.currency = 'USD') holder "
                        + ON_CONFLICT,
                statement -> {
                    statement.setObject(1, fromDay, Types.DATE);
                    statement.setString(2, symbol);
                });
    }

    /**
     * Clears the mark <b>only if it has not moved</b> since the job read it: a change that arrived
     * while the household was being rebuilt keeps its row, and is rebuilt next time.
     *
     * @return whether the row was cleared
     */
    public boolean clear(UUID householdId, Instant markedAt) {
        return jdbc.update(
                        "DELETE FROM net_worth_dirty WHERE household_id = ? AND marked_at = ?",
                        statement -> {
                            statement.setObject(1, householdId);
                            statement.setObject(
                                    2,
                                    java.time.OffsetDateTime.ofInstant(
                                            markedAt, java.time.ZoneOffset.UTC));
                        })
                == 1;
    }
}
