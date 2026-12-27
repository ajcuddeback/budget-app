package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PlanView;
import com.budgetowl.debt.service.ScheduleView;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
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

/**
 * An instance upgrading across {@code V50} (ADR-0057, docs/features/debt-plan.md, "Planned extra
 * payments and Pay extra", #68): nothing moves until somebody plans an extra.
 *
 * <p>The database is migrated to {@code V46} and given the demo household as an instance from
 * before the plan's history held it: a Visa, a car loan and a student loan, the payments logged
 * against two of them (one in the current month, which is what the first month of the projection
 * reads), a plan with an extra and two snapshots. It is then taken through {@code V49} by Flyway,
 * and {@code V50} is applied by the application's own start-up, on a clock fixed in the middle of
 * August 2026.
 *
 * <p>{@link #EXPECTED} is every figure of the plan, its schedules and the budget, <b>recorded from
 * the release before planned extras</b> on exactly this data. Nothing here is computed by the code
 * under test, so a figure that moved on upgrade fails whichever side moved it.
 *
 * <p>One figure moved on purpose: {@code owed}. Since 0.8.1 (#176, G9) an estimated balance counts
 * the minimum as paid in every month since the anchor with no logged payment, including months
 * before the last payment, so the car loan's unlogged June and July and the Visa's unlogged June
 * now come off: 25795.23 became 25147.09. The owner accepted this as a correction. The plan,
 * strategy, rung and schedule lines are re-pinned to what follows from those lower starting
 * balances (less interest, the car loan clearing a month sooner); the budget lines' left,
 * committed, debtPayments and extra are still the recorded ones.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlannedExtrasUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private static final String EXPECTED =
            String.join(
                    "\n",
                    new String[] {
                        "plan AVALANCHE monthly=905.0000 extra=260.0000 minimums=645.0000 owed=25147.0900",
                        "group monthly=905.0000 surplus=260.0000 monthsSavedByExtra=16 interestSavedByExtra=2438.3700 USD",
                        "strategy AVALANCHE free=2029-03 interest=2413.3000 first=2027-11 points=33",
                        "strategy AVALANCHE free=2029-03 interest=2413.3000 first=2027-11 points=33",
                        "strategy SNOWBALL free=2029-03 interest=2460.6300 first=2027-11 points=33",
                        "strategy AVALANCHE free=2030-07 interest=4851.6700 first=2029-09 points=49",
                        "rung 1 Visa minimum=185.0000 extra=260.0000 clears=2027-11 interest=815.2600",
                        "rung 2 Car loan minimum=342.0000 extra=0.0000 clears=2028-06 interest=723.6700",
                        "rung 3 Student loan minimum=118.0000 extra=0.0000 clears=2029-03 interest=874.3700",
                        "schedule PLAN payoff=2027-11 paid=6520.1800 interest=815.2600 rows=e8226d0d/550",
                        "schedule PLAN payoff=2028-06 paid=10515.8400 interest=723.6700 rows=37eba7b7/795",
                        "schedule PLAN payoff=2029-03 paid=10524.3700 interest=874.3700 rows=777661e2/1110",
                        "budget 2026-08 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900",
                        "budget 2026-09 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900",
                        "budget 2026-12 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900",
                        "budget 2027-01 left=-905.0000 committed=905.0000 debtPayments=905.0000 extra=260.0000 owed=25147.0900"
                    });

    private static UUID visa;
    private static UUID car;
    private static UUID student;

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "46");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            visa = debt(owner, "Visa", "CREDIT_CARD", "22.900", "185.00", "6180.00", "2026-05-01");
            car =
                    debt(
                            owner,
                            "Car loan",
                            "INSTALLMENT",
                            "6.490",
                            "342.00",
                            "10650.00",
                            "2026-05-01");
            student =
                    debt(
                            owner,
                            "Student loan",
                            "INSTALLMENT",
                            "4.500",
                            "118.00",
                            "9650.00",
                            "2026-08-01");
            payment(owner, visa, "2026-07-10", "445.00", "117.94", "327.06", "5852.94");
            // This month, carrying the month's interest: month 1 of the projection is charged none.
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
        // The release before planned extras: V47, V48 and V49 as it shipped them.
        UpgradeDatabase.migrate(POSTGRES, "49");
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

    /** The middle of August 2026, so "December" is always ahead and the test never ages. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private PayoffPlanService plans;
    @Autowired private DebtService debts;
    @Autowired private PeriodSummaryService periods;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void every_figure_of_the_plan_its_schedules_and_the_budget_is_what_it_was() {
        assertThat(String.join("\n", figures())).isEqualTo(EXPECTED);
    }

    @Test
    void the_new_table_is_empty_and_what_existed_is_untouched_and_unlinked() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_planned_extras", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(3L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE planned_extra_id IS NOT"
                                        + " NULL OR planned_extra_part IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payoff_plan_snapshots", Long.class))
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM payoff_plan_snapshots WHERE cause = 'PLAN'",
                                Long.class))
                .as("every snapshot there was is a plan change, which is what it always was")
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE household_id = ?",
                                Long.class,
                                DEMO))
                .isEqualTo(3L);
    }

    /** Every figure the feature could move, as plain lines, in a fixed order. */
    private List<String> figures() {
        List<String> lines = new ArrayList<>();
        PlanView plan = plans.plan(OWNER);
        lines.add(
                "plan "
                        + plan.strategy()
                        + " monthly="
                        + plan.monthlyAmount().amount()
                        + " extra="
                        + plan.extraAmount().amount()
                        + " minimums="
                        + plan.minimums().amount()
                        + " owed="
                        + plan.groups().getFirst().owed().amount());
        PlanView.CurrencyGroup group = plan.groups().getFirst();
        lines.add(
                "group monthly="
                        + group.monthlyAmount().amount()
                        + " surplus="
                        + group.surplus().amount()
                        + " monthsSavedByExtra="
                        + group.monthsSavedByExtra()
                        + " interestSavedByExtra="
                        + group.interestSavedByExtra());
        for (PlanView.StrategyProjection projection :
                List.of(
                        group.selected(),
                        group.avalanche(),
                        group.snowball(),
                        group.minimumsOnly())) {
            if (projection == null) {
                lines.add("strategy none");
                continue;
            }
            lines.add(
                    "strategy "
                            + projection.strategy()
                            + " free="
                            + projection.debtFreeMonth()
                            + " interest="
                            + projection.totalInterest().amount()
                            + " first="
                            + projection.firstWinMonth()
                            + " points="
                            + projection.series().size());
        }
        for (PlanView.Rung rung : group.selected().rungs()) {
            lines.add(
                    "rung "
                            + rung.rung()
                            + " "
                            + rung.name()
                            + " minimum="
                            + rung.minimum().amount()
                            + " extra="
                            + rung.extra().amount()
                            + " clears="
                            + rung.payoffMonth()
                            + " interest="
                            + rung.totalInterest().amount());
        }
        for (UUID debt : List.of(visa, car, student)) {
            ScheduleView schedule = debts.schedule(OWNER, debt);
            StringBuilder rows = new StringBuilder();
            for (ScheduleView.Year year : schedule.years()) {
                for (var row : year.months()) {
                    rows.append(row.month())
                            .append(' ')
                            .append(row.amount().amount())
                            .append(' ')
                            .append(row.interest().amount())
                            .append(' ')
                            .append(row.balanceAfter().amount())
                            .append(';');
                }
            }
            lines.add(
                    "schedule "
                            + schedule.source()
                            + " payoff="
                            + schedule.payoffMonth()
                            + " paid="
                            + schedule.totalPaid().amount()
                            + " interest="
                            + schedule.totalInterest().amount()
                            + " rows="
                            + Integer.toHexString(rows.toString().hashCode())
                            + "/"
                            + rows.length());
        }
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
        return lines;
    }
}
