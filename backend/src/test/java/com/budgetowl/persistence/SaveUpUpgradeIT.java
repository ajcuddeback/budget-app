package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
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
 * An instance upgrading across {@code V103} and {@code V104} (#212, ADR-0093): saving up for a bill
 * adds nullable columns to goals and bill occurrences, re-creates the goal-name index, and widens
 * the check-in answers' CHECKs, and changes no row. No goal becomes a fund, no payment gains a fund
 * figure, and every figure is unchanged to the cent, the goals term included: the demo's goal has a
 * plan and contributions, so the {@code billId is null} filter is proven against figures that are
 * not zero.
 *
 * <p>The database is migrated to {@code V102}, the release before, and given the demo household's
 * plan as {@code tools/ui/fixtures/demo-data.ts} shapes it: a monthly salary and a fortnightly
 * night job, monthly rent, a yearly insurance bill, an irregular vet bill paid once in August, and
 * a one-time car registration. The application then starts on a clock in the middle of August 2026
 * and Flyway applies {@code V102}. August's figures are worked by hand here, not by the code under
 * test: income 2,620 (salary) + 1,600 (the job's 14th and 28th) = 4,220; bills 900 (rent) + 600
 * (insurance) + 84.50 (the vet, paid) + 180 (registration) = 1,764.50. The demo's "Japan trip" goal
 * is kept in no account, plans $150 a month and had $200 set aside in August, so it counts 200.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SaveUpUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID VET = UUID.fromString("00000000-0000-0000-0000-0000000000f3");
    private static final UUID JAPAN = UUID.fromString("00000000-0000-0000-0000-0000000000f4");
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);
    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "102");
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
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO goals (id, household_id, name, currency, target_amount,"
                            + " starting_amount) VALUES (?, ?, 'Japan trip', 'USD', 4000, 0)",
                    JAPAN,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO goal_contribution_steps (id, household_id, goal_id, from_period,"
                            + " monthly_amount) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-01-01', 150)",
                    DEMO,
                    JAPAN);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO goal_contributions (id, household_id, goal_id, contributed_on,"
                            + " period, amount, provenance) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-05', DATE '2026-08-01', 200, 'USER_LOGGED')",
                    DEMO,
                    JAPAN);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V102 database", e);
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
        assertThat(august.goalsSetAside().amount()).isEqualByComparingTo("200");
        assertThat(august.left().amount()).isEqualByComparingTo("2255.50");

        PeriodSummary september = summaries.summarise(OWNER, SEPTEMBER);
        assertThat(september.income().amount()).isEqualByComparingTo("4220.00");
        assertThat(september.bills().amount()).isEqualByComparingTo("900.00");
        // No bill saves up.
        for (BillView bill : bills.list(OWNER, AUGUST, false).bills()) {
            assertThat(bill.saveUp()).isNull();
        }
    }

    @Test
    void no_goal_becomes_a_fund_and_no_payment_gains_a_fund_figure() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM goals WHERE bill_id IS NOT NULL"
                                        + " OR saving_from IS NOT NULL OR saving_until IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM goals", Long.class)).isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE fund_covered IS NOT"
                                        + " NULL OR fund_move_transaction_id IS NOT NULL"
                                        + " OR fund_move_recorded",
                                Long.class))
                .isZero();
    }

    @Test
    void the_goal_name_index_keeps_the_same_goals_unique_and_a_fund_needs_its_month() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO goals (id, household_id, name, currency,"
                                                + " target_amount, starting_amount) VALUES"
                                                + " (gen_random_uuid(), ?, 'japan TRIP', 'USD',"
                                                + " 100, 0)",
                                        DEMO))
                .isInstanceOf(DataIntegrityViolationException.class);
        // A bill id without its first month, or a month that is not the 1st, is refused.
        UUID bill =
                jdbc.queryForObject("SELECT id FROM bills WHERE name = 'Insurance'", UUID.class);
        List<String> refused =
                List.of(
                        "INSERT INTO goals (id, household_id, name, currency, target_amount,"
                                + " starting_amount, bill_id) VALUES (gen_random_uuid(), '%s',"
                                + " 'a', 'USD', 1, 0, '%s')",
                        "INSERT INTO goals (id, household_id, name, currency, target_amount,"
                                + " starting_amount, bill_id, saving_from) VALUES"
                                + " (gen_random_uuid(), '%s', 'b', 'USD', 1, 0, '%s',"
                                + " DATE '2026-08-02')");
        for (String sql : refused) {
            assertThatThrownBy(() -> jdbc.update(sql.formatted(DEMO, bill)))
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
