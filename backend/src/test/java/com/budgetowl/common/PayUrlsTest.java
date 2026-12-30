package com.budgetowl.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PayUrlsTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://www.autofin.com/account/payment",
                "HTTPS://Example.com",
                "https://pay.example.co.uk/bill?id=42#top",
                "https://203.0.113.7/pay",
                "http://localhost:8080/pay",
                "http://router/pay",
                "http://nas.local/pay",
                "http://printer.lan",
                "http://owl.home.arpa",
                "http://billing.internal",
                "http://192.168.1.20/pay",
                "http://10.0.0.5",
                "http://172.16.4.1",
                "http://127.0.0.1:3000",
                "http://169.254.1.1",
                "http://[::1]:8080/",
                "http://[fd12:3456:789a::1]/",
                "http://[fe80::1]/"
            })
    void accepts_https_anywhere_and_http_only_at_home(String url) {
        assertThat(PayUrls.isAcceptable(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "javascript:alert(1)",
                "JavaScript://example.com/%0aalert(1)",
                "data:text/html,<script>alert(1)</script>",
                "file:///etc/passwd",
                "mailto:billing@example.com",
                "ftp://example.com",
                "http://example.com",
                "http://8.8.8.8",
                "http://172.32.0.1",
                "http://[2001:db8::1]/",
                "https://user:secret@example.com",
                "https://user@example.com",
                "//example.com/pay",
                "example.com",
                "https:/example.com",
                "https://",
                " https://example.com",
                "https://exa mple.com",
                "https://example.com/\\evil",
                "https://exämple.com"
            })
    void refuses_everything_else(String url) {
        assertThat(PayUrls.isAcceptable(url)).isFalse();
    }

    /**
     * A browser reads a leading-zero octet as octal, and a bare integer or a hex form as an IPv4
     * address, so each of these goes to a public address however private it looks. Plain http is
     * allowed only for the canonical dotted-quad spelling.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://010.8.8.8/", // octal: 8.8.8.8
                "http://172.016.0.1/", // octal: 172.14.0.1
                "http://10.08.0.1/",
                "http://192.168.01.1/",
                "http://127.0.0.01/",
                "http://010.0.0.1/",
                "http://167772161/", // decimal integer: 10.0.0.1, but not this spelling
                "http://134744072/", // decimal integer: 8.8.8.8
                "http://0x0a.0.0.1/", // hex octet
                "http://0x0a000001/", // hex integer
                "http://0X08080808/",
                "http://0x/",
                "http://10.1/", // short form
                "http://10.0.0.1./", // trailing dot
                "http://nas.local.10/"
            })
    void refuses_http_to_a_non_canonical_ip_address(String url) {
        assertThat(PayUrls.isAcceptable(url)).isFalse();
    }

    @org.junit.jupiter.api.Test
    void refuses_an_address_over_the_cap() {
        String path = "a".repeat(PayUrls.MAX_LENGTH);
        assertThat(PayUrls.isAcceptable("https://example.com/" + path)).isFalse();
    }

    @org.junit.jupiter.api.Test
    void shows_the_host_without_www() {
        assertThat(PayUrls.host("https://WWW.AutoFin.com/pay")).isEqualTo("autofin.com");
        assertThat(PayUrls.host("http://nas.local:5000/x")).isEqualTo("nas.local");
        assertThat(PayUrls.host(null)).isNull();
    }
}
