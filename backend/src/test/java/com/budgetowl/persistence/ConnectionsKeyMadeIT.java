package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.service.ConnectionsKeySource;
import com.budgetowl.bank.service.SecretSealer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * A new install, as {@code tools/deploy-check.sh} starts one (ADR-0077): an empty database that
 * Flyway migrates at start-up, no variable and an empty key folder. The server reads the stored
 * rows under its advisory lock, finds none, and makes its own key; the lock is released after.
 */
@SpringBootTest(properties = "budgetowl.test.check-stored-keys=true")
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ConnectionsKeyMadeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final Path KEY_DIR;

    static {
        try {
            KEY_DIR = Files.createTempDirectory("budgetowl-keys");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        POSTGRES.start();
    }

    @Autowired private SecretSealer sealer;
    @Autowired private JdbcTemplate jdbc;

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
    void a_new_install_makes_its_own_key_and_releases_the_lock() {
        assertThat(sealer.source()).isEqualTo(ConnectionsKeySource.MANAGED);
        assertThat(sealer.isConfigured()).isTrue();
        assertThat(KEY_DIR.resolve("connections.key")).isRegularFile();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory'",
                                Integer.class))
                .isZero();
    }
}
