package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.instance.service.InstanceTimeZone;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V45} (docs/features/admin-console.md): no time zone
 * is chosen and reads UTC, the zone "today" was always read in, until the administrator's browser
 * or the administrator picks one.
 *
 * <p>The database is migrated to {@code V23}, given the demo household's debts as an instance from
 * before the debt types stored them, and then upgraded through every later migration by the
 * application's own start-up.
 */
@SpringBootTest
class TimeZoneUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "23");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.debt(
                    owner, DEMO, "Visa", "CREDIT_CARD", "USD", "22.900", "185.00", "6180.00");
            PayoffPlanExtraUpgradeIT.debt(
                    owner, DEMO, "Car loan", "INSTALLMENT", "USD", "6.400", "342.00", "10650.00");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V23 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private InstanceTimeZone timeZone;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_existing_instance_has_no_zone_chosen_and_its_clock_runs_in_utc() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT time_zone FROM instance_settings", String.class))
                .isNull();
        assertThat(timeZone.clock().getZone()).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void the_column_refuses_a_blank_name() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(() -> jdbc.update("UPDATE instance_settings SET time_zone = ''"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
