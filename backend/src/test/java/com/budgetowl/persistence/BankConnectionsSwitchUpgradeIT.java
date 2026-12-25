package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import com.budgetowl.bank.service.BankConnectionService;
import com.budgetowl.bank.service.BankSyncJob;
import com.budgetowl.bank.service.ConnectionsKeyCheck;
import com.budgetowl.bank.service.SecretSealer;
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
 * An instance upgrading from 0.7.0 across {@code V84} (#158, ADR-0077) <b>with a bank already
 * linked</b>: the new switch comes up on, so it keeps syncing exactly as it did, and the
 * connection, its sealed credential and the account's balance are untouched. The install that never
 * linked a bank is {@link #an_install_with_no_bank_connection_comes_up_with_the_switch_off()}.
 *
 * <p>The database is migrated to {@code V83}, the last migration 0.7.0 shipped, and given the demo
 * household's Checking account ({@code tools/ui/fixtures/demo-data.ts}) with a SimpleFIN connection
 * sealed under the instance key, as 0.7.0 wrote it. The application then starts with that key in
 * {@code BUDGETOWL_CONNECTIONS_KEY}, as {@code deploy/upgrade.sh} left it, and Flyway applies
 * {@code V84}.
 */
@SpringBootTest(
        properties = {
            "budgetowl.connections.key=" + BankConnectionsSwitchUpgradeIT.KEY,
            // The start-up check on: the stored connection was sealed under this very key.
            "budgetowl.connections.check-stored-keys=true"
        })
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankConnectionsSwitchUpgradeIT {

    /** 32 zero bytes: a test key, plainly not a secret. */
    static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CONNECTION = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    private static final SealedSecret SEALED =
            SecretSealer.fromBase64(KEY, "")
                    .seal(
                            Secret.of("https://user:pass@beta-bridge.simplefin.org/simplefin"),
                            new SecretContext(ProviderId.SIMPLEFIN, CONNECTION, DEMO));

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "83");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                            + " 'USD', 1000.00)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-12-09', -41.20)",
                    DEMO,
                    CHECKING);
            UUID marker = UUID.randomUUID();
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO instance_restore_marker (id, marker) VALUES (1, ?)"
                            + " ON CONFLICT (id) DO UPDATE SET marker = EXCLUDED.marker",
                    marker);
            marker =
                    UUID.fromString(
                            queryString(owner, "SELECT marker::text FROM instance_restore_marker"));
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO bank_connections (id, household_id, provider, secret, nonce,"
                            + " key_id, status, confirmed_marker, created_by) VALUES (?, ?,"
                            + " 'SIMPLEFIN', ?, ?, ?, 'OK', ?, ?)",
                    CONNECTION,
                    DEMO,
                    SEALED.ciphertext(),
                    SEALED.nonce(),
                    SEALED.keyId(),
                    marker,
                    OWNER);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V83 database", e);
        }
    }

    private static String queryString(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement();
                var result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private BankSyncJob job;
    @Autowired private BankConnectionService connections;
    @Autowired private ConnectionsKeyCheck keyCheck;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void an_install_that_linked_a_bank_comes_up_with_the_switch_on_and_keeps_syncing() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT bank_connections_enabled FROM instance_settings",
                                Boolean.class))
                .isTrue();
        assertThat(job.enabled()).isTrue();
        assertThat(keyCheck.warnings()).isEmpty();
        assertThat(connections.status(OWNER).configured()).isTrue();
        assertThat(connections.status(OWNER).enabled()).isTrue();
        assertThat(connections.list(OWNER))
                .singleElement()
                .satisfies(
                        view -> {
                            assertThat(view.id()).isEqualTo(CONNECTION);
                            // Not held back by the switch: only by what held it before.
                            assertThat(view.syncNowBlockedReason())
                                    .isNotEqualTo("bank-connections-off");
                        });
    }

    @Test
    void the_connection_its_sealed_credential_and_the_balance_are_untouched() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT secret FROM bank_connections WHERE id = ?",
                                byte[].class,
                                CONNECTION))
                .isEqualTo(SEALED.ciphertext());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT key_id FROM bank_connections WHERE id = ?",
                                String.class,
                                CONNECTION))
                .isEqualTo(SEALED.keyId());
        // 1000.00 - 41.20 = 958.80
        assertThat(
                        jdbc.queryForObject(
                                "SELECT a.opening_balance + sum(t.amount) FROM accounts a"
                                        + " JOIN transactions t ON t.account_id = a.id"
                                        + " WHERE a.id = ? GROUP BY a.opening_balance",
                                BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("958.80");
    }

    @Test
    void an_install_with_no_bank_connection_comes_up_with_the_switch_off() throws SQLException {
        try (PostgreSQLContainer<?> other = PayoffPlanExtraUpgradeIT.container()) {
            other.start();
            PayoffPlanExtraUpgradeIT.migrate(other, "83");
            try (Connection owner = PayoffPlanExtraUpgradeIT.connect(other)) {
                // One transaction: the household must have its owner when it commits.
                owner.setAutoCommit(false);
                PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
                PayoffPlanExtraUpgradeIT.update(
                        owner,
                        "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                                + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                                + " 'USD', 1000.00)",
                        CHECKING,
                        DEMO);
                owner.commit();
            }
            PayoffPlanExtraUpgradeIT.migrate(other, "84");
            try (Connection owner = PayoffPlanExtraUpgradeIT.connect(other)) {
                assertThat(
                                queryString(
                                        owner,
                                        "SELECT bank_connections_enabled::text FROM"
                                                + " instance_settings"))
                        .isEqualTo("false");
                assertThat(
                                queryString(
                                        owner,
                                        "SELECT column_default FROM information_schema.columns"
                                                + " WHERE table_name = 'instance_settings' AND"
                                                + " column_name = 'bank_connections_enabled'"))
                        .isEqualTo("false");
                assertThat(queryString(owner, "SELECT count(*)::text FROM accounts"))
                        .isEqualTo("1");
            }
        }
    }
}
