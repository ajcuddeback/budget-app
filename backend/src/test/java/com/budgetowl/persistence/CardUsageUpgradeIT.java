package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.card.domain.UsageLevel;
import com.budgetowl.card.domain.UsageThresholds;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.CardUsageService;
import com.budgetowl.card.service.CardUsageView;
import com.budgetowl.card.service.CardView;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.DebtView;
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
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V72} (docs/features/money-flow.md, "Credit limits and
 * usage", #64, #31): usage appears only where a limit already existed, at the default thresholds,
 * and nothing stored changes.
 *
 * <p>The database is seeded at {@code V46} with the demo household's Travel Card as {@code
 * tools/ui/fixtures/demo-data.ts} has it (opening -215.24, City Transit -62.00, Corner Kitchen
 * -41.20, a 5,000.00 limit), a store card with no limit, a manually tracked debt held at the Travel
 * Card, an overdraft tracked only as a debt, and a car loan. Flyway takes it to {@code V67}, the
 * release before this one, and the application's own start-up applies {@code V72}.
 *
 * <p>Every figure asserted is arithmetic on that data, written here.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardUsageUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID TRAVEL_CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID STORE_CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
    private static final UUID HELD_DEBT = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID OVERDRAFT = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID CAR_LOAN = UUID.fromString("00000000-0000-0000-0000-0000000000d3");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "46");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance, credit_limit, due_day) VALUES (?, ?,"
                            + " 'Travel Card', '8820', 'CREDIT_CARD', 'USD', -215.24, 5000.0000,"
                            + " 28)",
                    TRAVEL_CARD,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Store Card', 'CREDIT_CARD', 'USD',"
                            + " -120.00)",
                    STORE_CARD,
                    DEMO);
            spend(owner, "2026-08-05", "-62.0000");
            spend(owner, "2026-08-09", "-41.2000");
            debt(owner, HELD_DEBT, "Travel Card", "CREDIT_CARD", "CREDIT_CARD", TRAVEL_CARD);
            debt(owner, OVERDRAFT, "Overdraft", "CREDIT_CARD", "LINE_OF_CREDIT", null);
            debt(owner, CAR_LOAN, "Car", "INSTALLMENT", "CAR_LOAN", null);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V46 database", e);
        }
        // The release before this one.
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "67");
    }

    private static void spend(Connection owner, String on, String amount) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::date, ?::numeric)",
                DEMO,
                TRAVEL_CARD,
                on,
                amount);
    }

    private static void debt(
            Connection owner, UUID id, String name, String kind, String type, UUID account)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source,"
                        + " account_id) VALUES (?, ?, ?, ?, ?, 'USD', 19.900, 25.0000, 300.0000,"
                        + " CURRENT_DATE, 'CONFIRMED', ?)",
                id,
                DEMO,
                name,
                kind,
                type,
                account);
    }

    @Autowired private DataSource dataSource;
    @Autowired private CardService cards;
    @Autowired private CardUsageService usage;
    @Autowired private DebtService debts;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_card_with_a_limit_shows_its_usage_at_the_default_thresholds() {
        CardView card = cards.card(OWNER, TRAVEL_CARD);

        // -215.24 - 62.00 - 41.20 = -318.44; 318.44 / 5000 = 0.063688, to four places 0.0637.
        assertThat(card.usage()).isNotNull();
        assertThat(card.usage().owed().amount()).isEqualByComparingTo("318.44");
        assertThat(card.usage().available().amount()).isEqualByComparingTo("4681.56");
        assertThat(card.usage().utilization()).isEqualByComparingTo("0.0637");
        assertThat(card.usage().level()).isEqualTo(UsageLevel.NONE);
        assertThat(card.utilization())
                .as("the figure the page had before")
                .isEqualByComparingTo("0.0637");
    }

    @Test
    void the_card_with_no_limit_shows_nothing_new() {
        CardView card = cards.card(OWNER, STORE_CARD);

        assertThat(card.usage()).isNull();
        assertThat(card.utilization()).isNull();
    }

    @Test
    void the_household_total_is_the_one_card_with_a_limit() {
        CardUsageView household = usage.household(OWNER);

        assertThat(household.thresholds()).isEqualTo(UsageThresholds.DEFAULTS);
        assertThat(household.cards()).hasSize(1);
        assertThat(household.cards().getFirst().accountId()).isEqualTo(TRAVEL_CARD);
        assertThat(household.totals()).hasSize(1);
        assertThat(household.totals().getFirst().cardCount()).isEqualTo(1);
        assertThat(household.totals().getFirst().usage().creditLimit().amount())
                .isEqualByComparingTo("5000");
    }

    @Test
    void no_debt_has_a_limit_of_its_own_and_only_the_one_held_at_the_card_shows_usage() {
        DebtView held = debt(HELD_DEBT);
        DebtView overdraft = debt(OVERDRAFT);
        DebtView car = debt(CAR_LOAN);

        assertThat(held.creditLimit()).isNull();
        assertThat(held.creditLimitFromCard()).isTrue();
        assertThat(held.creditUsage().creditLimit().amount()).isEqualByComparingTo("5000");
        assertThat(overdraft.creditLimit()).isNull();
        assertThat(overdraft.creditLimitFromCard()).isFalse();
        assertThat(overdraft.creditUsage()).isNull();
        assertThat(car.creditUsage()).isNull();
    }

    @Test
    void the_migration_wrote_no_settings_and_no_limit() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_usage_settings", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE credit_limit IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT credit_limit FROM accounts WHERE id = ?",
                                BigDecimal.class,
                                TRAVEL_CARD))
                .isEqualByComparingTo("5000");
    }

    private DebtView debt(UUID id) {
        return debts.list(OWNER, false).debts().stream()
                .filter(candidate -> candidate.id().equals(id))
                .findFirst()
                .orElseThrow();
    }
}
