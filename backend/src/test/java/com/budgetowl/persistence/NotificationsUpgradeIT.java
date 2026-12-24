package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.notify.service.NotificationJob;
import com.budgetowl.notify.service.NotificationSettingsService;
import com.budgetowl.notify.service.NotificationSettingsView;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V79} (#152): both switches arrive off, both tables
 * arrive empty, every account and transaction keeps what it meant, and the sender does nothing.
 *
 * <p>The database is migrated to {@code V76} (the last migration of the 0.7.0 base), given a
 * household shaped like the demo one, and upgraded by the application's own start-up.
 */
@SpringBootTest(
        properties = "budgetowl.connections.key=QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU=")
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NotificationsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "76");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'SoFi Checking', 'CHECKING', 'USD', 3000)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, -41.20)",
                    DEMO,
                    CHECKING,
                    TODAY);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V76 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private NotificationJob job;
    @Autowired private NotificationSettingsService notifications;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    @Order(1)
    void both_switches_arrive_off_both_tables_empty_and_every_row_as_it_was() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT notifications_enabled OR notifications_lan_allowed"
                                        + " FROM instance_settings",
                                Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_settings", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT a.opening_balance + sum(t.amount) FROM accounts a"
                                        + " JOIN transactions t ON t.account_id = a.id"
                                        + " WHERE a.id = ? GROUP BY a.opening_balance",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("2958.80");
    }

    @Test
    @Order(2)
    void the_sender_does_nothing_and_a_member_is_told_notifications_are_off() {
        NotificationJob.Pass pass = job.runDueWork();
        NotificationSettingsView view = notifications.view(OWNER);

        assertThat(pass.skipped()).isTrue();
        assertThat(view.available()).isFalse();
        assertThat(view.instanceEnabled()).isFalse();
        assertThat(view.kind()).isNull();
    }
}
