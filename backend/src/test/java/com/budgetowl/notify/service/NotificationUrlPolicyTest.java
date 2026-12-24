package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NotificationUrlPolicyTest {

    @Test
    void anNtfyServerAndTopicBecomeThePostUrlAndShowOnlyTheHost() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.ntfy("https://ntfy.example.org/", "budget_owl-1", false);

        assertThat(target.url()).isEqualTo("https://ntfy.example.org/budget_owl-1");
        assertThat(target.displayHost()).isEqualTo("ntfy.example.org");
        assertThat(target.toString()).doesNotContain("budget_owl-1");
    }

    @Test
    void keepsAServerPathAndAnUnusualPort() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.ntfy("https://example.org:8443/ntfy", "alerts", false);

        assertThat(target.url()).isEqualTo("https://example.org:8443/ntfy/alerts");
        assertThat(target.displayHost()).isEqualTo("example.org:8443");
    }

    @Test
    void aWebhookMayCarryAQuery() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.webhook("https://hooks.example.org/in?key=abc", false);

        assertThat(target.url()).isEqualTo("https://hooks.example.org/in?key=abc");
        assertThat(target.displayHost()).isEqualTo("hooks.example.org");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://ntfy.example.org",
                "ftp://ntfy.example.org",
                "https://user:pass@ntfy.example.org",
                "https://ntfy.example.org/#frag",
                "https://ntfy.example.org?q=1",
                "https://localhost",
                "https://budget.localhost",
                "https://ntfy.example.org:25",
                "https://ntfy.example.org:0",
                "https://ntfy.example.org:70000",
                "https://ntfy.exa mple.org",
                "https://ntfy.éxample.org",
                "https://1.2.3",
                "https://0x7f.0.0.1",
                "https://017700000001",
                "//ntfy.example.org",
                ""
            })
    void refusesAnNtfyServerThatIsNotAPlainHttpsServerUrl(String url) {
        assertThatThrownBy(() -> NotificationUrlPolicy.ntfy(url, "alerts", false))
                .isInstanceOfSatisfying(
                        NotificationUrlPolicy.Refused.class,
                        refused -> assertThat(refused.field()).isEqualTo("serverUrl"))
                .hasMessageNotContaining("example");
    }

    @Test
    void acceptsPlainHttpOnlyWithTheHomeNetworkSwitch() throws Exception {
        assertThatThrownBy(() -> NotificationUrlPolicy.ntfy("http://192.168.1.10:2586", "a", false))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);

        NotificationTarget target =
                NotificationUrlPolicy.ntfy("http://192.168.1.10:2586", "a", true);

        assertThat(target.https()).isFalse();
        assertThat(target.url()).isEqualTo("http://192.168.1.10:2586/a");
    }

    @Test
    void acceptsABracketedIpv6Literal() throws Exception {
        NotificationTarget target = NotificationUrlPolicy.webhook("https://[fd00::5]:8443/h", true);

        assertThat(target.host()).isEqualTo("fd00::5");
        assertThat(target.displayHost()).isEqualTo("[fd00::5]:8443");
        assertThat(target.url()).isEqualTo("https://[fd00::5]:8443/h");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "has space", "slash/inside", "dot.inside", "é"})
    void refusesATopicNtfyWouldNotAccept(String topic) {
        assertThatThrownBy(
                        () -> NotificationUrlPolicy.ntfy("https://ntfy.example.org", topic, false))
                .isInstanceOfSatisfying(
                        NotificationUrlPolicy.Refused.class,
                        refused -> assertThat(refused.field()).isEqualTo("topic"));
    }

    @Test
    void refusesATopicLongerThanSixtyFour() {
        assertThatThrownBy(
                        () ->
                                NotificationUrlPolicy.ntfy(
                                        "https://ntfy.example.org", "a".repeat(65), false))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "two words", "line\nbreak"})
    void refusesATokenThatCouldSplitAHeader(String token) {
        assertThatThrownBy(() -> NotificationUrlPolicy.requireToken(token))
                .isInstanceOfSatisfying(
                        NotificationUrlPolicy.Refused.class,
                        refused -> assertThat(refused.field()).isEqualTo("token"));
    }

    @Test
    void refusesAUrlLongerThanTheLimit() {
        String url = "https://hooks.example.org/" + "a".repeat(2048);

        assertThatThrownBy(() -> NotificationUrlPolicy.webhook(url, false))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
    }

    @Test
    void aStoredHttpUrlNoLongerPassesOnceTheHomeNetworkSwitchIsOff() {
        assertThat(NotificationUrlPolicy.stored("http://192.168.1.10/a", true)).isPresent();
        assertThat(NotificationUrlPolicy.stored("http://192.168.1.10/a", false)).isEmpty();
    }

    @Test
    void aTokenIsKeptOnlyForTheSameHostAndPort() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.ntfy("https://ntfy.example.org", "a", false);

        assertThat(target.sameServerAs("ntfy.example.org")).isTrue();
        assertThat(target.sameServerAs("NTFY.example.org")).isTrue();
        assertThat(target.sameServerAs("ntfy.example.org:8443")).isFalse();
        assertThat(target.sameServerAs("evil.example.org")).isFalse();
    }
}
