package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V84} (#96): splits and tags. The database is migrated
 * to {@code V83}, given a household shaped like the demo one — categorised and uncategorised
 * spending, money in, and a row in an envelope — and then upgraded by the application's own
 * start-up.
 *
 * <p>What the owner sees after upgrading: every transaction exactly as before, each one a single
 * line under the category it already had, no tags, and the same balances. Nothing is split until a
 * person splits it.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TransactionSplitsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID HOME = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID SHOP = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID UNFILED = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID PAY = UUID.fromString("00000000-0000-0000-0000-0000000000e3");
    private static final UUID FILED = UUID.fromString("00000000-0000-0000-0000-0000000000e4");
    private static final UUID ENVELOPE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "76");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Checking', 'CHECKING', 'USD', 1000.00)",
                    CHECKING,
                    DEMO);
            category(owner, GROCERIES, "Groceries");
            category(owner, HOME, "Home");
            transaction(owner, SHOP, "-84.1200", GROCERIES);
            transaction(owner, UNFILED, "-12.5000", null);
            transaction(owner, PAY, "2400.0000", null);
            transaction(owner, FILED, "-30.0000", HOME);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO envelopes (id, household_id, name, period, amount)"
                            + " VALUES (?, ?, 'Home', '2026-08-01'::date, 200.0000)",
                    ENVELOPE,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO envelope_entries (id, household_id, envelope_id, date, amount,"
                            + " transaction_id, source)"
                            + " VALUES (gen_random_uuid(), ?, ?, '2026-08-03'::date, 30.0000, ?,"
                            + " 'SYNCED')",
                    DEMO,
                    ENVELOPE,
                    FILED);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V76 database", e);
        }
    }

    private static void category(Connection owner, UUID id, String name) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO categories (id, household_id, name, kind) VALUES (?, ?, ?, 'EXPENSE')",
                id,
                DEMO,
                name);
    }

    private static void transaction(Connection owner, UUID id, String amount, UUID category)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, category_id)"
                        + " VALUES (?, ?, ?, '2026-08-03'::date, ?::numeric, ?)",
                id,
                DEMO,
                CHECKING,
                amount,
                category);
    }

    @Autowired private DataSource dataSource;
    @Autowired private PlatformTransactionManager transactionManager;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void every_existing_transaction_is_one_line_under_the_category_it_had() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM transaction_splits", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tags", Long.class)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transaction_category_lines l"
                                        + " JOIN transactions t ON t.id = l.transaction_id"
                                        + " WHERE l.amount = t.amount"
                                        + " AND l.category_id IS NOT DISTINCT FROM t.category_id",
                                Long.class))
                .isEqualTo(4);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transaction_category_lines", Long.class))
                .isEqualTo(4);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transaction_category_lines"
                                        + " WHERE household_id = ?",
                                BigDecimal.class,
                                DEMO))
                .isEqualByComparingTo("2273.3800");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '84'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void an_existing_row_can_be_split_afterwards_and_the_database_holds_the_lines_to_its_total() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        tx.executeWithoutResult(
                status -> {
                    jdbc.update("UPDATE transactions SET category_id = NULL WHERE id = ?", SHOP);
                    line(jdbc, 0, GROCERIES, "-60.0000");
                    line(jdbc, 1, HOME, "-24.1200");
                });

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transaction_category_lines"
                                        + " WHERE transaction_id = ?",
                                Long.class,
                                SHOP))
                .isEqualTo(2);
        assertThatThrownBy(
                        () ->
                                tx.executeWithoutResult(
                                        status ->
                                                jdbc.update(
                                                        "UPDATE transaction_splits"
                                                                + " SET amount = -20.0000"
                                                                + " WHERE transaction_id = ?"
                                                                + " AND position = 1",
                                                        SHOP)))
                .hasMessageContaining("is not a valid split");
        tx.executeWithoutResult(
                status -> {
                    jdbc.update("DELETE FROM transaction_splits WHERE transaction_id = ?", SHOP);
                    jdbc.update(
                            "UPDATE transactions SET category_id = ? WHERE id = ?",
                            GROCERIES,
                            SHOP);
                });
    }

    @Test
    void a_row_already_in_an_envelope_cannot_be_split() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                new TransactionTemplate(transactionManager)
                                        .executeWithoutResult(
                                                status -> {
                                                    jdbc.update(
                                                            "UPDATE transactions"
                                                                    + " SET category_id = NULL"
                                                                    + " WHERE id = ?",
                                                            FILED);
                                                    splitLine(jdbc, FILED, 0, "-10.0000");
                                                    splitLine(jdbc, FILED, 1, "-20.0000");
                                                }))
                .hasMessageContaining("is not a valid split");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT category_id FROM transactions WHERE id = ?",
                                UUID.class,
                                FILED))
                .isEqualTo(HOME);
    }

    private static void line(JdbcTemplate jdbc, int position, UUID category, String amount) {
        jdbc.update(
                "INSERT INTO transaction_splits (id, household_id, transaction_id, position,"
                        + " category_id, amount) VALUES (gen_random_uuid(), ?, ?, ?, ?,"
                        + " ?::numeric)",
                DEMO,
                SHOP,
                position,
                category,
                amount);
    }

    private static void splitLine(JdbcTemplate jdbc, UUID row, int position, String amount) {
        jdbc.update(
                "INSERT INTO transaction_splits (id, household_id, transaction_id, position,"
                        + " amount) VALUES (gen_random_uuid(), ?, ?, ?, ?::numeric)",
                DEMO,
                row,
                position,
                amount);
    }
}
