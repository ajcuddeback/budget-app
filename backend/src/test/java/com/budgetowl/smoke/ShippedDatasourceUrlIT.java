package com.budgetowl.smoke;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.postgresql.core.BaseConnection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * <b>The JDBC URL that ships keeps PostgreSQL's error {@code DETAIL} out of exception messages — on
 * Flyway's connection too.</b>
 *
 * <p>Every other integration test replaces {@code spring.datasource.url} with the container's own
 * URL ({@link PostgresTestBase}), so none of them sees the one in {@code application.yml}. That URL
 * carries {@code logServerErrorDetail=false}, and it is the only place Flyway's connection gets it:
 * Boot derives Flyway's DataSource from the URL and credentials and does not copy Hikari's {@code
 * data-source-properties}. A migration backfill that broke a CHECK on a live install would
 * otherwise print the failing row at {@code ERROR} on startup (docs/memory/gotchas.md).
 *
 * <p>So this context is built the way Compose builds the real one: from {@code DB_HOST}, {@code
 * DB_PORT} and {@code DB_NAME}, with the URL left as shipped. Deliberately not a subclass of {@link
 * PostgresTestBase}, whose URL override is exactly what must not apply here.
 */
@SpringBootTest
class ShippedDatasourceUrlIT {

    @DynamicPropertySource
    static void asComposeConfiguresIt(DynamicPropertyRegistry registry) {
        registry.add("DB_HOST", PostgresTestBase.POSTGRES::getHost);
        registry.add("DB_PORT", () -> PostgresTestBase.POSTGRES.getMappedPort(5432).toString());
        registry.add("DB_NAME", PostgresTestBase.POSTGRES::getDatabaseName);
        registry.add("DB_USER", PostgresTestBase.POSTGRES::getUsername);
        registry.add("DB_PASSWORD", PostgresTestBase.POSTGRES::getPassword);
        registry.add("budgetowl.security.bcrypt-strength", () -> "4");
    }

    @Autowired private DataSource dataSource;

    @Autowired private Flyway flyway;

    @Test
    void theRequestPoolDoesNotCopyDetailIntoMessages() throws SQLException {
        assertThat(logsServerErrorDetail(dataSource)).isFalse();
    }

    @Test
    void neitherDoesFlywaysOwnConnection() throws SQLException {
        DataSource migrations = flyway.getConfiguration().getDataSource();
        assertThat(migrations)
                .as("Flyway really has a DataSource of its own (ADR-0030), so this is not vacuous")
                .isNotSameAs(dataSource);
        assertThat(logsServerErrorDetail(migrations)).isFalse();
    }

    private static boolean logsServerErrorDetail(DataSource source) throws SQLException {
        try (Connection connection = source.getConnection()) {
            return connection.unwrap(BaseConnection.class).getLogServerErrorDetail();
        }
    }
}
