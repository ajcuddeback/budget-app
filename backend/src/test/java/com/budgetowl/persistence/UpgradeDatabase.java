package com.budgetowl.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * What every {@code *UpgradeIT} does before the application starts: a database of its own, migrated
 * to the release before the one under test, holding rows written the way that release wrote them
 * (non-negotiable 11). The application's own start-up then migrates it on.
 *
 * <p>An upgrade test gets its own container rather than {@link PersistenceTestBase}'s, because the
 * shared one is already at the latest version and an upgrade has to start below it.
 */
final class UpgradeDatabase {

    private UpgradeDatabase() {}

    static PostgreSQLContainer<?> container() {
        return new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("budgetowl")
                .withUsername("budgetowl")
                .withPassword("test-only-not-a-secret");
    }

    /** Migrates with Flyway alone up to and including {@code target}. */
    static void migrate(PostgreSQLContainer<?> postgres, String target) {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }

    /** A connection as the schema owner, as every upgrade test seeds. */
    static Connection connect(PostgreSQLContainer<?> postgres) throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    /** A user who owns a household of their own. */
    static void household(
            Connection connection, UUID user, String email, UUID household, String name)
            throws SQLException {
        update(
                connection,
                "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Ada')",
                user,
                email);
        update(
                connection,
                "INSERT INTO households (id, name, base_currency) VALUES (?, ?, 'USD')",
                household,
                name);
        update(
                connection,
                "INSERT INTO household_members (id, household_id, user_id, role)"
                        + " VALUES (gen_random_uuid(), ?, ?, 'OWNER')",
                household,
                user);
    }

    static void update(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }

    /**
     * Runs a SQL script from the test classpath as one statement batch, for a seed too large to
     * read well as Java ({@code db/upgrade/*.sql}). The script has no parameters and no dollar
     * quoting.
     */
    static void script(Connection connection, String resource) throws SQLException {
        String sql;
        try (InputStream in =
                UpgradeDatabase.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalArgumentException("no such script on the classpath: " + resource);
            }
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("could not read " + resource, e);
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
