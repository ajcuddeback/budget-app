package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.rule.service.RuleService;
import com.budgetowl.rule.service.RuleViews.RuleView;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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
 * An existing install upgrading across {@code V81} and {@code V82} (#97, #98): every payee rule
 * becomes a rule unchanged, in the order the categories page listed them, no row in the ledger
 * changes, and the rows the previous release writes still go in.
 *
 * <p>Migrated to {@code V76}, the last before this release's, given a household shaped like the
 * demo one (two payees with check-in rules, uncategorised and categorised rows), then upgraded by
 * the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RulesUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID DINING = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID FOOD = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID ZED = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID BLUE = UUID.fromString("00000000-0000-0000-0000-0000000000e2");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "76");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Checking', 'CHECKING', 'USD', 1200)",
                    CHECKING,
                    DEMO);
            category(owner, DINING, "Eating Out");
            category(owner, FOOD, "Groceries");
            payee(owner, ZED, "ZED MARKET");
            payee(owner, BLUE, "SQ *BLUE BOTTLE");
            rule(owner, ZED, FOOD);
            rule(owner, BLUE, DINING);
            row(owner, BLUE, null, "-4.5000");
            row(owner, ZED, FOOD, "-62.0000");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V76 database", e);
        }
    }

    private static void category(Connection owner, UUID id, String name) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO categories (id, household_id, name, kind) VALUES (?, ?, ?, 'EXPENSE')",
                id,
                DEMO,
                name);
    }

    private static void payee(Connection owner, UUID id, String name) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO payees (id, household_id, name) VALUES (?, ?, ?)",
                id,
                DEMO,
                name);
    }

    private static void rule(Connection owner, UUID payee, UUID category) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO payee_rules (id, household_id, payee_id, category_id, created_by)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?)",
                DEMO,
                payee,
                category,
                OWNER);
    }

    private static void row(Connection owner, UUID payee, UUID category, String amount)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " payee_id, category_id)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?::numeric, 'CLEARED', ?, ?)",
                DEMO,
                CHECKING,
                TODAY.minusDays(3),
                amount,
                payee,
                category);
    }

    @Autowired private RuleService rules;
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
    void every_payee_rule_is_a_rule_unchanged_in_the_old_lists_order() {
        List<RuleView> listed = rules.list(OWNER);

        assertThat(listed).hasSize(2);
        assertThat(listed.get(0).matchText()).isEqualTo("SQ *BLUE BOTTLE");
        assertThat(listed.get(0).categoryId()).isEqualTo(DINING);
        assertThat(listed.get(0).payeeId()).isEqualTo(BLUE);
        assertThat(listed.get(1).matchText()).isEqualTo("ZED MARKET");
        assertThat(listed).allSatisfy(rule -> assertThat(rule.renameTo()).isNull());
        assertThat(listed.get(0).position()).isLessThan(listed.get(1).position());
    }

    @Test
    void nothing_in_the_ledger_is_refiled_and_nothing_is_dismissed() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE category_id IS NULL",
                                Long.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM rule_runs", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recurring_dismissals", Long.class))
                .isZero();
    }

    @Test
    void the_rule_the_previous_release_writes_still_goes_in() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID payee = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO payees (id, household_id, name) VALUES (?, ?, 'NEW PAYEE')",
                payee,
                DEMO);

        int written =
                jdbc.update(
                        "INSERT INTO payee_rules (id, household_id, payee_id, category_id)"
                                + " VALUES (gen_random_uuid(), ?, ?, ?)",
                        DEMO,
                        payee,
                        FOOD);

        assertThat(written).isEqualTo(1);
    }
}
