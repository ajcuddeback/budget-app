package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.service.AccountService;
import com.budgetowl.card.service.CardCashBackService;
import com.budgetowl.card.service.CashBackSummary;
import com.budgetowl.card.service.NewCashBack;
import java.math.BigDecimal;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V76} (docs/features/money-flow.md, "Cash back",
 * #148): no row changes meaning, no balance or report figure moves, no card has a rate, the rows
 * the previous release writes still update freely, and the upgraded household can record cash back
 * straight away.
 *
 * <p>The database is migrated to {@code V69}, the last migration before this release's, given a
 * household shaped like the demo one (checking, savings, a card with purchases, a refund and a
 * payment into it), and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CashBackUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID REFUND = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID PAIR = UUID.fromString("00000000-0000-0000-0000-0000000000f1");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "69");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            account(owner, CHECKING, "Checking", "CHECKING", "1200.0000");
            account(owner, SAVINGS, "Savings", "SAVINGS", "5000.0000");
            account(owner, CARD, "Travel Card", "CREDIT_CARD", "-215.2400");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO categories (id, household_id, name, kind) VALUES (?, ?, 'Food',"
                            + " 'EXPENSE')",
                    GROCERIES,
                    DEMO);
            row(owner, null, CHECKING, 30, "-84.2000", GROCERIES, null);
            row(owner, null, CHECKING, 2, "2400.0000", null, null);
            row(owner, null, CARD, 5, "-62.0000", GROCERIES, null);
            row(owner, REFUND, CARD, 4, "12.0000", GROCERIES, null);
            row(owner, null, CHECKING, 9, "-100.0000", null, PAIR);
            row(owner, null, CARD, 9, "100.0000", null, PAIR);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V69 database", e);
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
            UUID id,
            UUID account,
            int daysAgo,
            String amount,
            UUID category,
            UUID transfer)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " category_id, transfer_group_id)"
                        + " VALUES (?, ?, ?, ?, ?::numeric, 'CLEARED', ?, ?)",
                id == null ? UUID.randomUUID() : id,
                DEMO,
                account,
                TODAY.minusDays(daysAgo),
                amount,
                category,
                transfer);
    }

    @Autowired private AccountService accounts;
    @Autowired private CardCashBackService cashBack;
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
    void nothing_is_cash_back_and_no_card_has_a_rate() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_cash_backs", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM accounts WHERE cash_back_rate IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(6);
    }

    @Test
    void balances_are_what_they_were_before_the_upgrade() {
        assertThat(accounts.get(OWNER, CHECKING).balance().amount())
                .isEqualByComparingTo("3415.8000");
        assertThat(accounts.get(OWNER, SAVINGS).balance().amount())
                .isEqualByComparingTo("5000.0000");
        assertThat(accounts.get(OWNER, CARD).balance().amount()).isEqualByComparingTo("-165.2400");
    }

    @Test
    void an_existing_card_shows_an_empty_section_with_its_purchases_this_month() {
        CashBackSummary summary = cashBack.summary(OWNER, CARD);

        assertThat(summary.thisYear().amount()).isEqualByComparingTo("0");
        assertThat(summary.lastYear().amount()).isEqualByComparingTo("0");
        assertThat(summary.rate()).isNull();
        assertThat(summary.estimateThisMonth()).isNull();
        assertThat(summary.recent()).isEmpty();
    }

    @Test
    void rows_the_previous_release_writes_still_change_freely() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // The refund on the card turned into a purchase, and back: V76's trigger only guards the
        // rows a cash back holds.
        jdbc.update("UPDATE transactions SET amount = -12.0000 WHERE id = ?", REFUND);
        jdbc.update("UPDATE transactions SET amount = 12.0000 WHERE id = ?", REFUND);
        jdbc.update("UPDATE transactions SET account_id = ? WHERE id = ?", CHECKING, REFUND);
        jdbc.update("UPDATE transactions SET account_id = ? WHERE id = ?", CARD, REFUND);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount FROM transactions WHERE id = ?",
                                BigDecimal.class,
                                REFUND))
                .isEqualByComparingTo("12.0000");
    }

    @Test
    void an_upgraded_household_records_cash_back_and_the_card_owes_less() {
        BigDecimal before = accounts.get(OWNER, CARD).balance().amount();

        UUID recorded =
                cashBack.record(OWNER, CARD, new NewCashBack("20.00", TODAY, null, null, null))
                        .id();

        assertThat(accounts.get(OWNER, CARD).balance().amount())
                .isEqualByComparingTo(before.add(new BigDecimal("20")));
        assertThat(cashBack.summary(OWNER, CARD).thisYear().amount()).isEqualByComparingTo("20");

        // Undone, so the other cases see the household as it upgraded.
        cashBack.remove(OWNER, CARD, recorded);
        assertThat(accounts.get(OWNER, CARD).balance().amount()).isEqualByComparingTo(before);
    }
}
