package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.notify.service.NotificationJob;
import com.budgetowl.notify.service.NotificationSettingsService;
import com.budgetowl.notify.service.NotificationSettingsView;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID CITI = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID RENT = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID PHONE = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID CARD_BILL = UUID.fromString("00000000-0000-0000-0000-0000000000d3");

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** The tables an upgrade must leave exactly as they were. */
    private static final List<String> UNTOUCHED =
            List.of("accounts", "transactions", "bills", "debts", "household_members");

    /** Each table's rows before the upgrade, every column, so any change shows. */
    private static final Map<String, String> BEFORE = new HashMap<>();

    /**
     * Each table's columns before the upgrade. A later release may add a column (V97 adds {@code
     * household_members.bank_rows_seen_at}); what must not change is every value already there.
     */
    private static final Map<String, List<String>> COLUMNS = new HashMap<>();

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "76");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Riverbank Checking', 'CHECKING', 'USD', 3000),"
                            + " (?, ?, 'Ally Savings', 'SAVINGS', 'USD', 5000)",
                    CHECKING,
                    DEMO,
                    SAVINGS,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance,"
                            + " due_day, apr) VALUES (?, ?, 'CITI', 'CREDIT_CARD', 'USD', 0, ?,"
                            + " 24.99)",
                    CITI,
                    DEMO,
                    today().getDayOfMonth());
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, ?, -41.20),"
                            + " (gen_random_uuid(), ?, ?, ?, -1240.00)",
                    DEMO,
                    CHECKING,
                    today(),
                    DEMO,
                    CITI,
                    today().minusDays(20));
            String bill =
                    "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                            + " day_of_month, amount_varies, active) VALUES (?, ?, ?, ?::numeric,"
                            + " 'MONTHLY', ?, false, true)";
            int due = today().plusDays(1).getDayOfMonth();
            UpgradeDatabase.update(owner, bill, RENT, DEMO, "Rent", "1200.00", due);
            UpgradeDatabase.update(owner, bill, PHONE, DEMO, "Phone", "45.00", due);
            UpgradeDatabase.update(owner, bill, CARD_BILL, DEMO, "CITI payment", "35.00", due);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                            + " minimum_payment, payment, months_left, bill_id, escrow_per_payment,"
                            + " anchor_balance, anchor_date, balance_source) VALUES"
                            + " (gen_random_uuid(), ?, 'CITI', 'CREDIT_CARD', 'CREDIT_CARD', 'USD',"
                            + " 24.99, 35.00, 35.00, NULL, ?, NULL, 1240.00, DATE '2026-06-01',"
                            + " 'CONFIRMED')",
                    DEMO,
                    CARD_BILL);
            for (String table : UNTOUCHED) {
                BEFORE.put(table, fingerprint(owner, table));
            }
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V76 database", e);
        }
    }

    private static List<String> columnsOf(Connection connection, String table) {
        try (var statement =
                connection.prepareStatement(
                        "SELECT column_name FROM information_schema.columns WHERE table_schema ="
                                + " current_schema() AND table_name = ? ORDER BY column_name")) {
            statement.setString(1, table);
            List<String> columns = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    columns.add(rows.getString(1));
                }
            }
            return columns;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String fingerprint(Connection connection, String table) throws SQLException {
        COLUMNS.computeIfAbsent(table, name -> columnsOf(connection, name));
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT md5(coalesce(string_agg(row_to_json(t)::text, '|'"
                                        + " ORDER BY t.id), '')) FROM (SELECT "
                                        + String.join(", ", COLUMNS.get(table))
                                        + " FROM "
                                        + table
                                        + ") t")) {
            rows.next();
            return rows.getString(1);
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
                                "SELECT notifications_enabled FROM instance_settings",
                                Boolean.class))
                .isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT cardinality(notifications_lan_hosts) FROM instance_settings",
                                Integer.class))
                .isZero();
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
    void every_account_transaction_bill_and_debt_is_exactly_as_it_was() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            for (String table : UNTOUCHED) {
                assertThat(fingerprint(connection, table)).as(table).isEqualTo(BEFORE.get(table));
            }
        }
    }

    @Test
    @Order(3)
    void the_sender_does_nothing_and_a_member_is_told_notifications_are_off() {
        NotificationJob.Pass pass = job.runDueWork();
        NotificationSettingsView view = notifications.view(OWNER);

        assertThat(pass.skipped()).isTrue();
        assertThat(view.available()).isFalse();
        assertThat(view.instanceEnabled()).isFalse();
        assertThat(view.kind()).isNull();
    }
}
