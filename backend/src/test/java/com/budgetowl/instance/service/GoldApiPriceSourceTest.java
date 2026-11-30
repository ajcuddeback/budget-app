package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.service.MetalPriceSource.Quote;
import com.budgetowl.instance.service.MetalPriceSource.Unavailable;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The provider's answer is distrusted, and the request carries the symbol and nothing else
 * (ADR-0050). Against a local server on the loopback address: nothing here reaches the internet.
 */
class GoldApiPriceSourceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile byte[] answer = new byte[0];
    private volatile String location;
    private volatile boolean stallBody;
    private final CountDownLatch release = new CountDownLatch(1);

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
                        if (stallBody) {
                            // Headers and the first bytes at once, then nothing until released.
                            out.write(answer, 0, 2);
                            out.flush();
                            release.await(30, TimeUnit.SECONDS);
                        }
                        out.write(answer);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
    }

    private GoldApiPriceSource source() {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(Duration.ofSeconds(2))
                        .build();
        return new GoldApiPriceSource(
                http,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"),
                Duration.ofSeconds(2),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void answer(String json) {
        answer = json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void asks_for_one_symbol_in_the_path_and_sends_nothing_else() throws Exception {
        answer(
                """
                {"name":"Gold","price":2341.1,"symbol":"XAU","currency":"USD",
                 "updatedAt":"2026-11-30T09:12:00Z","updatedAtReadable":"a few seconds ago"}
                """);

        Quote quote = source().fetch(Metal.GOLD);

        assertThat(requests)
                .containsExactly("GET /price/XAU cookie=null authorization=null body=0");
        assertThat(quote.pricePerOunce()).isEqualByComparingTo("2341.1");
        assertThat(quote.takenAt()).isEqualTo(Instant.parse("2026-11-30T09:12:00Z"));
    }

    @Test
    void reads_the_price_from_its_text_not_through_a_double() throws Exception {
        answer("{\"price\":28.10000001,\"symbol\":\"XAG\"}");

        Quote quote = source().fetch(Metal.SILVER);

        assertThat(quote.pricePerOunce().toPlainString()).isEqualTo("28.10000001");
    }

    @Test
    void a_body_that_stalls_after_the_headers_fails_within_the_deadline() {
        stallBody = true;
        answer("{\"price\":2341.1}");
        long started = System.nanoTime();

        assertThatThrownBy(() -> source().fetch(Metal.GOLD))
                .isInstanceOf(Unavailable.class)
                .hasMessage("timeout");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(6));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e600000000", "1E5", "-1", "1.5e2", "12345678", "1.123456789", "-0.5"})
    void a_price_that_is_not_plain_decimal_text_is_refused_before_it_is_a_number(String price) {
        byte[] body = ("{\"price\":" + price + "}").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> GoldApiPriceSource.parse(Metal.GOLD, body, NOW))
                .isInstanceOf(Unavailable.class)
                .hasMessage("price-not-plain");
    }

    @Test
    void a_five_hundred_digit_price_is_refused() {
        byte[] body = ("{\"price\":" + "9".repeat(500) + "}").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> GoldApiPriceSource.parse(Metal.GOLD, body, NOW))
                .isInstanceOf(Unavailable.class);
    }

    @Test
    void a_non_200_is_unavailable() {
        status = 503;
        answer("{\"price\":1}");

        assertThatThrownBy(() -> source().fetch(Metal.GOLD))
                .isInstanceOf(Unavailable.class)
                .hasMessage("status");
    }

    @Test
    void a_redirect_is_not_followed() {
        status = 302;
        location = "http://127.0.0.1:1/internal";

        assertThatThrownBy(() -> source().fetch(Metal.GOLD)).isInstanceOf(Unavailable.class);
        assertThat(requests).hasSize(1);
    }

    @Test
    void a_body_over_the_cap_is_refused_whole() {
        answer(
                "{\"price\":1,\"pad\":\""
                        + "x".repeat(GoldApiPriceSource.MAXIMUM_BODY_BYTES)
                        + "\"}");

        assertThatThrownBy(() -> source().fetch(Metal.GOLD))
                .isInstanceOf(Unavailable.class)
                .hasMessage("too-large");
    }

    @Test
    void an_unreachable_provider_is_unavailable() {
        server.stop(0);

        assertThatThrownBy(() -> source().fetch(Metal.GOLD))
                .isInstanceOf(Unavailable.class)
                .hasMessage("unreachable");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[2341.1]",
                "\"2341.1\"",
                "{\"price\":\"2341.1\"}",
                "{\"price\":null}",
                "{\"symbol\":\"XAU\"}",
                "{\"price\":2341.1,\"symbol\":\"XAG\"}",
                "{\"price\":2341.1,\"currency\":\"EUR\"}",
                "{\"price\":2341.1}{\"price\":1}",
                "{\"price\":2341.1",
                "not json",
                "{\"price\":NaN}",
                "{\"a\":{\"b\":{\"c\":{\"d\":{\"e\":{\"f\":{\"g\":{\"h\":{\"i\":1}}}}}}}},\"price\":1}"
            })
    void an_answer_that_is_not_one_price_for_this_symbol_is_refused(String body) {
        assertThatThrownBy(
                        () ->
                                GoldApiPriceSource.parse(
                                        Metal.GOLD, body.getBytes(StandardCharsets.UTF_8), NOW))
                .isInstanceOf(Unavailable.class);
    }

    @ParameterizedTest
    @CsvSource({
        // Far ahead: held to five minutes after it was received.
        "2027-01-01T00:00:00Z, 2026-11-30T12:05:00Z",
        // A little ahead, within the allowance: kept.
        "2026-11-30T12:03:00Z, 2026-11-30T12:03:00Z",
        // Earlier today: kept.
        "2026-11-30T09:12:00Z, 2026-11-30T09:12:00Z",
        // Years old: held to a week before it was received.
        "2020-01-01T00:00:00Z, 2026-11-23T12:00:00Z"
    })
    void the_providers_time_is_held_to_a_week_back_and_five_minutes_on(String said, String kept)
            throws Exception {
        Quote quote =
                GoldApiPriceSource.parse(
                        Metal.GOLD,
                        ("{\"price\":1,\"updatedAt\":\"" + said + "\"}")
                                .getBytes(StandardCharsets.UTF_8),
                        NOW);

        assertThat(quote.takenAt()).isEqualTo(Instant.parse(kept));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"price\":1}", "{\"price\":1,\"updatedAt\":\"yesterday\"}"})
    void no_readable_time_means_when_it_was_received(String body) throws Exception {
        Quote quote =
                GoldApiPriceSource.parse(Metal.GOLD, body.getBytes(StandardCharsets.UTF_8), NOW);

        assertThat(quote.takenAt()).isEqualTo(NOW);
    }
}
