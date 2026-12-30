package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.service.NetWorthService;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V101} (ADR-0092): the migration adds one nullable
 * column and touches nothing else. The household is the duplicated-card case before the fix: a card
 * owing 4,812.40 and a credit-card debt for it typed in by hand, not held at the card, beside a
 * card already in the plan. Every debt reads {@code replaces_debt_id} NULL afterwards, and net
 * worth is what it was: the hand-kept debt is still counted beside its card until the household
 * follows it.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtFollowsCardUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000001a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000001b1");
    private static final UUID CITY_CARD = UUID.fromString("00000000-0000-0000-0000-0000000001c1");
    private static final UUID TRAVEL_CARD = UUID.fromString("00000000-0000-0000-0000-0000000001c2");
    private static final UUID HAND_KEPT = UUID.fromString("00000000-0000-0000-0000-0000000001d1");
    private static final UUID IN_PLAN = UUID.fromString("00000000-0000-0000-0000-0000000001d2");

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "100");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'STORE CARD', 'CREDIT_CARD', 'USD',"
                            + " -4812.40), (?, ?, 'Travel Card', 'CREDIT_CARD', 'USD', -800)",
                    CITY_CARD,
                    DEMO,
                    TRAVEL_CARD,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    """
                    INSERT INTO debts (id, household_id, name, kind, type, currency, apr,
                                       minimum_payment, anchor_balance, anchor_date,
                                       balance_source, account_id, balance_from_account)
                    VALUES (?, ?, 'Store Card', 'CREDIT_CARD', 'CREDIT_CARD', 'USD',
                            24.990, 96.0000, 4790.0000, ?, 'CONFIRMED', NULL, false),
                           (?, ?, 'Travel Card', 'CREDIT_CARD', 'CREDIT_CARD', 'USD',
                            22.900, 25.0000, 800.0000, ?, 'CONFIRMED', ?, true)
                    """,
                    HAND_KEPT,
                    DEMO,
                    today,
                    IN_PLAN,
                    DEMO,
                    today,
                    TRAVEL_CARD);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V100 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private NetWorthService netWorth;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void every_debt_replaced_nothing_and_keeps_its_figures() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE replaces_debt_id IS NOT NULL"
                                        + " OR archived_at IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT anchor_balance FROM debts WHERE id = ?",
                                BigDecimal.class,
                                HAND_KEPT))
                .isEqualByComparingTo("4790.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT balance_from_account FROM debts WHERE id = ?",
                                Boolean.class,
                                IN_PLAN))
                .isTrue();
    }

    @Test
    void net_worth_reads_as_before_the_hand_kept_debt_beside_its_card_until_it_follows_it() {
        BigDecimal debts = netWorth.netWorth(OWNER).debts().amount();

        assertThat(debts)
                .as("the hand-kept debt is not held at the card, so it is still counted")
                .isEqualByComparingTo("4790.00");
    }

    @Test
    void a_debt_cannot_name_itself_or_another_households_debt() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE debts SET replaces_debt_id = id WHERE id = ?",
                                        IN_PLAN))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE debts SET replaces_debt_id = ? WHERE id = ?",
                                        UUID.randomUUID(),
                                        IN_PLAN))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
