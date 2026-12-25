package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.service.AccountService;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.period.service.PeriodSummaryService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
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
 * An existing install upgrading across {@code V89} (#161, ADR-0079, money moved to and from an
 * investment): no row is filed, every balance, value, rule and month figure is what it was, the
 * rows and value entries the previous release writes still change freely, and the upgraded
 * household can move money at once.
 *
 * <p>The database is migrated to {@code V83}, the last migration on main before this one, given a
 * household shaped like the demo one: checking with a paycheck, groceries and the monthly transfer
 * to a brokerage still waiting for a category; an investment typed by hand with two values; a payee
 * rule from the check-in. It is then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvestmentMovesUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000001a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000001b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000001c1");
    private static final UUID BROKERAGE = UUID.fromString("00000000-0000-0000-0000-0000000001d1");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-0000000001e1");
    private static final UUID GROCER = UUID.fromString("00000000-0000-0000-0000-0000000001f1");
    private static final UUID RULE = UUID.fromString("00000000-0000-0000-0000-0000000001f2");
    private static final UUID TRANSFER = UUID.fromString("00000000-0000-0000-0000-0000000001a2");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "83");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Checking', 'CHECKING', 'USD', 1200.0000)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO categories (id, household_id, name, kind) VALUES (?, ?, 'Food',"
                            + " 'EXPENSE')",
                    GROCERIES,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO payees (id, household_id, name) VALUES (?, ?, 'Grocer')",
                    GROCER,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO payee_rules (id, household_id, payee_id, category_id, created_by)"
                            + " VALUES (?, ?, ?, ?, ?)",
                    RULE,
                    DEMO,
                    GROCER,
                    GROCERIES,
                    OWNER);
            row(owner, null, 2, "2400.0000", null);
            row(owner, null, 3, "-84.2000", GROCERIES);
            row(owner, TRANSFER, 1, "-500.0000", null);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO assets (id, household_id, name, kind, currency, valuation)"
                            + " VALUES (?, ?, 'Brokerage', 'INVESTMENT', 'USD', 'MANUAL')",
                    BROKERAGE,
                    DEMO);
            value(owner, 40, "9000.0000");
            value(owner, 10, "10000.0000");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V83 database", e);
        }
    }

    private static void row(Connection owner, UUID id, int daysAgo, String amount, UUID category)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " category_id) VALUES (?, ?, ?, ?, ?::numeric, 'CLEARED', ?)",
                id == null ? UUID.randomUUID() : id,
                DEMO,
                CHECKING,
                TODAY.minusDays(daysAgo),
                amount,
                category);
    }

    private static void value(Connection owner, int daysAgo, String value) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of)"
                        + " VALUES (?, ?, ?, ?::numeric, ?)",
                UUID.randomUUID(),
                DEMO,
                BROKERAGE,
                value,
                TODAY.minusDays(daysAgo));
    }

    @Autowired private AccountService accounts;
    @Autowired private AssetService assets;
    @Autowired private InvestmentMoveService moves;
    @Autowired private PeriodSummaryService summaries;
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
    void nothing_is_filed_and_every_rule_does_what_it_did() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_moves", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM payee_rules WHERE investment_asset_id IS NULL"
                                        + " AND category_id = ? AND payee_id = ?",
                                Long.class,
                                GROCERIES,
                                GROCER))
                .isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT DISTINCT source FROM asset_values", String.class))
                .containsExactly("MANUAL");
    }

    @Test
    void balances_values_and_the_month_are_what_they_were() {
        assertThat(accounts.get(OWNER, CHECKING).balance().amount())
                .isEqualByComparingTo("3015.8000");
        assertThat(assets.get(OWNER, BROKERAGE).value().amount())
                .isEqualByComparingTo("10000.0000");
        YearMonth month = YearMonth.from(TODAY.minusDays(1));
        assertThat(summaries.summarise(OWNER, month).movedToInvestments().amount())
                .isEqualByComparingTo("0");
    }

    @Test
    void rows_and_values_the_previous_release_writes_still_change_freely() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        jdbc.update("UPDATE transactions SET amount = 500.0000 WHERE id = ?", TRANSFER);
        jdbc.update("UPDATE transactions SET amount = -500.0000 WHERE id = ?", TRANSFER);
        jdbc.update(
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of)"
                        + " VALUES (?, ?, ?, 1, ?)",
                UUID.randomUUID(),
                DEMO,
                BROKERAGE,
                TODAY.minusDays(100));
        jdbc.update(
                "DELETE FROM asset_values WHERE asset_id = ? AND value_as_of = ?",
                BROKERAGE,
                TODAY.minusDays(100));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount FROM transactions WHERE id = ?",
                                BigDecimal.class,
                                TRANSFER))
                .isEqualByComparingTo("-500.0000");
    }

    @Test
    void an_upgraded_household_files_its_monthly_transfer_and_undo_puts_everything_back() {
        BigDecimal balance = accounts.get(OWNER, CHECKING).balance().amount();

        moves.file(OWNER, TRANSFER, BROKERAGE);

        assertThat(assets.get(OWNER, BROKERAGE).value().amount())
                .isEqualByComparingTo("10500.0000");
        assertThat(accounts.get(OWNER, CHECKING).balance().amount()).isEqualByComparingTo(balance);
        assertThat(
                        summaries
                                .summarise(OWNER, YearMonth.from(TODAY.minusDays(1)))
                                .movedToInvestments()
                                .amount())
                .isEqualByComparingTo("500");

        // Undone, so the other cases see the household as it upgraded.
        moves.unfile(OWNER, TRANSFER);
        assertThat(assets.get(OWNER, BROKERAGE).value().amount())
                .isEqualByComparingTo("10000.0000");
    }
}
