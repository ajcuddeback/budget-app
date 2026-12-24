package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.instance.service.SecurityPriceSource.Quote;
import com.budgetowl.instance.service.SecurityPriceSource.Unavailable;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tiingo's answer is distrusted, and the request carries the ticker and the self-hoster's key and
 * nothing else (ADR-0071). Against a local server on the loopback address: nothing here reaches the
 * internet.
 */
class TiingoPriceSourceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");

    private static final String KEY = "test-key-0123456789";

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile byte[] answer = new byte[0];
    private volatile String location;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    requests.add(
                            exchange.getRequestMethod()
                                    + " "
                                    + exchange.getRequestURI()
                                    + " cookie="
                                    + exchange.getRequestHeaders().getFirst("Cookie")
                                    + " authorization="
                                    + exchange.getRequestHeaders().getFirst("Authorization")
                                    + " body="
                                    + exchange.getRequestBody().readAllBytes().length);
                    if (location != null) {
                        exchange.getResponseHeaders().add("Location", location);
                    }
                    exchange.sendResponseHeaders(status, answer.length == 0 ? -1 : answer.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(answer);
                    }
                });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private TiingoPriceSource source(String key) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(Duration.ofSeconds(2))
                        .build();
        return new TiingoPriceSource(
                http,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"),
                key,
                Duration.ofSeconds(2),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void answer(String json) {
        answer = json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void asks_for_one_ticker_in_the_path_with_the_key_as_a_header_and_nothing_else()
            throws Exception {
        answer(
                """
                [{"date":"2026-12-22T00:00:00.000Z","close":312.45,"high":313,"low":309.1,
                  "open":310,"volume":1234567,"adjClose":312.45,"divCash":0.0,"splitFactor":1.0}]
                """);

        Quote quote = source(KEY).fetch("BRK.B");

        assertThat(requests)
                .containsExactly(
                        "GET /tiingo/daily/brk-b/prices cookie=null authorization=Token "
                                + KEY
                                + " body=0");
        assertThat(quote.price()).isEqualByComparingTo("312.45");
        assertThat(quote.takenAt()).isEqualTo(Instant.parse("2026-12-22T00:00:00Z"));
        assertThat(quote.symbol()).isEqualTo("BRK.B");
    }

    @Test
    void without_a_key_nothing_is_asked() {
        TiingoPriceSource none = source("");

        assertThat(none.configured()).isFalse();
        assertThatThrownBy(() -> none.fetch("VTI"))
                .isInstanceOf(Unavailable.class)
                .hasMessage("no-key");
        assertThat(requests).isEmpty();
    }

    @Test
    void the_last_day_of_the_answer_is_the_price_and_its_text_is_kept_exactly() throws Exception {
        byte[] body =
                """
                [{"date":"2026-12-21T00:00:00+00:00","close":1.5},
                 {"date":"2026-12-22T00:00:00+00:00","close":28.10000001}]
                """
                        .getBytes(StandardCharsets.UTF_8);

        Quote quote = TiingoPriceSource.parse("VTI", body, NOW);

        assertThat(quote.price().toPlainString()).isEqualTo("28.10000001");
        assertThat(quote.takenAt()).isEqualTo(Instant.parse("2026-12-22T00:00:00Z"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e600000000", "1E5", "-1", "1.5e2", "12345678", "1.123456789"})
    void a_close_that_is_not_plain_decimal_text_is_refused_before_it_is_a_number(String close) {
        byte[] body =
                ("[{\"date\":\"2026-12-22T00:00:00Z\",\"close\":" + close + "}]")
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> TiingoPriceSource.parse("VTI", body, NOW))
                .isInstanceOf(Unavailable.class)
                .hasMessage("price-not-plain");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"close\":1}",
                "[]",
                "[{\"date\":\"2026-12-22T00:00:00Z\"}]",
                "[{\"close\":12}]",
                "[{\"date\":\"yesterday\",\"close\":12}]",
                "[{\"date\":\"2026-12-22T00:00:00Z\",\"close\":\"12\"}]",
                "[1,2]",
                "not json"
            })
    void an_answer_that_is_not_a_dated_close_is_refused(String json) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> TiingoPriceSource.parse("VTI", body, NOW))
                .isInstanceOf(Unavailable.class);
    }

    @Test
    void a_close_from_weeks_ago_is_a_ticker_that_stopped_trading_and_is_refused() {
        byte[] body =
                "[{\"date\":\"2026-11-01T00:00:00Z\",\"close\":12}]"
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> TiingoPriceSource.parse("VTI", body, NOW))
                .isInstanceOf(Unavailable.class)
                .hasMessage("stale");
    }

    @Test
    void a_close_dated_in_the_future_is_refused() {
        byte[] body =
                "[{\"date\":\"2026-12-30T00:00:00Z\",\"close\":12}]"
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> TiingoPriceSource.parse("VTI", body, NOW))
                .isInstanceOf(Unavailable.class)
                .hasMessage("future");
    }

    @Test
    void a_non_200_is_unavailable() {
        status = 404;
        answer("{\"detail\":\"Error: Ticker 'VTI' not found\"}");

        assertThatThrownBy(() -> source(KEY).fetch("VTI"))
                .isInstanceOf(Unavailable.class)
                .hasMessage("status");
    }

    @Test
    void a_redirect_is_not_followed() {
        status = 302;
        location = "http://127.0.0.1:1/internal";

        assertThatThrownBy(() -> source(KEY).fetch("VTI")).isInstanceOf(Unavailable.class);
        assertThat(requests).hasSize(1);
    }

    @Test
    void a_body_over_the_cap_is_refused_whole() {
        answer(
                "[{\"close\":1,\"pad\":\""
                        + "x".repeat(TiingoPriceSource.MAXIMUM_BODY_BYTES)
                        + "\"}]");

        assertThatThrownBy(() -> source(KEY).fetch("VTI"))
                .isInstanceOf(Unavailable.class)
                .hasMessage("too-large");
    }

    @Test
    void the_key_is_never_printed() {
        assertThat(source(KEY).toString()).doesNotContain(KEY);
        assertThat(new Quote("VTI", java.math.BigDecimal.ONE, NOW).toString())
                .doesNotContain("VTI");
    }
}
