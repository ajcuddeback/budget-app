package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.service.BankDataProvider;
import com.budgetowl.bank.service.ConnectionsKeySource;
import com.budgetowl.bank.service.ProviderUrlPolicy;
import com.budgetowl.bank.service.SecretSealer;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
}
