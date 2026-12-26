package com.budgetowl.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.connections.*} (ADR-0066, ADR-0077). Set by the environment and nothing else.
 *
 * <p>Nothing is validated here, on purpose: a rejection during binding is reported by Spring Boot
 * <em>with the value it rejected</em>, which for these is the key. {@code SecretSealer} and {@code
 * ProviderUrlPolicy} validate, and their messages repeat nothing.
 *
 * @param key {@code BUDGETOWL_CONNECTIONS_KEY}: base64 of 32 bytes. Empty means the server uses the
 *     key in its own key folder, making one there first if it has none (ADR-0077)
 * @param keyPrevious {@code BUDGETOWL_CONNECTIONS_KEY_PREVIOUS}: set only while rotating
 * @param keyDir {@code BUDGETOWL_KEY_DIR}: the folder the server keeps its own key in. Empty or
 *     blank means {@value #DEFAULT_KEY_DIR}, as when it is not set: a variable left empty in a
 *     {@code .env} must not quietly leave the server without a key
 * @param simplefinHosts {@code BUDGETOWL_SIMPLEFIN_HOSTS}: comma-separated host names replacing the
 *     SimpleFIN Bridge defaults. Empty means the defaults
 */
@ConfigurationProperties("budgetowl.connections")
public record BankConnectionsProperties(
        @DefaultValue("") String key,
        @DefaultValue("") String keyPrevious,
        @DefaultValue(DEFAULT_KEY_DIR) String keyDir,
        @DefaultValue("") List<String> simplefinHosts) {

    /** Where the server keeps its own key when nothing else is said. */
    public static final String DEFAULT_KEY_DIR = "/var/lib/budgetowl/keys";

    public BankConnectionsProperties {
        if (keyDir == null || keyDir.isBlank()) {
            keyDir = DEFAULT_KEY_DIR;
        }
    }

    @Override
    public String toString() {
        return "BankConnectionsProperties[redacted]";
    }
}
