package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.networth.service.NetWorthHistoryJob;
import com.budgetowl.networth.service.NetWorthHistoryService;
import com.budgetowl.networth.service.NetWorthHistoryView;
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
 * An existing install upgrading across {@code V47} (docs/features/net-worth-history.md, "Upgrade"):
 * the migration marks every household for a full rebuild, the first run of the job is the backfill,
 * and the history endpoint then returns a line back to where history starts.
 *
 * <p>The database is migrated to {@code V23}, given a household with an account, transactions and
 * the demo household's debts as an instance from before net worth history held them, and then
 * upgraded through every later migration by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NetWorthHistoryUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "23");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance,"
                            + " created_at) VALUES (?, ?, 'Checking', 'CHECKING', 'USD', 2480.15, ?)",
                    CHECKING,
                    DEMO,
                    TODAY.minusDays(90).atStartOfDay().atOffset(ZoneOffset.UTC));
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, 1000.00)",
                    DEMO,
                    CHECKING,
                    TODAY.minusDays(45));
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, -250.00)",
                    DEMO,
                    CHECKING,
                    TODAY.minusDays(10));
            PayoffPlanExtraUpgradeIT.debt(
                    owner,
                    DEMO,
                    "Visa",
                    "CREDIT_CARD",
                    "USD",
                    "22.900",
                    "185.00",
                    "6180.00",
                    TODAY.minusDays(60));
            PayoffPlanExtraUpgradeIT.debt(
                    owner,
                    DEMO,
                    "Car loan",
                    "INSTALLMENT",
                    "USD",
                    "6.400",
                    "342.00",
                    "10650.00",
                    TODAY.minusDays(30));
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V23 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private NetWorthHistoryJob job;
    @Autowired private NetWorthHistoryService history;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void an_existing_household_is_marked_then_backfilled_by_the_first_run_and_served() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // After the migration, before the job: one mark, rebuild everything, and nothing else
        // moved.
        List<Map<String, Object>> marks =
                jdbc.queryForList("SELECT household_id, from_day FROM net_worth_dirty");
        assertThat(marks).hasSize(1);
        assertThat(marks.getFirst().get("household_id")).isEqualTo(DEMO);
        assertThat(marks.getFirst().get("from_day")).as("null: rebuild everything").isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM net_worth_points", Long.class))
                .isZero();
        // One kept anchor per existing debt, from its current anchor, and the debts untouched.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_anchors", Long.class))
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_anchors a JOIN debts d ON d.id = a.debt_id"
                                        + " WHERE a.anchor_date = d.anchor_date"
                                        + " AND a.balance = d.anchor_balance",
                                Long.class))
                .isEqualTo(2L);

        // The first run is the backfill.
        int rebuilt = job.rebuildStale();
        assertThat(rebuilt).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM net_worth_dirty", Long.class))
                .as("the mark is cleared")
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM net_worth_points WHERE household_id = ?",
                                Long.class,
                                DEMO))
                .as("from the car loan's anchor to yesterday")
                .isEqualTo(30L);

        // And the endpoint serves it: where history starts is the latest first known day held.
        NetWorthHistoryView line = history.history(OWNER, "3m");
        assertThat(line.startsOn()).isEqualTo(TODAY.minusDays(30));
        assertThat(line.startsWith().name()).isEqualTo("Car loan");
        assertThat(line.points().getFirst().day()).isEqualTo(TODAY.minusDays(30));
        assertThat(line.points().getLast().day()).isEqualTo(TODAY);
        assertThat(line.points()).hasSize(31);
        // 2480.15 + 1000 - 250 in the account, on the day the 250 left it and since.
        assertThat(line.points().getLast().accounts()).isEqualByComparingTo("3230.15");
        assertThat(line.points().getFirst().accounts()).isEqualByComparingTo("3480.15");
        assertThat(history.history(OWNER, "all").points().getLast().day()).isEqualTo(TODAY);
    }
}
