package com.budgetowl.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.connections.*} (ADR-0066). Set by the environment and nothing else.
 *
 * <p>Nothing is validated here, on purpose: a rejection during binding is reported by Spring Boot
 * <em>with the value it rejected</em>, which for these is the key. {@code SecretSealer} and {@code
 * ProviderUrlPolicy} validate, and their messages repeat nothing.
 *
 * @param key {@code BUDGETOWL_CONNECTIONS_KEY}: base64 of 32 bytes. Empty means the feature is off
 * @param keyPrevious {@code BUDGETOWL_CONNECTIONS_KEY_PREVIOUS}: set only while rotating
 * @param simplefinHosts {@code BUDGETOWL_SIMPLEFIN_HOSTS}: comma-separated host names replacing the
 *     SimpleFIN Bridge defaults. Empty means the defaults
 */
@ConfigurationProperties("budgetowl.connections")
public record BankConnectionsProperties(
        @DefaultValue("") String key,
        @DefaultValue("") String keyPrevious,
        @DefaultValue("") List<String> simplefinHosts) {

    @Override
    public String toString() {
        return "BankConnectionsProperties[redacted]";
    }
}
