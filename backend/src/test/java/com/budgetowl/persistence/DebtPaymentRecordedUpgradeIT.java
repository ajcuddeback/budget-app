package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtPaymentView;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.goal.service.GoalCommands.NewContribution;
import com.budgetowl.goal.service.GoalService;
import com.budgetowl.goal.service.GoalViews.ContributionView;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
 * An instance upgrading across {@code V56} (#88, #89) keeps every debt payment it had, each link
 * still a link and never a transaction deleting the payment would now delete.
 *
 * <p>The database is migrated to {@code V55} and given the demo household as an older release
 * stored it: Everyday Checking, a Visa with one payment linked to a charge an import had already
 * brought in and one that only named the account it was paid from, and a goal contribution linked
 * to a transfer. The application then starts and Flyway applies {@code V56}.
 */
@SpringBootTest
class DebtPaymentRecordedUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID VISA = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID IMPORTED_CHARGE =
            UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID FUND = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID LINKED_CONTRIBUTION =
            UUID.fromString("00000000-0000-0000-0000-0000000000ab");
    private static final UUID LINKED_PAYMENT =
            UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID NAMED_PAYMENT =
            UUID.fromString("00000000-0000-0000-0000-0000000000f2");

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("55")
                .load()
                .migrate();
        seedAsVersion55StoredIt();
    }

    @Autowired private DebtPaymentService payments;

    @Autowired private GoalService goals;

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
    void existingPaymentsKeepTheirLinksAsLinksAndTheNewColumnsAreEmpty() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE recorded_transaction",
                                Long.class))
                .as("nothing recorded a transaction before this release")
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transaction_id FROM debt_payments WHERE id = ?",
                                UUID.class,
                                LINKED_PAYMENT))
                .isEqualTo(IMPORTED_CHARGE);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM information_schema.columns WHERE"
                                        + " table_name = 'check_in_answers' AND column_name ="
                                        + " 'account_id'",
                                Long.class))
                .isEqualTo(1L);

        // Deleting a payment that only linked a charge leaves the charge alone.
        payments.delete(OWNER, VISA, LINKED_PAYMENT);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?",
                                Long.class,
                                IMPORTED_CHARGE))
                .isEqualTo(1L);

        // And one that only named its account is still just that.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT paid_from_account_id FROM debt_payments WHERE id = ?",
                                UUID.class,
                                NAMED_PAYMENT))
                .isEqualTo(CHECKING);
    }

    @Test
    void anUpgradedInstanceRecordsAndUndoesAPaymentAndTheDatabaseKeepsItConsistent() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        BigDecimal before =
                jdbc.queryForObject(
                        "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                        BigDecimal.class,
                        CHECKING);

        DebtPaymentView recorded =
                payments.log(
                        OWNER,
                        VISA,
                        new NewDebtPayment(
                                LocalDate.now(ZoneOffset.UTC),
                                "40.00",
                                null,
                                null,
                                CHECKING,
                                null,
                                null,
                                null,
                                true));

        assertThat(recorded.recordedTransaction()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo(before.subtract(new BigDecimal("40.00")));
        // The foreign key's SET NULL (a deleted ledger row) must not trip the CHECK that a
        // recorded payment is backed by a transaction: the trigger releases the flag with it.
        jdbc.update("UPDATE debt_payments SET transaction_id = NULL WHERE id = ?", recorded.id());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction FROM debt_payments WHERE id = ?",
                                Boolean.class,
                                recorded.id()))
                .isFalse();
    }

    @Test
    void anExistingGoalContributionKeepsItsLinkAndAWithdrawalNowRecordsItsMoney() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction FROM goal_contributions WHERE id = ?",
                                Boolean.class,
                                LINKED_CONTRIBUTION))
                .as("a contribution linked to a transaction before this release only links it")
                .isFalse();
        BigDecimal before =
                jdbc.queryForObject(
                        "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                        BigDecimal.class,
                        CHECKING);

        ContributionView taken =
                goals.contribute(
                        OWNER,
                        FUND,
                        new NewContribution(
                                "-60.00",
                                LocalDate.now(ZoneOffset.UTC),
                                null,
                                null,
                                null,
                                CHECKING));

        assertThat(taken.recordedTransaction()).isTrue();
        assertThat(taken.intoAccountId()).isEqualTo(CHECKING);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo(before.add(new BigDecimal("60.00")));
        goals.removeContribution(OWNER, FUND, taken.id());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo(before);
        // Removing the old linked contribution never touches the transaction it linked.
        goals.removeContribution(OWNER, FUND, LINKED_CONTRIBUTION);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?",
                                Long.class,
                                IMPORTED_CHARGE))
                .isEqualTo(1L);
    }

    private static void seedAsVersion55StoredIt() {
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
                            + " VALUES (?, ?, ?, DATE '2026-08-20', -185.0000)",
                    IMPORTED_CHARGE,
                    HOUSEHOLD,
                    CHECKING);
            insert(
                    owner,
                    "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                            + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                            + " VALUES (?, ?, 'Visa', 'CREDIT_CARD', 'CREDIT_CARD', 'USD',"
                            + " 22.900, 185.0000, 6180.0000, DATE '2026-08-01', 'CONFIRMED')",
                    VISA,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO debt_terms (id, household_id, debt_id, apr, minimum_payment)"
                            + " VALUES (gen_random_uuid(), ?, ?, 22.900, 185.0000)",
                    HOUSEHOLD,
                    VISA);
            insert(
                    owner,
                    "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                            + " interest, principal, balance_after, provenance, transaction_id)"
                            + " VALUES (?, ?, ?, DATE '2026-08-20', 185.0000, 117.9400, 67.0600,"
                            + " 6112.9400, 'USER_LOGGED', ?)",
                    LINKED_PAYMENT,
                    HOUSEHOLD,
                    VISA,
                    IMPORTED_CHARGE);
            insert(
                    owner,
                    "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                            + " interest, principal, balance_after, provenance,"
                            + " paid_from_account_id) VALUES (?, ?, ?, DATE '2026-08-25',"
                            + " 100.0000, 0.0000, 100.0000, 6012.9400, 'USER_LOGGED', ?)",
                    NAMED_PAYMENT,
                    HOUSEHOLD,
                    VISA,
                    CHECKING);
            insert(
                    owner,
                    "INSERT INTO goals (id, household_id, name, currency, target_amount)"
                            + " VALUES (?, ?, 'Emergency fund', 'USD', 6000.0000)",
                    FUND,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO goal_contributions (id, household_id, goal_id, contributed_on,"
                            + " period, amount, transaction_id) VALUES (?, ?, ?,"
                            + " DATE '2026-08-20', DATE '2026-08-01', 185.0000, ?)",
                    LINKED_CONTRIBUTION,
                    HOUSEHOLD,
                    FUND,
                    IMPORTED_CHARGE);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V55 database", e);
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
