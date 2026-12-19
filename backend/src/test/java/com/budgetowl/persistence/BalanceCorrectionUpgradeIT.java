package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.account.service.AccountService;
import com.budgetowl.transaction.service.BalanceCorrectionService;
import com.budgetowl.transaction.service.NewBalanceCorrection;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V65} (docs/features/accounts.md, "Correct balance",
 * #133): every row keeps what it meant, so no balance and no report figure moves, and the upgraded
 * household can record a correction straight away.
 *
 * <p>The database is migrated to {@code V64}, given a household shaped like the demo one (a
 * checking account with categorised, uncategorised, pending and transfer rows, and a card), and
 * then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BalanceCorrectionUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID CASH = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID PAIR = UUID.fromString("00000000-0000-0000-0000-0000000000f1");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "64");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            account(owner, CHECKING, "Checking", "CHECKING", "1200.0000");
            account(owner, SAVINGS, "Savings", "SAVINGS", "5000.0000");
            account(owner, CASH, "Cash", "CASH", "10.0000");
            account(owner, CARD, "Card", "CREDIT_CARD", "-215.2400");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO categories (id, household_id, name, kind) VALUES (?, ?, 'Food',"
                            + " 'EXPENSE')",
                    GROCERIES,
                    DEMO);
            row(owner, CHECKING, 30, "-84.2000", "CLEARED", GROCERIES, null);
            row(owner, CHECKING, 12, "-19.9900", "PENDING", null, null);
            row(owner, CHECKING, 2, "2400.0000", "CLEARED", null, null);
            row(owner, CARD, 5, "-62.0000", "CLEARED", null, null);
            row(owner, CHECKING, 9, "-500.0000", "CLEARED", null, PAIR);
            row(owner, SAVINGS, 9, "500.0000", "CLEARED", null, PAIR);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V64 database", e);
        }
    }

    private static void account(Connection owner, UUID id, String name, String type, String opening)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                        + " VALUES (?, ?, ?, ?, 'USD', ?::numeric)",
                id,
                DEMO,
                name,
                type,
                opening);
    }

    private static void row(
            Connection owner,
            UUID account,
            int daysAgo,
            String amount,
            String status,
            UUID category,
            UUID transfer)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " category_id, transfer_group_id)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?::numeric, ?, ?, ?)",
                DEMO,
                account,
                TODAY.minusDays(daysAgo),
                amount,
                status,
                category,
                transfer);
    }

    @Autowired private AccountService accounts;
    @Autowired private BalanceCorrectionService corrections;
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
    void every_existing_row_is_not_a_correction_and_none_is_added() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(6);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE balance_correction",
                                Long.class))
                .isZero();
    }

    @Test
    void balances_are_what_they_were_before_the_upgrade() {
        assertThat(accounts.get(OWNER, CHECKING).balance().amount())
                .isEqualByComparingTo("2995.8100");
        assertThat(accounts.get(OWNER, SAVINGS).balance().amount())
                .isEqualByComparingTo("5500.0000");
        assertThat(accounts.get(OWNER, CARD).balance().amount()).isEqualByComparingTo("-277.2400");
    }

    @Test
    void the_report_figures_are_what_they_were() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // The same predicate the reports use, plus the new term: it removes nothing.
        BigDecimalPair both =
                new BigDecimalPair(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE transfer_group_id IS NULL",
                                java.math.BigDecimal.class),
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE transfer_group_id IS NULL"
                                        + " AND balance_correction = false",
                                java.math.BigDecimal.class));
        assertThat(both.all()).isEqualByComparingTo(both.real()).isEqualByComparingTo("2233.8100");
    }

    @Test
    void an_upgraded_household_can_correct_a_balance_and_the_row_is_marked() {
        corrections.record(
                OWNER, new NewBalanceCorrection(CASH, "25.00", null, "from the statement"));

        assertThat(accounts.get(OWNER, CASH).balance().amount()).isEqualByComparingTo("25.0000");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE balance_correction"
                                        + " AND account_id = ?",
                                Long.class,
                                CASH))
                .isEqualTo(1);
    }

    @Test
    void the_database_refuses_a_correction_that_carries_a_category() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO transactions (id, household_id, account_id,"
                                                + " date, amount, category_id, balance_correction)"
                                                + " VALUES (gen_random_uuid(), ?, ?, CURRENT_DATE,"
                                                + " 1, ?, true)",
                                        DEMO,
                                        CHECKING,
                                        GROCERIES))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_transactions_balance_correction_is_plain");
    }

    private record BigDecimalPair(java.math.BigDecimal all, java.math.BigDecimal real) {}
}
