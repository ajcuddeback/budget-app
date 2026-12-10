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
 * An instance upgrading across {@code V61} (#112): {@code debt_payments} gains {@code
 * logged_by_plan_link}, and every existing payment reads false, because none was ever written by an
 * attach.
 *
 * <p>The database is migrated to {@code V60} and given the demo household as the release before
 * stored it: a card with two payments. The application then starts and Flyway applies {@code V61}.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtPaymentPlanLinkUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "60");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UUID visa = UUID.randomUUID();
            try (var insert =
                    owner.prepareStatement(
                            "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                                    + " minimum_payment, anchor_balance, anchor_date,"
                                    + " balance_source) VALUES (?, ?, 'Visa', 'CREDIT_CARD',"
                                    + " 'CREDIT_CARD', 'USD', 22.9, 118, 6180, CURRENT_DATE,"
                                    + " 'CONFIRMED')")) {
                insert.setObject(1, visa);
                insert.setObject(2, DEMO);
                insert.executeUpdate();
            }
            PayoffPlanExtraUpgradeIT.payment(owner, DEMO, visa, "100.00");
            PayoffPlanExtraUpgradeIT.payment(owner, DEMO, visa, "50.00");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V60 database", e);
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
    void every_payment_the_release_before_wrote_reads_as_not_an_attachs() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE logged_by_plan_link",
                                Long.class))
                .isZero();
    }

    @Test
    void no_existing_payment_changed_and_a_new_one_defaults_the_same_way() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM debt_payments",
                                java.math.BigDecimal.class))
                .isEqualByComparingTo("150.00");
        assertThat(
                        jdbc.update(
                                "INSERT INTO debt_payments (id, household_id, debt_id, paid_date,"
                                        + " amount, interest, principal, balance_after, provenance)"
                                        + " SELECT gen_random_uuid(), household_id, debt_id,"
                                        + " paid_date, 1, 0, 1, 0, 'USER_LOGGED' FROM debt_payments"
                                        + " LIMIT 1"))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE logged_by_plan_link",
                                Long.class))
                .isZero();
    }
}
