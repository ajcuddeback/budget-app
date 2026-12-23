package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V68} (bank connections): new empty tables and nothing else.
 * No balance or row changes until an owner connects, and no connections key is needed to start.
 *
 * <p>The database is migrated to {@code V67} and given demo-shaped data (a Checking account, the
 * Travel Card and an imported statement row, as {@code tools/ui/fixtures/demo-data.ts}); {@code
 * V68} is applied by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankConnectionsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "67");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                            + " 'USD', 1000.00)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-09', -41.20)",
                    DEMO,
                    CHECKING);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " status, external_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-03', -3.50, 'CLEARED', ?)",
                    DEMO,
                    CHECKING,
                    "ofx1:" + "1".repeat(64));
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V67 database", e);
        }
    }

    @Autowired private DataSource dataSource;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_new_tables_are_empty_and_every_balance_is_as_it_was() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        for (String table :
                new String[] {
                    "bank_connections",
                    "bank_account_links",
                    "bank_pending_matches",
                    "bank_seen_transactions",
                    "bank_connection_events",
                    "connection_acknowledgements",
                    "bank_opened_accounts"
                }) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class))
                    .as(table)
                    .isZero();
        }
        // 1000.00 - 41.20 - 3.50 = 955.30
        assertThat(
                        jdbc.queryForObject(
                                "SELECT a.opening_balance + sum(t.amount) FROM accounts a"
                                        + " JOIN transactions t ON t.account_id = a.id"
                                        + " WHERE a.id = ? GROUP BY a.opening_balance",
                                java.math.BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("955.30");
    }

    @Test
    void existing_rows_get_no_unpaired_payee_or_category_and_new_columns_default_off() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE unpaired_payee_id IS NOT"
                                        + " NULL OR unpaired_category_id IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(columnDefault(jdbc, "bank_account_links", "created_account")).isEqualTo("false");
        assertThat(columnDefault(jdbc, "bank_seen_transactions", "answered")).isEqualTo("false");
        assertThat(columnDefault(jdbc, "bank_pending_matches", "written_transaction_id")).isNull();
        assertThat(columnDefault(jdbc, "bank_pending_matches", "recorded_transaction_id")).isNull();
    }

    private static String columnDefault(JdbcTemplate jdbc, String table, String column) {
        return jdbc.queryForObject(
                "SELECT column_default FROM information_schema.columns"
                        + " WHERE table_name = ? AND column_name = ?",
                String.class,
                table,
                column);
    }
}
