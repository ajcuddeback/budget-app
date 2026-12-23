package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.planner.service.Comparison;
import com.budgetowl.planner.service.ComparisonService;
import com.budgetowl.planner.service.PlannerService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V71} (#85, bills-and-income.md, "A bill ends on a date"):
 * every bill keeps no end date, every month reads as it did, and a scenario saved before dated bill
 * changes existed means what it meant.
 *
 * <p>The database is migrated to {@code V67}, the release before, and given the demo household's
 * bills as that release held them ({@code tools/ui/fixtures/demo-data.ts}): rent, which goes up
 * from September by a dated row, a weekly cleaner with two of August's four Fridays paid, an
 * irregular vet bill paid once, and a retired gym. A scenario holds one bill edit of the 0.6 shape,
 * an amount with no date. The application then starts on a clock fixed in the middle of August 2026
 * and Flyway applies {@code V71}.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillEndDateUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID RENT = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID CLEANER = UUID.fromString("00000000-0000-0000-0000-0000000000f2");
    private static final UUID VET = UUID.fromString("00000000-0000-0000-0000-0000000000f3");
    private static final UUID GYM = UUID.fromString("00000000-0000-0000-0000-0000000000f4");
    private static final UUID SCENARIO = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    private static final YearMonth AUGUST = YearMonth.of(2026, 8);
    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "67");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            bill(owner, RENT, "Rent", "1450.00", "'MONTHLY', 1, NULL", true);
            terms(owner, RENT, null, "1450.00");
            terms(owner, RENT, "2026-09-01", "1500.00");
            bill(owner, CLEANER, "Cleaner", "60.00", "'WEEKLY', NULL, 5", true);
            terms(owner, CLEANER, null, "60.00");
            paid(owner, CLEANER, "2026-08-07", "60.00");
            paid(owner, CLEANER, "2026-08-14", "60.00");
            bill(owner, VET, "Vet", "0.00", "'IRREGULAR', NULL, NULL", true);
            terms(owner, VET, null, "0.00");
            paid(owner, VET, "2026-08-03", "84.50");
            bill(owner, GYM, "Old gym", "45.00", "'MONTHLY', 10, NULL", false);
            terms(owner, GYM, null, "45.00");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO scenarios (id, household_id, name, created_by)"
                            + " VALUES (?, ?, 'Cheaper rent', ?)",
                    SCENARIO,
                    DEMO,
                    OWNER);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO scenario_changes (id, household_id, scenario_id, seq, kind,"
                            + " target_type, target_id, target_version, target_name, payload)"
                            + " VALUES (gen_random_uuid(), ?, ?, 1, 'EDIT', 'BILL', ?, 0, 'Rent',"
                            + " '{\"expectedAmount\":\"1400.00\"}'::jsonb)",
                    DEMO,
                    SCENARIO,
                    RENT);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V67 database", e);
        }
    }

    private static void bill(
            Connection owner, UUID id, String name, String amount, String schedule, boolean active)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, day_of_month,"
                        + " day_of_week, amount_varies, active) VALUES (?, ?, ?, ?::numeric, "
                        + schedule
                        + ", false, ?)",
                id,
                DEMO,
                name,
                amount,
                active);
    }

    private static void terms(Connection owner, UUID bill, String from, String amount)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bill_terms (id, household_id, bill_id, effective_from,"
                        + " expected_amount, amount_varies) VALUES (gen_random_uuid(), ?, ?,"
                        + " ?::date, ?::numeric, false)",
                DEMO,
                bill,
                from,
                amount);
    }

    private static void paid(Connection owner, UUID bill, String date, String amount)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                        + " expected_amount, status, actual_amount, paid_date)"
                        + " VALUES (gen_random_uuid(), ?, ?, date_trunc('month', ?::date)::date,"
                        + " ?::date, ?::numeric, 'PAID', ?::numeric, ?::date)",
                DEMO,
                bill,
                date,
                date,
                amount,
                amount,
                date);
    }

    /** The middle of August 2026, so the months compared are within the planner's horizon. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private BillService bills;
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
    void every_existing_bill_has_no_end_date_and_none_reads_as_ended() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills", Long.class)).isEqualTo(4L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bills WHERE end_date IS NOT NULL",
                                Long.class))
                .isZero();

        for (BillView bill : bills.list(OWNER, AUGUST, true).bills()) {
            assertThat(bill.endDate()).isNull();
            assertThat(bill.ended()).isFalse();
            assertThat(bill.occurrences()).noneMatch(OccurrenceView::afterEnd);
        }
    }

    @Test
    void august_and_september_read_exactly_as_they_did() {
        BillsForPeriod august = bills.list(OWNER, AUGUST, true);
        // Rent 1,450 + the cleaner's four Fridays at 60 (two paid) + the vet's 84.50; the retired
        // gym counts nothing.
        assertThat(august.total().amount()).isEqualByComparingTo("1774.50");
        assertThat(august.outstanding().amount()).isEqualByComparingTo("1570.00");
        assertThat(dueDates(august, CLEANER))
                .containsExactly("2026-08-07", "2026-08-14", "2026-08-21", "2026-08-28");

        BillsForPeriod september = bills.list(OWNER, SEPTEMBER, true);
        // The dated row still applies from its own date.
        assertThat(september.total().amount()).isEqualByComparingTo("1740.00");
    }

    @Test
    void a_scenario_amount_saved_without_a_date_still_replaces_the_whole_history() {
        Comparison september = comparisons.compare(OWNER, SCENARIO, SEPTEMBER);

        assertThat(september.real().billsExcludingDebts().amount()).isEqualByComparingTo("1740.00");
        assertThat(september.scenario().billsExcludingDebts().amount())
                .as("1,400 from the start, as a 0.6 scenario meant, not 1,500 from September")
                .isEqualByComparingTo("1640.00");
        assertThat(planner.get(OWNER, SCENARIO).changes()).hasSize(1);
    }

    private static List<String> dueDates(BillsForPeriod period, UUID bill) {
        return period.bills().stream()
                .filter(view -> view.id().equals(bill))
                .findFirst()
                .orElseThrow()
                .occurrences()
                .stream()
                .map(occurrence -> occurrence.dueDate().toString())
                .toList();
    }
}
