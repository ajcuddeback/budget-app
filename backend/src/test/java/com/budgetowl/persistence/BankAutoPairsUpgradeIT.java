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
 * An instance upgrading across {@code V90} (transfers and card payments matched after a sync,
 * ADR-0082): three new empty tables and nothing else. Nothing is paired by the upgrade; the next
 * sync does that.
 *
 * <p>The database is migrated to {@code V83} and given demo-shaped data (Checking and the Travel
 * Card, as {@code tools/ui/fixtures/demo-data.ts}) with a card payment the bank already sent both
 * sides of, unpaired, and a typed row; {@code V90} is applied by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankAutoPairsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c2");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "83");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                            + " 'USD', 1000.00), (?, ?, 'Travel Card', '9921', 'CREDIT_CARD',"
                            + " 'USD', -500.00)",
                    CHECKING,
                    DEMO,
                    CARD,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " status, external_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-05', -500.00, 'CLEARED', ?), (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-03', 500.00, 'CLEARED', ?)",
                    DEMO,
                    CHECKING,
                    "sfin1:" + "1".repeat(64),
                    DEMO,
                    CARD,
                    "sfin1:" + "2".repeat(64));
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-09', -41.20)",
                    DEMO,
                    CHECKING);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V83 database", e);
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
    void the_new_tables_are_empty_nothing_is_paired_and_every_balance_is_as_it_was() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        for (String table :
                new String[] {
                    "bank_auto_pairs", "card_settlement_allocations", "bank_row_answers"
                }) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class))
                    .as(table)
                    .isZero();
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(balance(jdbc, CHECKING)).isEqualByComparingTo("458.80");
        assertThat(balance(jdbc, CARD)).isEqualByComparingTo("0.00");
    }

    @Test
    void an_answer_and_a_pair_are_held_to_their_household_and_to_two_rows() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID row =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ? AND amount = 500.00",
                        UUID.class,
                        CARD);

        assertThat(
                        jdbc.update(
                                "INSERT INTO bank_row_answers (id, household_id, transaction_id,"
                                        + " answer) VALUES (gen_random_uuid(), ?, ?, 'OUTSIDE')",
                                DEMO,
                                row))
                .isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bank_row_answers (id, household_id,"
                                                + " transaction_id, answer) VALUES"
                                                + " (gen_random_uuid(), ?, ?, 'MAYBE')",
                                        DEMO,
                                        row))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bank_auto_pairs (id, household_id,"
                                                + " transfer_group_id, out_transaction_id,"
                                                + " in_transaction_id) VALUES (gen_random_uuid(),"
                                                + " ?, gen_random_uuid(), ?, ?)",
                                        DEMO,
                                        row,
                                        row))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("DELETE FROM bank_row_answers");
    }

    private static java.math.BigDecimal balance(JdbcTemplate jdbc, UUID account) {
        return jdbc.queryForObject(
                "SELECT a.opening_balance + coalesce(sum(t.amount), 0) FROM accounts a"
                        + " LEFT JOIN transactions t ON t.account_id = a.id"
                        + " WHERE a.id = ? GROUP BY a.opening_balance",
                java.math.BigDecimal.class,
                account);
    }
}
