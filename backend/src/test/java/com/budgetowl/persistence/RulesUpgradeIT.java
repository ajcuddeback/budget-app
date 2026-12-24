package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.checkin.service.CheckInService;
import com.budgetowl.checkin.service.CheckInViews.Page;
import com.budgetowl.checkin.service.CheckInViews.PayeeRuleView;
import com.budgetowl.checkin.service.CheckInViews.WeekView;
import com.budgetowl.checkin.service.PayeeRuleService;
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
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID BILLS = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
    private static final UUID UTILITIES = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
    private static final UUID WEDDING = UUID.fromString("00000000-0000-0000-0000-0000000000d5");
    private static final UUID ZED = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID BLUE = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID METRO = UUID.fromString("00000000-0000-0000-0000-0000000000e3");
    private static final UUID BAKERY = UUID.fromString("00000000-0000-0000-0000-0000000000e4");
    private static final UUID RULE_ZED = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID RULE_BLUE = UUID.fromString("00000000-0000-0000-0000-0000000000f2");
    private static final UUID RULE_METRO = UUID.fromString("00000000-0000-0000-0000-0000000000f3");
    private static final UUID RULE_BAKERY = UUID.fromString("00000000-0000-0000-0000-0000000000f4");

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
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Travel Card', 'CREDIT_CARD', 'USD', -215.24)",
                    CARD,
                    DEMO);
            category(owner, DINING, "Eating Out");
            category(owner, FOOD, "Groceries");
            category(owner, BILLS, "Bills");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO categories (id, household_id, name, kind, parent_id)"
                            + " VALUES (?, ?, 'Utilities', 'EXPENSE', ?)",
                    UTILITIES,
                    DEMO,
                    BILLS);
            category(owner, WEDDING, "Wedding");
            PayoffPlanExtraUpgradeIT.update(
                    owner, "UPDATE categories SET archived = true WHERE id = ?", WEDDING);
            payee(owner, ZED, "ZED MARKET");
            payee(owner, BLUE, "SQ *BLUE BOTTLE");
            payee(owner, METRO, "Metro Power");
            payee(owner, BAKERY, "Corner Bakery");
            rule(owner, RULE_ZED, ZED, FOOD);
            rule(owner, RULE_BLUE, BLUE, DINING);
            rule(owner, RULE_METRO, METRO, UTILITIES);
            rule(owner, RULE_BAKERY, BAKERY, WEDDING);
            // Today, so the current check-in's Categorize step sees it.
            row(owner, CHECKING, BLUE, null, "-4.5000", TODAY);
            row(owner, CHECKING, ZED, FOOD, "-62.0000", TODAY.minusDays(3));
            row(owner, CARD, METRO, UTILITIES, "-88.4000", TODAY.minusDays(10));
            row(owner, CARD, null, null, "-12.0000", TODAY.minusDays(1));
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

    private static void rule(Connection owner, UUID id, UUID payee, UUID category)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO payee_rules (id, household_id, payee_id, category_id, created_by)"
                        + " VALUES (?, ?, ?, ?, ?)",
                id,
                DEMO,
                payee,
                category,
                OWNER);
    }

    private static void row(
            Connection owner,
            UUID account,
            UUID payee,
            UUID category,
            String amount,
            LocalDate date)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " payee_id, category_id)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?::numeric, 'CLEARED', ?, ?)",
                DEMO,
                account,
                date,
                amount,
                payee,
                category);
    }

    @Autowired private RuleService rules;
    @Autowired private PayeeRuleService payeeRules;
    @Autowired private CheckInService checkIns;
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

        assertThat(listed)
                .extracting(RuleView::matchText)
                .containsExactly("Corner Bakery", "Metro Power", "SQ *BLUE BOTTLE", "ZED MARKET");
        assertThat(listed)
                .extracting(RuleView::id)
                .containsExactly(RULE_BAKERY, RULE_METRO, RULE_BLUE, RULE_ZED);
        assertThat(listed).extracting(RuleView::payeeId).containsExactly(BAKERY, METRO, BLUE, ZED);
        assertThat(listed)
                .allSatisfy(
                        rule -> {
                            assertThat(rule.matchKind()).isEqualTo(RuleMatchKind.EXACT);
                            assertThat(rule.renameTo()).isNull();
                            assertThat(rule.accountId()).isNull();
                        });
        assertThat(listed.get(0).categoryArchived()).isTrue();
    }

    @Test
    void the_old_phones_payee_rule_list_reads_as_it_did() {
        Page<PayeeRuleView> page = payeeRules.list(OWNER, 0, 200);

        assertThat(page.totalElements()).isEqualTo(4);
        assertThat(page.content())
                .containsExactly(
                        new PayeeRuleView(
                                RULE_BAKERY, BAKERY, "Corner Bakery", WEDDING, "Wedding", true),
                        new PayeeRuleView(
                                RULE_METRO, METRO, "Metro Power", UTILITIES, "Utilities", false),
                        new PayeeRuleView(
                                RULE_BLUE, BLUE, "SQ *BLUE BOTTLE", DINING, "Eating Out", false),
                        new PayeeRuleView(RULE_ZED, ZED, "ZED MARKET", FOOD, "Groceries", false));
    }

    @Test
    void a_check_in_still_pre_answers_from_a_carried_over_rule() {
        WeekView week = checkIns.current(OWNER);

        assertThat(week.byRule().categorized())
                .as("today's SQ *BLUE BOTTLE row is placed by its carried-over rule")
                .isEqualTo(1);
    }

    @Test
    void nothing_in_the_ledger_is_refiled_and_nothing_is_dismissed() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE category_id IS NULL",
                                Long.class))
                .isEqualTo(2);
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
