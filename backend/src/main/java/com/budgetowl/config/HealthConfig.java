package com.budgetowl.config;

import com.budgetowl.admin.service.SchemaAtStartup;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring for System health (docs/features/system-health.md, ADR-0070).
 *
 * <p>The migration strategy is Spring Boot's own — {@code migrate()} — plus one line that writes
 * down where the schema ended up, as the role that owns it, at the one moment that role is
 * connected. The runtime role cannot read {@code flyway_schema_history} afterwards (ADR-0030), and
 * that is how it should stay.
 */
@Configuration
@EnableConfigurationProperties(HealthProperties.class)
public class HealthConfig {

    @Bean
    FlywayMigrationStrategy recordingMigrationStrategy(SchemaAtStartup schema) {
        return flyway -> {
            MigrateResult result = flyway.migrate();
            MigrationInfo current = flyway.info().current();
            if (current != null && current.getVersion() != null) {
                schema.record(
                        new SchemaAtStartup.Schema(
                                current.getVersion().getVersion(),
                                current.getDescription(),
                                current.getInstalledOn() == null
                                        ? null
                                        : current.getInstalledOn().toInstant(),
                                result.migrationsExecuted));
            }
        };
    }
}
