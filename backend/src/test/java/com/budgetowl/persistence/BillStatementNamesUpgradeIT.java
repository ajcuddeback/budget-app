package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V91} (#163, ADR-0083): every charge rule it had (the
 * check-in's <i>Always</i> and "Looks like a bill"'s links) is carried over as an "is exactly"
 * statement name for its bill and account, the rules themselves are untouched, and nothing in the
 * ledger changes or is decided.
 *
 * <p>The database is migrated to {@code V83} and given the demo household's bills as the previous
 * release stored them: Phone and Cleaner paid from Everyday Checking, each with a charge rule, and
 * August's Phone bill paid with the charge an import brought in. The application then starts and
 * Flyway applies {@code V91}.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class BillStatementNamesUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID PHONE = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID CLEANER = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID VODAFONE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID MARIA = UUID.fromString("00000000-0000-0000-0000-0000000000f2");
    private static final UUID PHONE_RULE = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID CLEANER_RULE =
            UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID CHARGE = UUID.fromString("00000000-0000-0000-0000-000000000011");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "83");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Everyday Checking', 'CHECKING',"
                            + " 'USD', 1641.75)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO payees (id, household_id, name) VALUES (?, ?, 'VODAFONE UK'),"
                            + " (?, ?, '  Maria Cleaning  ')",
                    VODAFONE,
                    DEMO,
                    MARIA,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                            + " day_of_month, paid_from_account_id) VALUES"
                            + " (?, ?, 'Phone', 45.0000, 'MONTHLY', 12, ?),"
                            + " (?, ?, 'Cleaner', 40.0000, 'MONTHLY', 17, ?)",
                    PHONE,
                    DEMO,
                    CHECKING,
                    CLEANER,
                    DEMO,
                    CHECKING);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " payee_id) VALUES (?, ?, ?, DATE '2026-08-12', -45.0000, ?)",
                    CHARGE,
                    DEMO,
                    CHECKING,
                    VODAFONE);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                            + " expected_amount, status, actual_amount, paid_date, transaction_id,"
                            + " status_source) VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-01',"
                            + " DATE '2026-08-12', 45.0000, 'PAID', 45.0000, DATE '2026-08-12', ?,"
                            + " 'AUTO_MATCHED')",
                    DEMO,
                    PHONE,
                    CHARGE);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id,"
                            + " created_by) VALUES (?, ?, ?, ?, ?, ?), (?, ?, ?, ?, ?, ?)",
                    PHONE_RULE,
                    DEMO,
                    PHONE,
                    VODAFONE,
                    CHECKING,
                    OWNER,
                    CLEANER_RULE,
                    DEMO,
                    CLEANER,
                    MARIA,
                    CHECKING,
                    OWNER);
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
    @Order(1)
    void every_charge_rule_is_a_statement_name_of_its_bill_in_its_account() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        List<Map<String, Object>> names =
                jdbc.queryForList(
                        "SELECT bill_id, match_kind, match_text, account_id, charge_rule_id,"
                                + " created_by FROM bill_statement_names ORDER BY match_text");

        assertThat(names).hasSize(2);
        assertThat(names.get(0))
                .containsEntry("bill_id", CLEANER)
                .containsEntry("match_kind", "EXACT")
                .containsEntry("match_text", "Maria Cleaning")
                .containsEntry("account_id", CHECKING)
                .containsEntry("charge_rule_id", CLEANER_RULE)
                .containsEntry("created_by", OWNER);
        assertThat(names.get(1))
                .containsEntry("bill_id", PHONE)
                .containsEntry("match_text", "VODAFONE UK")
                .containsEntry("charge_rule_id", PHONE_RULE);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '91'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    @Order(2)
    void the_charge_rules_and_the_ledger_are_exactly_as_they_were_and_nothing_is_decided() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM charge_rules", Long.class))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT opening_balance + coalesce((SELECT sum(amount) FROM"
                                        + " transactions WHERE account_id = a.id), 0) FROM accounts a"
                                        + " WHERE id = ?",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("1596.75");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?",
                                UUID.class,
                                PHONE))
                .isEqualTo(CHARGE);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bill_match_outcomes", Long.class))
                .as("no row written before the upgrade is decided")
                .isZero();
    }

    @Test
    @Order(3)
    void removing_a_carried_over_charge_rule_takes_its_statement_name_with_it() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        jdbc.update("DELETE FROM charge_rules WHERE id = ?", CLEANER_RULE);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_statement_names WHERE bill_id = ?",
                                Long.class,
                                CLEANER))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bill_statement_names", Long.class))
                .isEqualTo(1);
    }
}
