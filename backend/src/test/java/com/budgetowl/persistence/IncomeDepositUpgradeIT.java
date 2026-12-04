package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.PaycheckView;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V54} (#87) keeps every paycheck it had received, each link
 * still a link and never a deposit Undo would now delete.
 *
 * <p>The database is migrated to {@code V52} and given the demo household as an older release
 * stored it: Everyday Checking, Northwind Systems paid monthly into it, and August's paycheck
 * received and linked to the deposit an import had already brought in. The application then starts
 * and Flyway applies {@code V54}.
 */
@SpringBootTest
class IncomeDepositUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID NORTHWIND = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID IMPORTED_DEPOSIT =
            UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final LocalDate AUGUST_PAY = LocalDate.of(2026, 8, 20);
    private static final LocalDate SEPTEMBER_PAY = LocalDate.of(2026, 9, 20);

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("52")
                .load()
                .migrate();
        seedAsVersion52StoredIt();
    }

    @Autowired private IncomeService income;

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
    void anExistingReceiptKeepsItsLinkAsALinkAndUndoLeavesTheDepositAlone() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM income_receipts WHERE recorded_transaction",
                                Long.class))
                .as("nothing recorded a deposit before this release")
                .isZero();
        assertThat(jdbc.queryForObject("SELECT transaction_id FROM income_receipts", UUID.class))
                .isEqualTo(IMPORTED_DEPOSIT);

        income.undo(OWNER, NORTHWIND, AUGUST_PAY);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM income_receipts", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?",
                                Long.class,
                                IMPORTED_DEPOSIT))
                .as("a link is never a deposit the receipt owns")
                .isEqualTo(1L);

        // Undo and re-mark is how an existing receipt records its deposit.
        PaycheckView received = income.receive(OWNER, NORTHWIND, SEPTEMBER_PAY, null, null, true);

        assertThat(received.recordedTransaction()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                                java.math.BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("5240.00");
    }

    private static void seedAsVersion52StoredIt() {
        try (Connection owner =
                DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            owner.setAutoCommit(false);
            insert(
                    owner,
                    "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Ada')",
                    OWNER,
                    "ada@example.com");
            insert(
                    owner,
                    "INSERT INTO households (id, name, base_currency) VALUES (?, 'Demo', 'USD')",
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO household_members (id, household_id, user_id, role)"
                            + " VALUES (gen_random_uuid(), ?, ?, 'OWNER')",
                    HOUSEHOLD,
                    OWNER);
            insert(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Everyday Checking', 'CHECKING',"
                            + " 'USD', 1641.75)",
                    CHECKING,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-20', 2620.0000)",
                    IMPORTED_DEPOSIT,
                    HOUSEHOLD,
                    CHECKING);
            insert(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_month, account_id) VALUES (?, ?, 'Northwind Systems',"
                            + " 2620.0000, 'MONTHLY', 20, ?)",
                    NORTHWIND,
                    HOUSEHOLD,
                    CHECKING);
            insert(
                    owner,
                    "INSERT INTO income_terms (id, household_id, income_source_id, pay_kind,"
                            + " amount) VALUES (gen_random_uuid(), ?, ?, 'FIXED', 2620.0000)",
                    HOUSEHOLD,
                    NORTHWIND);
            insert(
                    owner,
                    "INSERT INTO income_receipts (id, household_id, income_source_id, pay_date,"
                            + " received_amount, transaction_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-20', 2620.0000, ?)",
                    HOUSEHOLD,
                    NORTHWIND,
                    IMPORTED_DEPOSIT);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V52 database", e);
        }
    }

    private static void insert(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }
}
