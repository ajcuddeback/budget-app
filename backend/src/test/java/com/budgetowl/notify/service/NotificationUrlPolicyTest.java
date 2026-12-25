package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NotificationUrlPolicyTest {

    @Test
    void anNtfyServerAndTopicBecomeThePostUrlAndShowOnlyTheHost() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.ntfy(
                        "https://ntfy.example.org/", "budget_owl-1", LanHosts.none());

        assertThat(target.url()).isEqualTo("https://ntfy.example.org/budget_owl-1");
        assertThat(target.displayHost()).isEqualTo("ntfy.example.org");
        assertThat(target.toString()).doesNotContain("budget_owl-1");
    }

    @Test
    void keepsAServerPathAndAnUnusualPort() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.ntfy(
                        "https://example.org:8443/ntfy", "alerts", LanHosts.none());

        assertThat(target.url()).isEqualTo("https://example.org:8443/ntfy/alerts");
        assertThat(target.displayHost()).isEqualTo("example.org:8443");
    }

    @Test
    void aWebhookMayCarryAQuery() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.webhook(
                        "https://hooks.example.org/in?key=abc", LanHosts.none());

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
        assertThatThrownBy(() -> NotificationUrlPolicy.ntfy(url, "alerts", LanHosts.none()))
                .isInstanceOfSatisfying(
                        NotificationUrlPolicy.Refused.class,
                        refused -> assertThat(refused.field()).isEqualTo("serverUrl"))
                .hasMessageNotContaining("example");
    }

    private static LanHosts listing(String... entries) {
        return LanHosts.of(List.of(entries));
    }

    @Test
    void acceptsPlainHttpOnlyToAListedHostAndPort() throws Exception {
        assertThatThrownBy(
                        () ->
                                NotificationUrlPolicy.ntfy(
                                        "http://192.168.1.10:2586", "a", LanHosts.none()))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
        assertThatThrownBy(
                        () ->
                                NotificationUrlPolicy.ntfy(
                                        "http://192.168.1.10:2587",
                                        "a",
                                        listing("192.168.1.10:2586")))
                .as("a listed host on another port")
                .isInstanceOf(NotificationUrlPolicy.Refused.class);

        NotificationTarget target =
                NotificationUrlPolicy.ntfy(
                        "http://192.168.1.10:2586", "a", listing("192.168.1.10:2586"));

        assertThat(target.https()).isFalse();
        assertThat(target.url()).isEqualTo("http://192.168.1.10:2586/a");
    }

    @Test
    void anEntryWithoutAPortMeansTheSchemesOwn() throws Exception {
        LanHosts lan = listing("ntfy.lan");

        assertThat(NotificationUrlPolicy.ntfy("https://ntfy.lan", "a", lan).host())
                .isEqualTo("ntfy.lan");
        assertThat(NotificationUrlPolicy.ntfy("http://ntfy.lan", "a", lan).https()).isFalse();
        assertThatThrownBy(() -> NotificationUrlPolicy.ntfy("http://ntfy.lan:2586", "a", lan))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://db/hook", "https://api:8443/x", "https://ntfy/a"})
    void refusesASingleLabelNameUnlessItIsListed(String url) throws Exception {
        assertThatThrownBy(() -> NotificationUrlPolicy.webhook(url, LanHosts.none()))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
        assertThatThrownBy(() -> NotificationUrlPolicy.webhook(url, listing("other")))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
    }

    @Test
    void acceptsASingleLabelNameThatIsListedExactly() throws Exception {
        assertThat(
                        NotificationUrlPolicy.webhook("https://ntfy:8443/a", listing("ntfy:8443"))
                                .host())
                .isEqualTo("ntfy");
    }

    @Test
    void acceptsABracketedIpv6Literal() throws Exception {
        NotificationTarget target =
                NotificationUrlPolicy.webhook(
                        "https://[fd00::5]:8443/h", listing("[fd00::5]:8443"));

        assertThat(target.host()).isEqualTo("fd00::5");
        assertThat(target.displayHost()).isEqualTo("[fd00::5]:8443");
        assertThat(target.url()).isEqualTo("https://[fd00::5]:8443/h");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "has space", "slash/inside", "dot.inside", "é"})
    void refusesATopicNtfyWouldNotAccept(String topic) {
        assertThatThrownBy(
                        () ->
                                NotificationUrlPolicy.ntfy(
                                        "https://ntfy.example.org", topic, LanHosts.none()))
                .isInstanceOfSatisfying(
                        NotificationUrlPolicy.Refused.class,
                        refused -> assertThat(refused.field()).isEqualTo("topic"));
    }

    @Test
    void refusesATopicLongerThanSixtyFour() {
        assertThatThrownBy(
                        () ->
                                NotificationUrlPolicy.ntfy(
                                        "https://ntfy.example.org",
                                        "a".repeat(65),
                                        LanHosts.none()))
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

        assertThatThrownBy(() -> NotificationUrlPolicy.webhook(url, LanHosts.none()))
                .isInstanceOf(NotificationUrlPolicy.Refused.class);
    }

    @Test
    void aStoredHttpUrlNoLongerPassesOnceItsHostLeavesTheList() {
        assertThat(NotificationUrlPolicy.stored("http://192.168.1.10/a", listing("192.168.1.10")))
                .isPresent();
        assertThat(NotificationUrlPolicy.stored("http://192.168.1.10/a", LanHosts.none()))
                .isEmpty();
    }

    @Test
    void aTokenIsKeptOnlyForTheSameSchemeHostAndPort() throws Exception {
        LanHosts lan = listing("192.168.1.10", "192.168.1.10:8443");
        NotificationTarget target =
                NotificationUrlPolicy.ntfy("https://192.168.1.10:8443", "a", lan);

        assertThat(
                        target.sameServer(
                                NotificationUrlPolicy.ntfy("https://192.168.1.10:8443/", "b", lan)))
                .isTrue();
        assertThat(
                        target.sameServer(
                                NotificationUrlPolicy.ntfy("http://192.168.1.10:8443", "a", lan)))
                .as("https to http on the same host and port never keeps the token")
                .isFalse();
        assertThat(target.sameServer(NotificationUrlPolicy.ntfy("http://192.168.1.10", "a", lan)))
                .isFalse();
        assertThat(
                        target.sameServer(
                                NotificationUrlPolicy.ntfy(
                                        "https://evil.example.org", "a", LanHosts.none())))
                .isFalse();
    }
}
