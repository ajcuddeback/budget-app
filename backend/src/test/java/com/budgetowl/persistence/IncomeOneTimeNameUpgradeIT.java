package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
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
 * An instance upgrading across {@code V64} (#129): income names are unique among recurring sources
 * only. The database is migrated to {@code V63} with the demo household's salary and night job,
 * then the application starts and Flyway applies {@code V64}. No row changes.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IncomeOneTimeNameUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "63");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_month) VALUES (gen_random_uuid(), ?, 'Salary', 2620,"
                            + " 'MONTHLY', 20)",
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_week, anchor_date) VALUES (gen_random_uuid(), ?,"
                            + " 'Night job', 800, 'FORTNIGHTLY', 5, DATE '2026-07-31')",
                    DEMO);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V63 database", e);
        }
    }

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
    void the_existing_sources_are_untouched() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT name FROM income_sources WHERE schedule <> 'ONE_TIME' ORDER BY name",
                                String.class))
                .containsExactly("Night job", "Salary");
    }

    @Test
    void one_time_sources_share_a_name_and_recurring_ones_still_cannot() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String oneTime =
                "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                        + " anchor_date) VALUES (gen_random_uuid(), ?, ?, 500, 'ONE_TIME',"
                        + " DATE '2026-08-12')";

        assertThat(jdbc.update(oneTime, DEMO, "Bonus")).isEqualTo(1);
        assertThat(jdbc.update(oneTime, DEMO, "bonus")).isEqualTo(1);
        // A one-time source may share a recurring source's name too.
        assertThat(jdbc.update(oneTime, DEMO, "SALARY")).isEqualTo(1);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO income_sources (id, household_id, name,"
                                                + " amount, schedule, day_of_month) VALUES"
                                                + " (gen_random_uuid(), ?, 'salary', 1,"
                                                + " 'MONTHLY', 3)",
                                        DEMO))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
