package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProviderUrlPolicyTest {

    private final ProviderUrlPolicy policy = new ProviderUrlPolicy(List.of());

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://bridge.simplefin.org/c",
                "ftp://bridge.simplefin.org/c",
                "https://bridge.simplefin.org:8443/c",
                "https://bridge.simplefin.org./c",
                "https://bridge.simplefin.org.evil.test/c",
                "https://evilbridge.simplefin.org/c",
                "https://sub.bridge.simplefin.org/c",
                "https://127.0.0.1/c",
                "https://2130706433/c",
                "https://[::1]/c",
                "https://u:p@bridge.simplefin.org/c",
                "https://@bridge.simplefin.org/c",
                "https://bridge.simplefin.org@evil.test/c",
                "https://evil.test\\@bridge.simplefin.org/c",
                "https://bridge.simplefin.org/c?x=1",
                "https://bridge.simplefin.org/c?",
                "https://bridge.simplefin.org/c#x",
                "https://bridge.simplefin.org/c\r\nHost: evil",
                "https://bridge.simplefin%2eorg/c",
                "https:bridge.simplefin.org",
                "//bridge.simplefin.org/c",
                "bridge.simplefin.org/c",
                ""
            })
    void refusesAClaimUrl(String url) {
        assertThat(policy.claimUrl(url)).isEmpty();
    }

    @Test
    void allowsAClaimUrlOnTheDefaultHosts() {
        assertThat(policy.claimUrl("https://bridge.simplefin.org/simplefin/claim/abc"))
                .hasValueSatisfying(e -> assertThat(e.path()).isEqualTo("/simplefin/claim/abc"));
        assertThat(policy.claimUrl("HTTPS://Beta-Bridge.SimpleFIN.org:443/c"))
                .hasValueSatisfying(
                        e -> assertThat(e.host()).isEqualTo("beta-bridge.simplefin.org"));
        assertThat(policy.claimUrl("https://bridge.simplefin.org/" + "a".repeat(3000))).isEmpty();
        assertThat(policy.claimUrl(null)).isEmpty();
    }

    @Test
    void turnsAnAccessUrlsUserInfoIntoAHeader() {
        ProviderUrlPolicy.Access access =
                policy.accessUrl("https://us%40er:p+a%3Ass@bridge.simplefin.org/simplefin")
                        .orElseThrow();

        assertThat(access.authorization())
                .isEqualTo(
                        "Basic "
                                + Base64.getEncoder()
                                        .encodeToString(
                                                "us@er:p+a:ss".getBytes(StandardCharsets.UTF_8)));
        assertThat(access.endpoint().host()).isEqualTo("bridge.simplefin.org");
        assertThat(access.toString() + access.endpoint()).doesNotContain("Basic", "simplefin/");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://bridge.simplefin.org/simplefin",
                "https://useronly@bridge.simplefin.org/simplefin",
                "https://:pass@bridge.simplefin.org/simplefin",
                "https://u:p@evil.test/simplefin",
                "https://u:p@bridge.simplefin.org/simplefin?a=b"
            })
    void refusesAnAccessUrl(String url) {
        assertThat(policy.accessUrl(url)).isEmpty();
    }

    @Test
    void replacesTheDefaultsWithTheConfiguredHosts() {
        ProviderUrlPolicy own = new ProviderUrlPolicy(List.of(" Bridge.Example.test ", ""));

        assertThat(own.hosts()).containsExactly("bridge.example.test");
        assertThat(own.claimUrl("https://bridge.simplefin.org/c")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://u:p@SENTINEL.test/x",
                "*.simplefin.org",
                "10.0.0.1",
                "host:8443",
                "host.",
                "[::1]"
            })
    void refusesAnAllowlistEntryThatIsNotAHostName(String entry) {
        assertThatThrownBy(() -> new ProviderUrlPolicy(List.of(entry)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("SENTINEL");
    }
}
