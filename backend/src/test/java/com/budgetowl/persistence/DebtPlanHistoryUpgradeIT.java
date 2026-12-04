package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.networth.service.DebtPlanHistoryService;
import com.budgetowl.networth.service.DebtPlanHistoryView;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
 * An existing install upgrading across {@code V48} (docs/features/debt-plan.md, "Actual progress
 * and the Today line", #73): the migration marks every household for a full rebuild, the first run
 * of the job is the backfill of {@code debt_plan_points}, and the history endpoint then serves it.
 *
 * <p>The database is migrated to {@code V46}, given a household with debts, payments and a plan
 * that has been changed twice as an instance from before net worth history held them, then taken
 * through {@code V47} (which keeps one anchor per debt and marks the household) and finally
 * upgraded through {@code V48} by the application's own start-up. Nothing that existed changes
 * meaning.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtPlanHistoryUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static UUID visa;
    private static UUID car;

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "46");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            visa = debt(owner, "Visa", "CREDIT_CARD", "22.900", "185.00", "6180.00", 60);
            car = debt(owner, "Car loan", "INSTALLMENT", "6.400", "342.00", "10650.00", 30);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                            + " interest, principal, balance_after, provenance)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, 445.00, 117.94, 327.06,"
                            + " 5852.94, 'USER_LOGGED')",
                    DEMO,
                    visa,
                    TODAY.minusDays(40));
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                            + " interest, principal, balance_after, provenance)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, 342.00, 56.80, 285.20,"
                            + " 10364.80, 'USER_LOGGED')",
                    DEMO,
                    car,
                    TODAY.minusDays(10));
            PayoffPlanExtraUpgradeIT.plan(owner, DEMO, "670.00");
            // The plan was set 45 days ago and changed 20 days ago.
            for (Object[] snapshot :
                    new Object[][] {
                        {"AVALANCHE", "670.00", TODAY.minusDays(45)},
                        {"SNOWBALL", "670.00", TODAY.minusDays(20)}
                    }) {
                PayoffPlanExtraUpgradeIT.update(
                        owner,
                        "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                                + " monthly_amount, currency)"
                                + " VALUES (gen_random_uuid(), ?, ?::timestamptz, ?, ?::numeric,"
                                + " 'USD')",
                        DEMO,
                        snapshot[2] + "T09:00:00Z",
                        snapshot[0],
                        snapshot[1]);
            }
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V46 database", e);
        }
        // V47 as the previous release shipped it: it keeps one anchor per debt and marks the
        // household for the rebuild that the job never got to run.
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "47");
    }

    /** A debt as V46 holds it: with its type, which the helper written for V23 does not set. */
    private static UUID debt(
            Connection owner,
            String name,
            String kind,
            String apr,
            String minimum,
            String balance,
            int anchoredDaysAgo)
            throws SQLException {
        UUID id = UUID.randomUUID();
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, ?, ?, ?, 'USD', ?::numeric, ?::numeric, ?::numeric, ?,"
                        + " 'CONFIRMED')",
                id,
                DEMO,
                name,
                kind,
                "CREDIT_CARD".equals(kind) ? "CREDIT_CARD" : "CAR_LOAN",
                apr,
                minimum,
                balance,
                TODAY.minusDays(anchoredDaysAgo));
        return id;
    }

    @Autowired private DataSource dataSource;
    @Autowired private NetWorthHistoryJob job;
    @Autowired private DebtPlanHistoryService history;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void an_existing_plan_is_marked_then_backfilled_by_the_first_run_and_served() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // After the migration, before the job: the new tables are empty, one mark says rebuild
        // everything, and what was there is exactly as it was.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_plan_points", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_plan_starts", Long.class))
                .isZero();
        List<Map<String, Object>> marks =
                jdbc.queryForList("SELECT household_id, from_day FROM net_worth_dirty");
        assertThat(marks).hasSize(1);
        assertThat(marks.getFirst().get("household_id")).isEqualTo(DEMO);
        assertThat(marks.getFirst().get("from_day")).as("null: rebuild everything").isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payoff_plan_snapshots", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_anchors", Long.class))
                .as("one kept anchor per existing debt, as V47 wrote them")
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_anchors WHERE source = 'PAST_STATEMENT'",
                                Long.class))
                .isZero();

        // The first run is the backfill.
        assertThat(job.rebuildStale()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM net_worth_dirty", Long.class))
                .as("the mark is cleared")
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT starts_on FROM debt_plan_starts WHERE household_id = ?",
                                LocalDate.class,
                                DEMO))
                .as("the plan began 45 days ago and the debts are older")
                .isEqualTo(TODAY.minusDays(30));
        // The later of the plan (45 days ago) and the car loan (30 days ago) is the car loan.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT part FROM debt_plan_starts WHERE household_id = ?",
                                String.class,
                                DEMO))
                .isEqualTo("DEBT");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_plan_points WHERE household_id = ?"
                                        + " AND currency = 'USD'",
                                Long.class,
                                DEMO))
                .as("every day from the car loan's anchor to yesterday")
                .isEqualTo(30L);

        // And the endpoint serves it.
        DebtPlanHistoryView line = history.history(OWNER, "all");
        assertThat(line.currency()).isEqualTo("USD");
        assertThat(line.startsOn()).isEqualTo(TODAY.minusDays(30));
        assertThat(line.startsWith().name()).isEqualTo("Car loan");
        assertThat(line.points().getFirst().day()).isEqualTo(TODAY.minusDays(30));
        assertThat(line.points().getLast().day()).isEqualTo(TODAY);
        assertThat(line.points()).hasSize(31);
        assertThat(line.milestones())
                .singleElement()
                .satisfies(
                        milestone -> {
                            assertThat(milestone.kind())
                                    .isEqualTo(DebtPlanHistoryView.Kind.PLAN_CHANGED);
                            assertThat(milestone.strategy()).isEqualTo("SNOWBALL");
                            assertThat(milestone.previousStrategy()).isEqualTo("AVALANCHE");
                            assertThat(milestone.day()).isEqualTo(TODAY.minusDays(20));
                        });
        assertThat(line.paidByMonth()).isNotNull();
        // Nothing the previous release held moved: the anchors are still the only ones.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_anchors", Long.class))
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT anchor_balance FROM debts WHERE id = ?",
                                java.math.BigDecimal.class,
                                visa))
                .isEqualByComparingTo("6180.00");
    }
}
