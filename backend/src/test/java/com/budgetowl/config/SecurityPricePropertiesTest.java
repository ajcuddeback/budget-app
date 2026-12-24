package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Where the server may connect, and with what key, is decided at start-up (ADR-0071). */
class SecurityPricePropertiesTest {

    private static SecurityPriceProperties with(String url, String key) {
        return new SecurityPriceProperties(
                URI.create(url),
                key,
                true,
                Duration.ofMinutes(15),
                Duration.ofHours(12),
                100,
                500,
                Duration.ofSeconds(5),
                Duration.ofSeconds(10));
    }

    @Test
    void the_default_provider_is_accepted_and_named_by_its_host() {
        assertThat(with("https://api.tiingo.com", "").host()).isEqualTo("api.tiingo.com");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://api.tiingo.com",
                "file:///etc/passwd",
                "https:///tiingo",
                "https://user:pass@api.tiingo.com",
                "https://api.tiingo.com?redirect=http://169.254.169.254",
                "https://api.tiingo.com#x"
            })
    void anything_but_a_plain_https_host_is_refused(String url) {
        assertThatThrownBy(() -> with(url, "")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "has space inside", "line\nbreak", "semi;colon:value"})
    void a_key_that_could_not_be_a_plain_header_value_stops_the_start_and_is_not_printed(
            String key) {
        assertThatThrownBy(() -> with("https://api.tiingo.com", key))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(key);
    }

    @Test
    void an_empty_or_blank_key_means_none_and_a_good_key_is_never_printed() {
        assertThat(with("https://api.tiingo.com", "   ").apiKey()).isEmpty();
        SecurityPriceProperties keyed = with("https://api.tiingo.com", " abcdef0123456789 ");
        assertThat(keyed.apiKey()).isEqualTo("abcdef0123456789");
        assertThat(keyed.toString()).doesNotContain("abcdef0123456789");
    }
}
