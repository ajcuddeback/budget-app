package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import tools.jackson.databind.json.JsonMapper;

/**
 * An instance upgrading across {@code V67} (#136, docs/features/planner.md): a scenario's changes
 * keep their meaning, and a goal becomes a target a scenario may hold.
 *
 * <p>The database is migrated to {@code V66}, the release before, and given the demo household as
 * that release held it: a goal with a monthly plan, and a scenario holding one change of each
 * target the old CHECK allowed (a bill edit, an income edit, an envelope edit and the debt plan's
 * extra). {@code V67} is then applied by the application's own start-up, on a clock fixed in the
 * middle of August 2026.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioGoalChangeUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID SCENARIO = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID GOAL = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** What each existing change was written as, by seq: the V66 release's rows. */
    private static final List<String> BEFORE =
            List.of(
                    "1 EDIT BILL v3 Rent {\"expectedAmount\": \"1500.00\"}",
                    "2 EDIT INCOME v1 Salary {\"amount\": \"3000.00\", \"effectiveFrom\": \"2026-09-01\"}",
                    "3 EDIT ENVELOPE v0 Groceries {\"amount\": \"500.00\"}",
                    "4 EDIT DEBT_PLAN v0  {\"extraAmount\": \"360.00\"}");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "66");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO goals (id, household_id, name, currency, target_amount)"
                            + " VALUES (?, ?, 'Japan', 'USD', 3500)",
                    GOAL,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO goal_contribution_steps (id, household_id, goal_id, from_period,"
                            + " monthly_amount) VALUES (gen_random_uuid(), ?, ?, '2026-08-01',"
                            + " 110)",
                    DEMO,
                    GOAL);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO scenarios (id, household_id, name, created_by)"
                            + " VALUES (?, ?, 'Before the upgrade', ?)",
                    SCENARIO,
                    DEMO,
                    OWNER);
            change(
                    owner,
                    1,
                    "BILL",
                    UUID.randomUUID(),
                    3L,
                    "Rent",
                    "{\"expectedAmount\":\"1500.00\"}");
            change(
                    owner,
                    2,
                    "INCOME",
                    UUID.randomUUID(),
                    1L,
                    "Salary",
                    "{\"amount\":\"3000.00\",\"effectiveFrom\":\"2026-09-01\"}");
            change(
                    owner,
                    3,
                    "ENVELOPE",
                    UUID.randomUUID(),
                    0L,
                    "Groceries",
                    "{\"amount\":\"500.00\"}");
            change(owner, 4, "DEBT_PLAN", null, 0L, "", "{\"extraAmount\":\"360.00\"}");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V66 database", e);
        }
    }

    private static void change(
            Connection owner,
            int seq,
            String type,
            UUID target,
            Long version,
            String name,
            String payload)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO scenario_changes (id, household_id, scenario_id, seq, kind,"
                        + " target_type, target_id, target_version, target_name, payload)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, 'EDIT', ?, ?, ?, ?, ?::jsonb)",
                DEMO,
                SCENARIO,
                seq,
                type,
                target,
                version,
                name,
                payload);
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
    void every_change_the_old_release_saved_is_still_there_and_reads_as_it_did() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        List<String> rows =
                jdbc.query(
                        "SELECT seq || ' ' || kind || ' ' || target_type || ' v' || target_version"
                                + " || ' ' || target_name || ' ' || payload::text AS line"
                                + " FROM scenario_changes WHERE scenario_id = ? ORDER BY seq",
                        (rs, n) -> rs.getString("line"),
                        SCENARIO);

        assertThat(rows).isEqualTo(BEFORE);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT name FROM scenarios WHERE id = ?", String.class, SCENARIO))
                .isEqualTo("Before the upgrade");
        assertThat(
                        planner.get(OWNER, SCENARIO).changes().stream()
                                .map(change -> change.targetType().name())
                                .toList())
                .containsExactly("BILL", "INCOME", "ENVELOPE", "DEBT_PLAN");
    }

    @Test
    void the_other_checks_still_hold_and_goal_is_the_one_new_target() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String insert =
                "INSERT INTO scenario_changes (id, household_id, scenario_id, seq, kind,"
                        + " target_type, target_id, target_version, target_name, payload)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, 'EDIT', ?, ?, ?, 'x', '{}'::jsonb)";

        // A goal is accepted, with its id and a version, like every other target with an id.
        jdbc.update(insert, DEMO, SCENARIO, 10, "GOAL", GOAL, 0L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM scenario_changes WHERE target_type = 'GOAL'",
                                Long.class))
                .isEqualTo(1L);
        // Nothing else was let in, and a goal still needs its id and its version.
        assertThatThrownBy(() -> jdbc.update(insert, DEMO, SCENARIO, 11, "SAVINGS", GOAL, 0L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_scenario_changes_target_type");
        assertThatThrownBy(() -> jdbc.update(insert, DEMO, SCENARIO, 12, "GOAL", null, 0L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_scenario_changes_target_id");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        insert,
                                        DEMO,
                                        SCENARIO,
                                        13,
                                        "GOAL",
                                        UUID.randomUUID(),
                                        null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_scenario_changes_target_version");
        // One change per goal in a scenario: the unique index covers the new type.
        assertThatThrownBy(() -> jdbc.update(insert, DEMO, SCENARIO, 14, "GOAL", GOAL, 0L))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ux_scenario_changes_");
        jdbc.update("DELETE FROM scenario_changes WHERE target_type = 'GOAL'");
    }

    @Test
    void a_goal_change_on_the_upgraded_data_moves_the_set_aside_from_its_month() {
        UUID scenario = planner.create(OWNER, "After the upgrade", null).id();
        planner.addChange(
                OWNER,
                scenario,
                new PlannerService.NewChange(
                        ChangeKind.EDIT,
                        TargetType.GOAL,
                        GOAL,
                        JSON.readTree(
                                "{\"fromPeriod\":\"2026-10\",\"monthlyAmount\":\"200.00\"}")));

        Comparison september = comparisons.compare(OWNER, scenario, YearMonth.of(2026, 9));
        Comparison october = comparisons.compare(OWNER, scenario, YearMonth.of(2026, 10));
        assertThat(september.difference().goalsSetAside().amount()).isEqualByComparingTo("0");
        assertThat(october.real().goalsSetAside().amount()).isEqualByComparingTo("110");
        assertThat(october.scenario().goalsSetAside().amount()).isEqualByComparingTo("200");
        assertThat(october.goals()).hasSize(1);
        assertThat(october.goals().get(0).name()).isEqualTo("Japan");
    }
}
