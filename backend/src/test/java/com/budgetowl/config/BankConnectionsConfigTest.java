package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.budgetowl.bank.service.BankDataProvider;
import com.budgetowl.bank.service.ConnectionsKeySource;
import com.budgetowl.bank.service.ProviderUrlPolicy;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.StoredSealedKeys;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.Base64;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class BankConnectionsConfigTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(BankConnectionsConfig.class)
                    .withBean(Clock.class, Clock::systemUTC);

    @Test
    void isOffWithNothingSetAndUsesTheDefaultHosts() {
        runner.run(
                context -> {
                    assertThat(context.getBean(SecretSealer.class).isConfigured()).isFalse();
                    assertThat(context.getBean(ProviderUrlPolicy.class).hosts())
                            .containsExactlyInAnyOrderElementsOf(
                                    ProviderUrlPolicy.DEFAULT_SIMPLEFIN_HOSTS);
                    assertThat(context).hasSingleBean(BankDataProvider.class);
                });
    }

    @Test
    void readsTheKeyAndACommaSeparatedAllowlist() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);

        runner.withPropertyValues(
                        "budgetowl.connections.key=" + key,
                        "budgetowl.connections.simplefin-hosts=a.test,b.test")
                .run(
                        context -> {
                            assertThat(context.getBean(SecretSealer.class).isConfigured()).isTrue();
                            assertThat(context.getBean(ProviderUrlPolicy.class).hosts())
                                    .containsExactlyInAnyOrder("a.test", "b.test");
                            assertThat(context.getBean(BankConnectionsProperties.class).toString())
                                    .doesNotContain(key);
                        });
    }

    @Test
    void makesItsOwnKeyInTheKeyFolderWhenNoKeyIsSet(@TempDir Path temporary) {
        Path folder = temporary.resolve("keys");

        runner.withPropertyValues("budgetowl.connections.key-dir=" + folder)
                .run(
                        context -> {
                            SecretSealer sealer = context.getBean(SecretSealer.class);
                            assertThat(sealer.isConfigured()).isTrue();
                            assertThat(sealer.source()).isEqualTo(ConnectionsKeySource.MANAGED);
                            assertThat(folder.resolve(ConnectionsKeyFile.FILE_NAME))
                                    .isRegularFile();
                        });
    }

    @Test
    void startsWithBankConnectionsUnavailableWhenTheKeyFolderCannotBeUsed(@TempDir Path temporary) {
        Path nowhere = temporary.resolve("missing").resolve("keys");

        runner.withPropertyValues("budgetowl.connections.key-dir=" + nowhere)
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            SecretSealer sealer = context.getBean(SecretSealer.class);
                            assertThat(sealer.isConfigured()).isFalse();
                            assertThat(sealer.source()).isEqualTo(ConnectionsKeySource.UNAVAILABLE);
                        });
    }

    @Test
    void stopsStartupForAMalformedKeyWithoutRepeatingIt() {
        runner.withPropertyValues("budgetowl.connections.key=SENTINEL-bad-key")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            StringWriter trace = new StringWriter();
                            context.getStartupFailure().printStackTrace(new PrintWriter(trace));
                            assertThat(trace.toString())
                                    .contains("BUDGETOWL_CONNECTIONS_KEY is set but")
                                    .doesNotContain("SENTINEL");
                        });
    }

    @Test
    void decidesUnderTheAdvisoryLockReadingTheStoredRowsBeforeMakingAKey(@TempDir Path temporary)
            throws Exception {
        Path folder = temporary.resolve("keys");
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet nothingStored = mock(ResultSet.class);
        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(nothingStored);

        runner.withBean(DataSource.class, () -> source)
                .withPropertyValues("budgetowl.connections.key-dir=" + folder)
                .run(
                        context -> {
                            assertThat(context.getBean(SecretSealer.class).source())
                                    .isEqualTo(ConnectionsKeySource.MANAGED);
                            assertThat(folder.resolve(ConnectionsKeyFile.FILE_NAME))
                                    .isRegularFile();
                        });

        InOrder order = inOrder(connection, statement);
        order.verify(connection).setAutoCommit(false);
        order.verify(statement)
                .execute(
                        "SELECT pg_advisory_xact_lock("
                                + BankConnectionsConfig.STARTUP_DECISION_LOCK
                                + ")");
        order.verify(statement).executeQuery(StoredSealedKeys.KEY_IDS);
        order.verify(connection).commit();
        order.verify(connection).setAutoCommit(true);
    }

    @Test
    void makesNoKeyAndRefusesTheVariableWhenTheDecisionCannotBeLocked(@TempDir Path temporary)
            throws Exception {
        Path folder = temporary.resolve("keys");
        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenThrow(new SQLException("down"));
        String key = Base64.getEncoder().encodeToString(new byte[32]);

        runner.withBean(DataSource.class, () -> source)
                .withPropertyValues("budgetowl.connections.key-dir=" + folder)
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context.getBean(SecretSealer.class).isConfigured())
                                    .isFalse();
                            assertThat(folder.resolve(ConnectionsKeyFile.FILE_NAME)).doesNotExist();
                        });
        runner.withBean(DataSource.class, () -> source)
                .withPropertyValues("budgetowl.connections.key=" + key)
                .run(
                        context ->
                                assertThat(context.getBean(SecretSealer.class).isConfigured())
                                        .isFalse());
    }
}
