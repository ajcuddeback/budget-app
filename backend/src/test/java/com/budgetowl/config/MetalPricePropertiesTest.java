package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Where the server may connect is decided at start-up, and only an https host passes (ADR-0050).
 */
class MetalPricePropertiesTest {

    private static MetalPriceProperties with(String url) {
        return new MetalPriceProperties(
                URI.create(url),
                true,
                Duration.ofMinutes(5),
                Duration.ofHours(4),
                Duration.ofMinutes(30),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10));
    }

    @Test
    void the_default_provider_is_accepted_and_named_by_its_host() {
        assertThat(with("https://api.gold-api.com").host()).isEqualTo("api.gold-api.com");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://api.gold-api.com",
                "ftp://api.gold-api.com",
                "file:///etc/passwd",
                "https:///price",
                "https://user:pass@api.gold-api.com",
                "https://api.gold-api.com?redirect=http://169.254.169.254",
                "https://api.gold-api.com#x"
            })
    void anything_but_a_plain_https_host_is_refused(String url) {
        assertThatThrownBy(() -> with(url)).isInstanceOf(IllegalArgumentException.class);
    }
}
