package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.card.service.CardPaymentExtras;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.CardView;
import com.budgetowl.debt.service.PlannedExtraService;
import com.budgetowl.debt.service.PlannedExtraView;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V92} (#172): a card payment counts toward a planned
 * extra only once somebody says so, and no planned extra's progress, balance or plan moves on
 * upgrade.
 *
 * <p>The database is migrated to {@code V46} and given the demo household's Travel Card as {@code
 * tools/ui/fixtures/demo-data.ts} has it (opening -215.24, Corner Kitchen -41.20, City Transit
 * -62.00), in the debt plan from its account, and a payment of 100.00 into it from Checking on 12
 * August. It is taken through {@code V91} by Flyway, where the household plans a 300.00 extra on
 * the card for August, and {@code V92} is applied by the application's own start-up, on 20 August
 * 2026.
 *
 * <p>Every figure asserted is arithmetic on that data, written here.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CardPaymentExtrasUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID TRAVEL_CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID DEBT = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID TRANSFER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID EXTRA = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "46");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Checking', 'CHECKING', 'USD', 1000.00)",
                    CHECKING,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Travel Card', '8820',"
                            + " 'CREDIT_CARD', 'USD', -215.24)",
                    TRAVEL_CARD,
                    DEMO);
            spend(owner, "2026-08-09", "-41.2000");
            spend(owner, "2026-08-05", "-62.0000");
            for (Object[] leg :
                    new Object[][] {{CHECKING, "-100.0000"}, {TRAVEL_CARD, "100.0000"}}) {
                UpgradeDatabase.update(
                        owner,
                        "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                                + " transfer_group_id) VALUES (gen_random_uuid(), ?, ?,"
                                + " DATE '2026-08-12', ?::numeric, ?)",
                        DEMO,
                        leg[0],
                        leg[1],
                        TRANSFER);
            }
            // In the plan from its account: its balance is the card's ledger.
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                            + " minimum_payment, anchor_balance, anchor_date, balance_source,"
                            + " account_id, balance_from_account) VALUES (?, ?, 'Travel Card',"
                            + " 'CREDIT_CARD', 'CREDIT_CARD', 'USD', 22.900, 25.0000, 218.4400,"
                            + " DATE '2026-08-20', 'CONFIRMED', ?, true)",
                    DEBT,
                    DEMO,
                    TRAVEL_CARD);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V46 database", e);
        }
        UpgradeDatabase.migrate(POSTGRES, "91");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO debt_planned_extras (id, household_id, debt_id, month, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-01', 300.0000)",
                    EXTRA,
                    DEMO,
                    DEBT);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V91 database", e);
        }
    }

    private static void spend(Connection owner, String on, String amount) throws SQLException {
        UpgradeDatabase.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::date, ?::numeric)",
                DEMO,
                TRAVEL_CARD,
                on,
                amount);
    }

    /** The twentieth of August 2026, so the payment's month is the planned extra's. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private CardService cards;
    @Autowired private PlannedExtraService plannedExtras;
    @Autowired private CardPaymentExtras cardExtras;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    @Order(1)
    void nothing_counts_and_no_progress_or_balance_moves_on_upgrade() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        PlannedExtraView extra = august();
        CardView card = cards.card(OWNER, TRAVEL_CARD);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '92'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_payment_extras", Long.class))
                .isZero();
        assertThat(extra.paid().amount()).isEqualByComparingTo("0");
        assertThat(extra.remaining().amount()).isEqualByComparingTo("300.00");
        // -215.24 - 41.20 - 62.00 + 100.00 = -218.44
        assertThat(card.owed().amount()).isEqualByComparingTo("218.44");
        assertThat(card.payments()).hasSize(1);
        assertThat(card.payments().getFirst().counted()).isNull();
        assertThat(card.paysDebtId()).isEqualTo(DEBT);
    }

    @Test
    @Order(2)
    void the_payment_from_before_the_upgrade_is_asked_about_once() {
        List<CardPaymentExtras.Ask> asks = cardExtras.asks(OWNER);

        assertThat(asks).hasSize(1);
        assertThat(asks.getFirst().transferGroupId()).isEqualTo(TRANSFER);
        // 100.00 less August's minimum of 25.00.
        assertThat(asks.getFirst().countExtra().amount()).isEqualByComparingTo("75.00");
        assertThat(asks.getFirst().countExtra().month()).isEqualTo(YearMonth.of(2026, 8));
    }

    @Test
    @Order(3)
    void yes_counts_it_and_the_card_owes_what_it_did() {
        cardExtras.answer(OWNER, TRANSFER, true, EXTRA, new BigDecimal("75.00"));

        assertThat(august().paid().amount()).isEqualByComparingTo("75.00");
        assertThat(cards.card(OWNER, TRAVEL_CARD).owed().amount()).isEqualByComparingTo("218.44");
        assertThat(cardExtras.asks(OWNER)).isEmpty();
    }

    private PlannedExtraView august() {
        return plannedExtras
                .list(OWNER, DEBT, YearMonth.of(2026, 8), null, 0, 10)
                .content()
                .getFirst();
    }
}
