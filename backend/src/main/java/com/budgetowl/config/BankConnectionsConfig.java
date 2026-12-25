package com.budgetowl.config;

import com.budgetowl.bank.service.BankDataProvider;
import com.budgetowl.bank.service.ProviderUrlPolicy;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bank.service.SimpleFinProvider;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring for bank connections (ADR-0066). Creating these makes no outbound call: nothing does until
 * an owner connects.
 */
@Configuration
@EnableConfigurationProperties(BankConnectionsProperties.class)
public class BankConnectionsConfig {

    /**
     * The variable's key, or else the server's own (ADR-0077). Fails startup for a variable that is
     * set but malformed; a key file that cannot be used leaves the feature unavailable instead.
     */
    @Bean
    SecretSealer secretSealer(BankConnectionsProperties properties) {
        ConnectionsKeyFile.Resolved resolved =
                new ConnectionsKeyFile().resolve(properties.key(), properties.keyDir());
        return SecretSealer.fromBase64(resolved.key(), resolved.source(), properties.keyPrevious());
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
