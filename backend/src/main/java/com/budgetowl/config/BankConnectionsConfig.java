package com.budgetowl.config;

import com.budgetowl.bank.service.BankDataProvider;
import com.budgetowl.bank.service.ConnectionsKeyNotes;
import com.budgetowl.bank.service.ProviderUrlPolicy;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.SimpleFinProvider;
import com.budgetowl.bank.service.StoredSealedKeys;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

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
     * Fixed key of the Postgres advisory lock start-up decides under, so two servers starting on
     * one database never both find nothing sealed and each make a key. "BowlKey" and a 1.
     */
    static final long STARTUP_DECISION_LOCK = 0x426F776C4B657901L;

    private static final Logger log = LoggerFactory.getLogger(BankConnectionsConfig.class);

    /**
     * The variable's key, or else the server's own (ADR-0077), never made while sealed rows are
     * stored, and refused when it opens none of them. Fails startup for a variable that is set but
     * malformed; anything else that is wrong leaves the feature unavailable instead.
     *
     * <p>The schema comes first, so the stored rows can be read: asking for Flyway's initializer
     * runs the migrations. Reading them, making a key and writing it happen under one advisory
     * lock, held until that decision is made.
     *
     * @param storedForTests what the stored rows are, in place of reading them. Only the test suite
     *     defines one, for its shared database of rows sealed under other tests' keys; nothing in
     *     production can, so the rows are always read there
     */
    @Bean
    SecretSealer secretSealer(
            BankConnectionsProperties properties,
            ObjectProvider<FlywayMigrationInitializer> migrations,
            ObjectProvider<DataSource> dataSource,
            ObjectProvider<ConnectionsKeyFile.StoredKeyIds> storedForTests) {
        migrations.ifAvailable(done -> {});
        ConnectionsKeyFile.StoredKeyIds given = storedForTests.getIfUnique();
        if (given != null) {
            return decide(properties, given);
        }
        DataSource source = dataSource.getIfUnique();
        if (source == null) {
            // No database, so nothing can be stored sealed.
            return decide(properties, ConnectionsKeyFile.StoredKeyIds.none());
        }
        return decideLocked(properties, source);
    }

    private SecretSealer decideLocked(BankConnectionsProperties properties, DataSource source) {
        try (Connection connection = source.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                JdbcTemplate jdbc =
                        new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                jdbc.execute("SELECT pg_advisory_xact_lock(" + STARTUP_DECISION_LOCK + ")");
                SecretSealer chosen = decide(properties, () -> StoredSealedKeys.read(jdbc));
                connection.commit();
                return chosen;
            } catch (RuntimeException failed) {
                connection.rollback();
                throw failed;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        } catch (SQLException | DataAccessException failed) {
            // No lock, so no decision to make one: the stored rows count as unreadable, which
            // makes no key and refuses the one in hand (fails closed).
            log.warn(
                    "could not lock the connections key decision type={}",
                    failed.getClass().getSimpleName());
            return decide(
                    properties,
                    () -> {
                        throw new IllegalStateException("the database could not be locked");
                    });
        }
    }

    private SecretSealer decide(
            BankConnectionsProperties properties, ConnectionsKeyFile.StoredKeyIds stored) {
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
