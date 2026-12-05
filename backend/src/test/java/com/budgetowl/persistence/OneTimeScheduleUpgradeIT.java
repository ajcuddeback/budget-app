package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.List;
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
 * An instance upgrading across {@code V58} (#104): the one-time schedule widens the schedule
 * constraints by one case and changes no row.
 *
 * <p>The database is migrated to {@code V57} and given the demo household as the release before
 * stored it: a monthly salary and a fortnightly job, a monthly, a yearly and an irregular bill. The
 * application then starts and Flyway applies {@code V58}. August 2026's figures are worked by hand
 * here, not by the code under test: income 2,620 (salary) + 1,600 (the job's 14th and 28th), bills
 * 900 (rent) + 600 (insurance in August), the irregular bill projecting nothing.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OneTimeScheduleUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "57");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            income(owner, "Salary", "2620.0000", "'MONTHLY', 20, NULL, NULL, NULL");
            income(
                    owner,
                    "Night job",
                    "800.0000",
                    "'FORTNIGHTLY', NULL, NULL, 5, DATE '2026-07-31'");
            bill(owner, "Rent", "900.0000", "'MONTHLY', 1, NULL, NULL, NULL");
            bill(owner, "Insurance", "600.0000", "'YEARLY', 14, 8, NULL, NULL");
            bill(owner, "Vet", "0.0000", "'IRREGULAR', NULL, NULL, NULL, NULL");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V57 database", e);
        }
    }

    @Autowired private PeriodSummaryService summaries;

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
    void the_demo_households_august_is_what_it_was() {
        PeriodSummary august = summaries.summarise(OWNER, AUGUST);

        assertThat(august.income().amount()).isEqualByComparingTo("4220.00");
        assertThat(august.bills().amount()).isEqualByComparingTo("1500.00");
        assertThat(august.left().amount()).isEqualByComparingTo("2720.00");
    }

    @Test
    void no_existing_row_changed() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT schedule FROM income_sources WHERE name <> 'Bonus' ORDER BY name",
                                String.class))
                .containsExactly("FORTNIGHTLY", "MONTHLY");
        assertThat(
                        jdbc.queryForList(
                                "SELECT schedule FROM bills WHERE name <> 'Registration' ORDER BY name",
                                String.class))
                .containsExactly("YEARLY", "MONTHLY", "IRREGULAR");
    }

    @Test
    void a_one_time_row_needs_its_date_and_nothing_else_and_the_old_rules_still_hold() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.update(
                                "INSERT INTO bills (id, household_id, name, expected_amount,"
                                        + " schedule, anchor_date) VALUES (gen_random_uuid(), ?,"
                                        + " 'Registration', 180, 'ONE_TIME', DATE '2026-08-12')",
                                DEMO))
                .isEqualTo(1);
        assertThat(
                        jdbc.update(
                                "INSERT INTO income_sources (id, household_id, name, amount,"
                                        + " schedule, anchor_date) VALUES (gen_random_uuid(), ?,"
                                        + " 'Bonus', 500, 'ONE_TIME', DATE '2026-08-12')",
                                DEMO))
                .isEqualTo(1);
        List<String> refused =
                List.of(
                        // A one-time row with no date.
                        "INSERT INTO bills (id, household_id, name, expected_amount, schedule)"
                                + " VALUES (gen_random_uuid(), '%s', 'a', 1, 'ONE_TIME')",
                        // A one-time row carrying a day of the month.
                        "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                                + " anchor_date, day_of_month) VALUES (gen_random_uuid(), '%s',"
                                + " 'b', 1, 'ONE_TIME', DATE '2026-08-12', 3)",
                        // The old rule: a monthly row has no anchor date.
                        "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                                + " day_of_month, anchor_date) VALUES (gen_random_uuid(), '%s',"
                                + " 'c', 1, 'MONTHLY', 3, DATE '2026-08-12')",
                        // A schedule nobody defined.
                        "INSERT INTO income_sources (id, household_id, name, amount, schedule)"
                                + " VALUES (gen_random_uuid(), '%s', 'd', 1, 'DAILY')");
        for (String sql : refused) {
            assertThatThrownBy(() -> jdbc.update(sql.formatted(DEMO)))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private static void income(Connection connection, String name, String amount, String schedule)
            throws SQLException {
        UUID id = UUID.randomUUID();
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                        + " day_of_month, schedule_month, day_of_week, anchor_date)"
                        + " VALUES (?, ?, ?, ?::numeric, "
                        + schedule
                        + ")",
                id,
                DEMO,
                name,
                amount);
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO income_terms (id, household_id, income_source_id, pay_kind, amount)"
                        + " VALUES (gen_random_uuid(), ?, ?, 'FIXED', ?::numeric)",
                DEMO,
                id,
                amount);
    }

    private static void bill(Connection connection, String name, String amount, String schedule)
            throws SQLException {
        UUID id = UUID.randomUUID();
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                        + " day_of_month, schedule_month, day_of_week, anchor_date)"
                        + " VALUES (?, ?, ?, ?::numeric, "
                        + schedule
                        + ")",
                id,
                DEMO,
                name,
                amount);
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO bill_terms (id, household_id, bill_id, expected_amount, amount_varies)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::numeric, false)",
                DEMO,
                id,
                amount);
    }
}
