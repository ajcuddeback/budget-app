package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.advice.service.AdviceService;
import com.budgetowl.advice.service.MoneyAdvice;
import com.budgetowl.advice.service.Tip;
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
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V73} (#31): the migration adds one empty table and
 * touches nothing else, so every account and transaction keeps what it meant, and the tips are
 * worked out from that very data on the first read after the upgrade.
 *
 * <p>The database is migrated to {@code V67} (the last migration of 0.6.11), given a household
 * shaped like the demo one (an owner, checking, savings, and a card carrying a balance with an APR
 * and a due day), and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DismissedTipsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID AMEX = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "67");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'SoFi Checking', 'CHECKING', 'USD', 3000),"
                            + " (?, ?, 'Ally Savings', 'SAVINGS', 'USD', 5000)",
                    CHECKING,
                    DEMO,
                    SAVINGS,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance,"
                            + " due_day, apr) VALUES (?, ?, 'AMEX', 'CREDIT_CARD', 'USD', 0, ?,"
                            + " 24.99)",
                    AMEX,
                    DEMO,
                    TODAY.getDayOfMonth());
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, -1240.00),"
                            + " (gen_random_uuid(), ?, ?, ?, -41.20)",
                    DEMO,
                    AMEX,
                    TODAY.minusDays(40),
                    DEMO,
                    CHECKING,
                    TODAY);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V67 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private AdviceService advice;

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
    void the_table_arrives_empty_and_every_existing_row_is_exactly_as_it_was() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM dismissed_tips", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Long.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(2);
        assertThat(balance(jdbc, CHECKING)).isEqualByComparingTo("2958.80");
        assertThat(balance(jdbc, AMEX)).isEqualByComparingTo("-1240.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '73'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    @Order(2)
    void the_first_read_after_the_upgrade_offers_the_tip_and_it_can_be_dismissed() {
        YearMonth month = YearMonth.from(TODAY);

        MoneyAdvice before = advice.advise(OWNER, month);

        assertThat(before.tips()).hasSize(1);
        Tip tip = before.tips().getFirst();
        assertThat(tip.kind()).isEqualTo(Tip.Kind.PAY_CARD_TO_AVOID_INTEREST);
        assertThat(tip.accountName()).isEqualTo("AMEX");
        assertThat(tip.fromAccountName()).isEqualTo("SoFi Checking");
        assertThat(tip.interest().amount()).isEqualByComparingTo("34");

        advice.dismiss(OWNER, tip.key());

        assertThat(advice.advise(OWNER, month).tips()).isEmpty();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(balance(jdbc, CHECKING)).isEqualByComparingTo("2958.80");
        assertThat(balance(jdbc, AMEX)).isEqualByComparingTo("-1240.00");
    }

    @Test
    @Order(3)
    void the_constraints_hold_in_the_database() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String insert =
                "INSERT INTO dismissed_tips (id, household_id, tip_key, dismissed_by, dismissed_at)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, now())";

        assertThatThrownBy(() -> jdbc.update(insert, DEMO, "no colon here", OWNER))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, DEMO, "card-spending:'; --", OWNER))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update(insert, DEMO, "card-spending:2026-01", OWNER);
        assertThatThrownBy(() -> jdbc.update(insert, DEMO, "card-spending:2026-01", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static BigDecimal balance(JdbcTemplate jdbc, UUID account) {
        return jdbc.queryForObject(
                "SELECT a.opening_balance + coalesce(sum(t.amount), 0) FROM accounts a"
                        + " LEFT JOIN transactions t ON t.account_id = a.id WHERE a.id = ?"
                        + " GROUP BY a.opening_balance",
                BigDecimal.class,
                account);
    }
}
