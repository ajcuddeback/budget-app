package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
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
 * An instance upgrading across {@code V61} and {@code V62} (#112): {@code debt_payments} gains
 * {@code plan_link_transaction_id}, every existing payment reads null because none was ever written
 * by linking a charge, and the interim flag column V61 added is gone.
 *
 * <p>The database is migrated to {@code V60} and given the demo household as the release before
 * stored it: a card with two payments. The application then starts and Flyway applies {@code V61}
 * and {@code V62}.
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
    void every_payment_the_release_before_wrote_names_no_charge() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE amount IN (100, 50)",
                                Long.class))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE plan_link_transaction_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void no_existing_payment_changed_and_a_new_one_defaults_the_same_way() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM debt_payments WHERE amount IN (100, 50)",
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
                                "SELECT count(*) FROM debt_payments WHERE plan_link_transaction_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void the_interim_flag_column_is_gone() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM information_schema.columns WHERE"
                                        + " table_name = 'debt_payments' AND column_name ="
                                        + " 'logged_by_plan_link'",
                                Long.class))
                .isZero();
    }

    @Test
    void deleting_the_named_charge_unnames_the_payment_and_keeps_it() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID account = UUID.randomUUID();
        UUID charge = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                        + " VALUES (?, ?, 'Current', 'CHECKING', 'USD', 0)",
                account,
                DEMO);
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (?, ?, ?, CURRENT_DATE, -118)",
                charge,
                DEMO,
                account);
        UUID payment =
                jdbc.queryForObject(
                        "SELECT id FROM debt_payments ORDER BY amount DESC LIMIT 1", UUID.class);
        jdbc.update(
                "UPDATE debt_payments SET plan_link_transaction_id = ? WHERE id = ?",
                charge,
                payment);

        jdbc.update("DELETE FROM transactions WHERE id = ?", charge);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT plan_link_transaction_id FROM debt_payments WHERE id = ?",
                                UUID.class,
                                payment))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isGreaterThanOrEqualTo(2);
    }

    @Test
    void a_payment_cannot_name_another_households_charge() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID theirHousehold = UUID.randomUUID();
        UUID theirAccount = UUID.randomUUID();
        UUID theirCharge = UUID.randomUUID();
        // One household per instance is enforced by an index the owning role may drop; this
        // database is the test's own.
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            try (var drop = owner.createStatement()) {
                drop.execute("DROP INDEX IF EXISTS uq_households_singleton");
            }
            PayoffPlanExtraUpgradeIT.household(
                    owner, UUID.randomUUID(), "grace@example.com", theirHousehold, "Hopper");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Hers', 'CHECKING', 'USD', 0)",
                    theirAccount,
                    theirHousehold);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, CURRENT_DATE, -118)",
                    theirCharge,
                    theirHousehold,
                    theirAccount);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE debt_payments SET plan_link_transaction_id = ?"
                                                + " WHERE household_id = ?",
                                        theirCharge,
                                        DEMO))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
