package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V102} (#210): every few months adds one nullable column and
 * widens the schedule constraints by one case, and changes no row.
 *
 * <p>The database is migrated to {@code V101}, the release before, and given the demo household's
 * plan as {@code tools/ui/fixtures/demo-data.ts} shapes it: a monthly salary and a fortnightly
 * night job, monthly rent, a yearly insurance bill, an irregular vet bill paid once in August, and
 * a one-time car registration. The application then starts on a clock in the middle of August 2026
 * and Flyway applies {@code V102}. August's figures are worked by hand here, not by the code under
 * test: income 2,620 (salary) + 1,600 (the job's 14th and 28th) = 4,220; bills 900 (rent) + 600
 * (insurance) + 84.50 (the vet, paid) + 180 (registration) = 1,764.50.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EveryFewMonthsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID VET = UUID.fromString("00000000-0000-0000-0000-0000000000f3");
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);
    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "101");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            income(owner, "Salary", "2620.0000", "'MONTHLY', 20, NULL, NULL, NULL");
            income(
                    owner,
                    "Night job",
                    "800.0000",
                    "'FORTNIGHTLY', NULL, NULL, 5, DATE '2026-07-31'");
            bill(owner, UUID.randomUUID(), "Rent", "900.0000", "'MONTHLY', 1, NULL, NULL, NULL");
            bill(owner, UUID.randomUUID(), "Insurance", "600.0000", "'YEARLY', 14, 8, NULL, NULL");
            bill(owner, VET, "Vet", "0.0000", "'IRREGULAR', NULL, NULL, NULL, NULL");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                            + " expected_amount, status, actual_amount, paid_date) VALUES"
                            + " (gen_random_uuid(), ?, ?, DATE '2026-08-01', DATE '2026-08-03',"
                            + " 0, 'PAID', 84.50, DATE '2026-08-03')",
                    DEMO,
                    VET);
            bill(
                    owner,
                    UUID.randomUUID(),
                    "Registration",
                    "180.0000",
                    "'ONE_TIME', NULL, NULL, NULL, DATE '2026-08-12'");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V101 database", e);
        }
    }

    /** The middle of August 2026, the month the figures are worked for. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private PeriodSummaryService summaries;
    @Autowired private BillService bills;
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
    void the_demo_households_august_and_september_are_what_they_were() {
        PeriodSummary august = summaries.summarise(OWNER, AUGUST);
        assertThat(august.income().amount()).isEqualByComparingTo("4220.00");
        assertThat(august.bills().amount()).isEqualByComparingTo("1764.50");
        assertThat(august.left().amount()).isEqualByComparingTo("2455.50");

        // September: the salary, the job's 11th and 25th; rent only.
        PeriodSummary september = summaries.summarise(OWNER, SEPTEMBER);
        assertThat(september.income().amount()).isEqualByComparingTo("4220.00");
        assertThat(september.bills().amount()).isEqualByComparingTo("900.00");
    }

    @Test
    void every_existing_row_keeps_its_schedule_and_has_no_month_count() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT schedule FROM bills WHERE name IN ('Insurance',"
                                        + " 'Registration', 'Rent', 'Vet') ORDER BY name",
                                String.class))
                .containsExactly("YEARLY", "ONE_TIME", "MONTHLY", "IRREGULAR");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bills WHERE every_months IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM income_sources WHERE every_months IS NOT"
                                        + " NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void the_irregular_bill_is_still_listed_and_its_august_payment_still_counts() {
        BillView vet =
                bills.list(OWNER, AUGUST, false).bills().stream()
                        .filter(view -> view.id().equals(VET))
                        .findFirst()
                        .orElseThrow();

        assertThat(vet.recurrence().kind()).isEqualTo(ScheduleKind.IRREGULAR);
        assertThat(vet.occurrences()).hasSize(1);
        assertThat(vet.occurrences().getFirst().actualAmount().amount())
                .isEqualByComparingTo("84.50");
    }

    @Test
    void an_every_few_months_row_needs_its_date_and_count_and_the_old_rules_still_hold() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.update(
                                "INSERT INTO bills (id, household_id, name, expected_amount,"
                                        + " schedule, anchor_date, every_months) VALUES"
                                        + " (gen_random_uuid(), ?, 'Water', 120,"
                                        + " 'EVERY_N_MONTHS', DATE '2026-09-04', 3)",
                                DEMO))
                .isEqualTo(1);
        assertThat(
                        jdbc.update(
                                "INSERT INTO income_sources (id, household_id, name, amount,"
                                        + " schedule, anchor_date, every_months) VALUES"
                                        + " (gen_random_uuid(), ?, 'Dividend', 50,"
                                        + " 'EVERY_N_MONTHS', DATE '2026-09-30', 6)",
                                DEMO))
                .isEqualTo(1);
        List<String> refused =
                List.of(
                        // No month count.
                        "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                                + " anchor_date) VALUES (gen_random_uuid(), '%s', 'a', 1,"
                                + " 'EVERY_N_MONTHS', DATE '2026-09-04')",
                        // No first due date.
                        "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                                + " every_months) VALUES (gen_random_uuid(), '%s', 'b', 1,"
                                + " 'EVERY_N_MONTHS', 3)",
                        // Twelve is yearly, one is monthly.
                        "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                                + " anchor_date, every_months) VALUES (gen_random_uuid(), '%s',"
                                + " 'c', 1, 'EVERY_N_MONTHS', DATE '2026-09-04', 12)",
                        "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                                + " anchor_date, every_months) VALUES (gen_random_uuid(), '%s',"
                                + " 'd', 1, 'EVERY_N_MONTHS', DATE '2026-09-04', 1)",
                        // A count on another kind.
                        "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                                + " day_of_month, every_months) VALUES (gen_random_uuid(), '%s',"
                                + " 'e', 1, 'MONTHLY', 4, 3)",
                        // A day of the month on the new kind.
                        "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                                + " anchor_date, every_months, day_of_month) VALUES"
                                + " (gen_random_uuid(), '%s', 'f', 1, 'EVERY_N_MONTHS',"
                                + " DATE '2026-09-04', 3, 4)",
                        // The old rule: a monthly row has no anchor date.
                        "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                                + " day_of_month, anchor_date) VALUES (gen_random_uuid(), '%s',"
                                + " 'g', 1, 'MONTHLY', 3, DATE '2026-08-12')");
        for (String sql : refused) {
            assertThatThrownBy(() -> jdbc.update(sql.formatted(DEMO)))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private static void income(Connection connection, String name, String amount, String schedule)
            throws SQLException {
        UUID id = UUID.randomUUID();
        UpgradeDatabase.update(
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
        UpgradeDatabase.update(
                connection,
                "INSERT INTO income_terms (id, household_id, income_source_id, pay_kind, amount)"
                        + " VALUES (gen_random_uuid(), ?, ?, 'FIXED', ?::numeric)",
                DEMO,
                id,
                amount);
    }

    private static void bill(
            Connection connection, UUID id, String name, String amount, String schedule)
            throws SQLException {
        UpgradeDatabase.update(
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
        UpgradeDatabase.update(
                connection,
                "INSERT INTO bill_terms (id, household_id, bill_id, expected_amount, amount_varies)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::numeric, false)",
                DEMO,
                id,
                amount);
    }
}
