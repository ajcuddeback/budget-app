package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.service.Comparison;
import com.budgetowl.planner.service.ComparisonService;
import com.budgetowl.planner.service.PlannerService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * An instance upgrading across {@code V55} (ADR-0061, docs/features/planner.md, #54): nothing moves
 * until somebody makes a scenario.
 *
 * <p>The database is migrated to {@code V46} and given the demo household as an instance from
 * before the planner held it (a Visa, a car loan and a student loan, logged payments, a plan with
 * an extra and two snapshots), taken through {@code V52} by Flyway, and {@code V53} to {@code V55}
 * are applied by the application's own start-up on a clock fixed in the middle of August 2026.
 *
 * <p>{@link #EXPECTED} is the budget <b>recorded from the release before the planner</b> on exactly
 * this data ({@code PlannedExtrasUpgradeIT} pins the same lines). Nothing here is computed by the
 * code under test, so a figure that moved on upgrade fails whichever side moved it.
 *
 * <p>One figure moved on purpose: {@code owed}. Since 0.8.1 (#176, G9) an estimated balance counts
 * the minimum as paid in every month since the anchor with no logged payment, including months
 * before the last payment, so the car loan's unlogged June and July and the Visa's unlogged June
 * now come off: 25795.23 became 25147.09. The owner accepted this as a correction. Every other
 * figure is still the recorded one.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlannerUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String EXPECTED =
            String.join(
                    "\n",
                    new String[] {
                        "budget 2026-08 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900",
                        "budget 2026-09 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900",
                        "budget 2026-12 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900",
                        "budget 2027-01 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900"
                    });

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "46");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UUID visa =
                    debt(owner, "Visa", "CREDIT_CARD", "22.900", "185.00", "6180.00", "2026-05-01");
            UUID car =
                    debt(
                            owner,
                            "Car loan",
                            "INSTALLMENT",
                            "6.490",
                            "342.00",
                            "10650.00",
                            "2026-05-01");
            debt(owner, "Student loan", "INSTALLMENT", "4.500", "118.00", "9650.00", "2026-08-01");
            payment(owner, visa, "2026-07-10", "445.00", "117.94", "327.06", "5852.94");
            payment(owner, visa, "2026-08-12", "185.00", "111.69", "73.31", "5779.63");
            payment(owner, car, "2026-08-05", "342.00", "57.60", "284.40", "10365.60");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO payoff_plans (id, household_id, strategy, monthly_amount,"
                            + " extra_amount) VALUES (gen_random_uuid(), ?, 'AVALANCHE', 905.00,"
                            + " 260.00)",
                    DEMO);
            for (String[] snapshot :
                    new String[][] {
                        {"AVALANCHE", "905.00", "2026-05-10T09:00:00Z"},
                        {"SNOWBALL", "905.00", "2026-07-01T09:00:00Z"}
                    }) {
                UpgradeDatabase.update(
                        owner,
                        "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                                + " monthly_amount, currency)"
                                + " VALUES (gen_random_uuid(), ?, ?::timestamptz, ?, ?::numeric,"
                                + " 'USD')",
                        DEMO,
                        snapshot[2],
                        snapshot[0],
                        snapshot[1]);
            }
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V46 database", e);
        }
        // The release before the planner: everything up to V52 as it shipped.
        UpgradeDatabase.migrate(POSTGRES, "52");
    }

    private static UUID debt(
            Connection owner,
            String name,
            String kind,
            String apr,
            String minimum,
            String balance,
            String anchoredOn)
            throws SQLException {
        UUID id = UUID.randomUUID();
        UpgradeDatabase.update(
                owner,
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, ?, ?, ?, 'USD', ?::numeric, ?::numeric, ?::numeric,"
                        + " ?::date, 'CONFIRMED')",
                id,
                DEMO,
                name,
                kind,
                "CREDIT_CARD".equals(kind) ? "CREDIT_CARD" : "CAR_LOAN",
                apr,
                minimum,
                balance,
                anchoredOn);
        return id;
    }

    private static void payment(
            Connection owner,
            UUID debt,
            String on,
            String amount,
            String interest,
            String principal,
            String after)
            throws SQLException {
        UpgradeDatabase.update(
                owner,
                "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                        + " interest, principal, balance_after, provenance)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::date, ?::numeric, ?::numeric,"
                        + " ?::numeric, ?::numeric, 'USER_LOGGED')",
                DEMO,
                debt,
                on,
                amount,
                interest,
                principal,
                after);
    }

    /** The middle of August 2026, so the months compared are always within the horizon. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private PeriodSummaryService periods;
    @Autowired private PlannerService planner;
    @Autowired private ComparisonService comparisons;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_budget_is_what_it_was_before_the_planner_existed() {
        List<String> lines = new ArrayList<>();
        for (String period : List.of("2026-08", "2026-09", "2026-12", "2027-01")) {
            PeriodSummary summary = periods.summarise(OWNER, YearMonth.parse(period));
            lines.add(
                    "budget "
                            + period
                            + " left="
                            + summary.left().amount()
                            + " committed="
                            + summary.committed().amount()
                            + " debtPayments="
                            + summary.debtPayments().amount()
                            + " extra="
                            + (summary.debtPlanExtra() == null
                                    ? null
                                    : summary.debtPlanExtra().amount())
                            + " owed="
                            + summary.owed().amount());
        }

        assertThat(String.join("\n", lines)).isEqualTo(EXPECTED);
    }

    @Test
    void the_new_tables_are_empty_and_what_existed_is_untouched() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenarios", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payoff_plans", Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payoff_plan_snapshots", Long.class))
                .isEqualTo(2L);
    }

    @Test
    void
            an_empty_scenario_on_the_upgraded_data_is_the_real_budget_and_an_extra_moves_it_by_the_extra() {
        UUID scenario = planner.create(OWNER, "Upgrade check", null).id();
        for (String period : List.of("2026-08", "2026-09", "2026-12", "2027-01")) {
            YearMonth month = YearMonth.parse(period);
            Comparison compared = comparisons.compare(OWNER, scenario, month);
            PeriodSummary live = periods.summarise(OWNER, month);

            assertThat(compared.real().left()).isEqualTo(live.left());
            assertThat(compared.scenario().left()).isEqualTo(live.left());
            assertThat(compared.scenario().committed()).isEqualTo(live.committed());
        }

        planner.addChange(
                OWNER,
                scenario,
                new PlannerService.NewChange(
                        ChangeKind.EDIT,
                        TargetType.DEBT_PLAN,
                        null,
                        JSON.readTree("{\"extraAmount\":\"360.00\"}")));
        Comparison compared = comparisons.compare(OWNER, scenario, YearMonth.parse("2026-09"));

        // The plan's extra is 260 today; 360 is 100 more committed to debt (ADR-0052).
        assertThat(compared.difference().debtPayments().amount().toPlainString())
                .isEqualTo("100.0000");
        assertThat(compared.difference().left().amount().toPlainString()).isEqualTo("-100.0000");

        // Left as it was found: the other tests assert the new tables start empty.
        planner.delete(OWNER, scenario);
    }
}
