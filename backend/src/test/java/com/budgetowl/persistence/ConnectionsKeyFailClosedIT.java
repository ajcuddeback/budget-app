package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.admin.service.AdminService;
import com.budgetowl.admin.service.SystemHealthService;
import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import com.budgetowl.bank.service.ConnectionsKeyCheck;
import com.budgetowl.bank.service.ConnectionsKeySource;
import com.budgetowl.bank.service.SecretSealer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * The data-loss path ADR-0077 closes: a 0.7.0 install whose {@code BUDGETOWL_CONNECTIONS_KEY} goes
 * missing (the line deleted, an old {@code .env} restored) must not get a new key. Its bank
 * connection is stored, sealed under the key it lost, so the server fails closed: no key file is
 * made, bank connections stay unavailable, and System health and Admin say why.
 *
 * <p>The database is the demo household with one connection sealed under another key, as 0.7.0
 * wrote it; the server starts with no variable, an empty key folder, and the start-up check on (the
 * suite turns it off elsewhere, because its shared database holds other tests' rows).
 */
@SpringBootTest(properties = "budgetowl.connections.check-stored-keys=true")
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ConnectionsKeyFailClosedIT {

    /** 32 zero bytes: the key the install lost. A test key, plainly not a secret. */
    private static final String LOST_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CONNECTION = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    private static final Path KEY_DIR;

    static {
        try {
            KEY_DIR = Files.createTempDirectory("budgetowl-keys");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "84");
        SealedSecret sealed =
                SecretSealer.fromBase64(LOST_KEY, "")
                        .seal(
                                Secret.of("https://user:pass@beta-bridge.simplefin.org/simplefin"),
                                new SecretContext(ProviderId.SIMPLEFIN, CONNECTION, DEMO));
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner, "UPDATE users SET is_instance_admin = true WHERE id = ?", OWNER);
            UUID marker = UUID.randomUUID();
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO instance_restore_marker (id, marker) VALUES (1, ?)"
                            + " ON CONFLICT (id) DO UPDATE SET marker = EXCLUDED.marker",
                    marker);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO bank_connections (id, household_id, provider, secret, nonce,"
                            + " key_id, status, confirmed_marker, created_by) VALUES (?, ?,"
                            + " 'SIMPLEFIN', ?, ?, ?, 'OK',"
                            + " (SELECT marker FROM instance_restore_marker), ?)",
                    CONNECTION,
                    DEMO,
                    sealed.ciphertext(),
                    sealed.nonce(),
                    sealed.keyId(),
                    OWNER);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the database", e);
        }
    }

    @Autowired private SecretSealer sealer;
    @Autowired private SystemHealthService health;
    @Autowired private AdminService admin;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        registry.add("budgetowl.connections.key", () -> "");
        registry.add("budgetowl.connections.key-dir", KEY_DIR::toString);
    }

    @Test
    void no_key_is_made_and_bank_connections_stay_unavailable() {
        assertThat(sealer.isConfigured()).isFalse();
        assertThat(sealer.source()).isEqualTo(ConnectionsKeySource.UNAVAILABLE);
        assertThat(KEY_DIR.resolve("connections.key")).doesNotExist();
    }

    @Test
    void system_health_and_admin_say_the_stored_connections_need_their_key() {
        assertThat(health.health(OWNER).connectionsKeyWarnings())
                .containsExactly(ConnectionsKeyCheck.STORED_UNREADABLE);
        assertThat(admin.settings(OWNER).bankConnectionsWarnings())
                .containsExactly(ConnectionsKeyCheck.STORED_UNREADABLE);
        assertThat(admin.settings(OWNER).bankConnectionsConfigured()).isFalse();
    }
}
