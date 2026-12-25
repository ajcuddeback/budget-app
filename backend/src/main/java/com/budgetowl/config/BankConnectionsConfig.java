package com.budgetowl.config;

import com.budgetowl.bank.service.BankDataProvider;
import com.budgetowl.bank.service.ConnectionsKeyNotes;
import com.budgetowl.bank.service.ProviderUrlPolicy;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.SimpleFinProvider;
import com.budgetowl.bank.service.StoredSealedKeys;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wiring for bank connections (ADR-0066). Creating these makes no outbound call: nothing does until
 * an owner connects.
 */
@Configuration
@EnableConfigurationProperties(BankConnectionsProperties.class)
public class BankConnectionsConfig {

    /** Set by {@link #secretSealer}, which runs first: {@link #connectionsKeyNotes} needs it. */
    private boolean fileUnused;

    /**
     * The variable's key, or else the server's own (ADR-0077), never made while sealed rows are
     * stored, and refused when it opens none of them. Fails startup for a variable that is set but
     * malformed; anything else that is wrong leaves the feature unavailable instead.
     *
     * <p>The schema comes first, so the stored rows can be read: asking for Flyway's initializer
     * runs the migrations.
     */
    @Bean
    SecretSealer secretSealer(
            BankConnectionsProperties properties,
            ObjectProvider<FlywayMigrationInitializer> migrations,
            ObjectProvider<DataSource> dataSource) {
        migrations.ifAvailable(done -> {});
        DataSource source = properties.checkStoredKeys() ? dataSource.getIfUnique() : null;
        ConnectionsKeyFile.StoredKeyIds stored =
                source == null
                        ? ConnectionsKeyFile.StoredKeyIds.none()
                        : () -> StoredSealedKeys.read(new JdbcTemplate(source));
        ConnectionsKeyFile.Resolved resolved =
                new ConnectionsKeyFile().resolve(properties.key(), properties.keyDir(), stored);
        fileUnused = resolved.fileUnused();
        return ConnectionsKeyFile.matching(
                SecretSealer.fromBase64(
                        resolved.key(), resolved.source(), properties.keyPrevious()),
                stored,
                () -> SecretSealer.fromBase64("", properties.keyPrevious()));
    }

    @Bean
    ConnectionsKeyNotes connectionsKeyNotes(SecretSealer secretSealer) {
        return new ConnectionsKeyNotes(fileUnused);
    }

    @Bean
    ProviderUrlPolicy providerUrlPolicy(BankConnectionsProperties properties) {
        return new ProviderUrlPolicy(properties.simplefinHosts());
    }

    @Bean
    BankDataProvider bankDataProvider(ProviderUrlPolicy policy, Clock clock) {
        return SimpleFinProvider.direct(policy, clock);
    }
}
