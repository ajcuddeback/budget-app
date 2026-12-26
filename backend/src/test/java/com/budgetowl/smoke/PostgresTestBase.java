package com.budgetowl.smoke;

import java.nio.file.Path;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One PostgreSQL container shared by every integration test in the JVM (ADR-0009).
 *
 * <p>Started manually and never stopped: Ryuk reaps it when the JVM exits, and a container per test
 * class turns a fast suite into a slow one, which is how integration tests stop being run. The
 * image is pinned — "latest" makes the build depend on what Docker Hub published today.
 *
 * <p>Spring caches one context per distinct test configuration, and each keeps its own Hikari pool
 * open for the whole run (10 connections each, and the cache holds up to 32 contexts). Past about
 * nine contexts PostgreSQL's default of 100 connections is spent and whichever context loads next
 * fails with "too many clients already", so the limit is raised here to room for all 32 (320)
 * rather than every new configuration having to count connections.
 */
public abstract class PostgresTestBase {

    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret")
                    .withCommand("postgres", "-c", "max_connections=400");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // Flyway has its own credentials since ADR-0030, and application.yml resolves them from
        // ${DB_USER}/${DB_PASSWORD}, which no test environment sets. The container has ONE role, so
        // here they are the same credentials as above: these tests connect as the owner, which is
        // precisely why the restricted path needs ApplicationRoleRestrictionsIT to cover it.
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        // Never the real key folder (ADR-0077), however the test is run: a folder that cannot be
        // made, so no key is written on this machine. Tests of the key folder set their own.
        registry.add("budgetowl.connections.key-dir", () -> NO_KEY_FOLDER);
    }

    /** A key folder whose parent never exists, so the server can neither make nor read a key. */
    public static final String NO_KEY_FOLDER =
            Path.of(System.getProperty("java.io.tmpdir"), "budgetowl-no-key-folder", "none", "keys")
                    .toString();
}
