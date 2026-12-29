package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.Severity;
import com.budgetowl.logs.service.LogLevelControl;
import com.budgetowl.logs.service.LogSettingsService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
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
 * An instance upgrading from 0.8.1 across {@code V98} and {@code V99} (docs/features/logs.md): the
 * log starts empty, retention is 14 days, every area runs at Info, nobody has changed logging yet,
 * and the household's money is untouched.
 *
 * <p>The database is migrated to {@code V96}, the last migration 0.8.1 shipped, and given the demo
 * household's Checking account ({@code tools/ui/fixtures/demo-data.ts}) with a transaction. The
 * application then starts and Flyway applies the rest: release 0.8.2's {@code V97}, then {@code
 * V98} and {@code V99}, and every migration after them, read from the files on the classpath so a
 * new one needs no edit here.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "96");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            // Ada set the instance up, as on the demo install: she is its administrator.
            UpgradeDatabase.update(
                    owner, "UPDATE users SET is_instance_admin = true WHERE id = ?", OWNER);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                            + " 'USD', 1000.00)",
                    CHECKING,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-12-09', -41.20)",
                    DEMO,
                    CHECKING);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V96 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private LogSettingsService settings;
    @Autowired private LogLevelControl control;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_log_settings_start_at_14_days_and_info_everywhere() {
        LogSettingsService.SettingsView view = settings.settings(OWNER);

        assertThat(view.retentionDays()).isEqualTo(14);
        assertThat(view.version()).isZero();
        assertThat(view.levels())
                .hasSize(LevelScope.values().length)
                .allSatisfy(level -> assertThat(level.level()).isEqualTo(Severity.INFO));
        for (LevelScope scope : LevelScope.values()) {
            assertThat(control.effective(scope)).as(scope.name()).isEqualTo(Severity.INFO);
        }
        assertThat(
                        new JdbcTemplate(dataSource)
                                .queryForObject("SELECT count(*) FROM log_levels", Long.class))
                .isZero();
        assertThat(view.changes()).isEmpty();
    }

    @Test
    void the_changes_to_logging_start_empty_and_append_only() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_audit_events", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForList(
                                "SELECT version FROM flyway_schema_history WHERE success"
                                        + " AND version::int >= 98 ORDER BY installed_rank",
                                String.class))
                .startsWith("98", "99", "100")
                .containsExactlyElementsOf(UpgradeDatabase.migrationVersionsFrom(98));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM pg_trigger"
                                        + " WHERE tgname = 'trg_admin_audit_events_append_only'",
                                Long.class))
                .isOne();
    }

    @Test
    void the_household_and_its_balance_are_untouched() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // 1000.00 - 41.20 = 958.80
        assertThat(
                        jdbc.queryForObject(
                                "SELECT a.opening_balance + sum(t.amount) FROM accounts a"
                                        + " JOIN transactions t ON t.account_id = a.id"
                                        + " WHERE a.id = ? GROUP BY a.opening_balance",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("958.80");
        // The log holds nothing of the household's: no row names it.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM app_logs WHERE household_id IS NOT NULL",
                                Long.class))
                .isZero();
    }
}
