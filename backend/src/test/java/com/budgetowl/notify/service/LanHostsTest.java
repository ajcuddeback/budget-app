package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The administrator's home-network list (ADR-0074 decision 3). */
class LanHostsTest {

    @Test
    void normalisesAndDropsDuplicates() throws Exception {
        assertThat(
                        LanHosts.checked(
                                List.of(
                                        " NTFY.lan ",
                                        "ntfy.lan",
                                        "192.168.1.20:08080",
                                        "[FD00::5]:8443")))
                .containsExactly("ntfy.lan", "192.168.1.20:8080", "[fd00:0:0:0:0:0:0:5]:8443");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "localhost",
                "nas.localhost",
                "127.0.0.1",
                "169.254.169.254",
                "172.17.0.1",
                "8.8.8.8",
                "ntfy.lan:22",
                "ntfy.lan:70000",
                "ntfy.lan:http",
                "https://ntfy.lan",
                "ntfy.lan/path",
                "[::1]:8080",
                "[fd00:ec2::254]",
                "[fd20:ce::254]",
                "two words"
            })
    void refusesAnEntryThatCouldOnlyReachSomewhereAlwaysRefused(String entry) {
        assertThatThrownBy(() -> LanHosts.checked(List.of("ntfy.lan", entry)))
                .isInstanceOfSatisfying(
                        LanHosts.Refused.class,
                        refused -> assertThat(refused.index()).isEqualTo(1));
    }

    @Test
    void takesAtMostTen() {
        List<String> eleven =
                java.util.stream.IntStream.range(0, 11).mapToObj(i -> "host" + i + ".lan").toList();

        assertThatThrownBy(() -> LanHosts.checked(eleven)).isInstanceOf(LanHosts.Refused.class);
        assertThat(LanHosts.MAXIMUM).isEqualTo(10);
    }

    @Test
    void listsOnlyTheExactHostAndPort() {
        LanHosts lan = LanHosts.of(List.of("192.168.1.20:8080", "ntfy.lan"));

        assertThat(lan.lists(new NotificationTarget(false, "192.168.1.20", 8080, "/"))).isTrue();
        assertThat(lan.lists(new NotificationTarget(false, "192.168.1.20", 8081, "/"))).isFalse();
        assertThat(lan.lists(new NotificationTarget(true, "192.168.1.21", 8080, "/"))).isFalse();
        assertThat(lan.lists(new NotificationTarget(true, "ntfy.lan", 443, "/"))).isTrue();
        assertThat(lan.lists(new NotificationTarget(false, "ntfy.lan", 80, "/"))).isTrue();
        assertThat(lan.lists(new NotificationTarget(true, "ntfy.lan", 2586, "/"))).isFalse();
    }

    @Test
    void anEmptyListListsNothing() {
        assertThat(LanHosts.of(Collections.emptyList()).isEmpty()).isTrue();
        assertThat(LanHosts.none().lists(new NotificationTarget(true, "ntfy.lan", 443, "/")))
                .isFalse();
    }

    @Test
    void anIpv6EntryMatchesHoweverTheAddressIsWritten() throws Exception {
        List<String> stored = LanHosts.checked(List.of("[FD00:0:0:0:0:0:0:5]:8443"));
        LanHosts lan = LanHosts.of(stored);

        assertThat(stored).containsExactly("[fd00:0:0:0:0:0:0:5]:8443");
        assertThat(lan.lists(new NotificationTarget(true, "fd00::5", 8443, "/"))).isTrue();
        assertThat(
                        LanHosts.of(List.of("[fd00::5]:8443"))
                                .lists(
                                        new NotificationTarget(
                                                true, "fd00:0:0:0:0:0:0:5", 8443, "/")))
                .isTrue();
    }
}
