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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The provider's answer is distrusted, and the request carries the symbol and nothing else
 * (ADR-0049). Against a local server on the loopback address: nothing here reaches the internet.
 */
class GoldApiPriceSourceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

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
        server.start();
    }

    @AfterEach
    void stop() {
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
        answer("{\"price\":0.1000000000000000055511151231257827,\"symbol\":\"XAG\"}");

        Quote quote = source().fetch(Metal.SILVER);

        assertThat(quote.pricePerOunce().toPlainString())
                .isEqualTo("0.1000000000000000055511151231257827");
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

    @Test
    void a_timestamp_from_the_future_is_replaced_by_when_it_was_received() throws Exception {
        Quote quote =
                GoldApiPriceSource.parse(
                        Metal.GOLD,
                        "{\"price\":1,\"updatedAt\":\"2027-01-01T00:00:00Z\"}"
                                .getBytes(StandardCharsets.UTF_8),
                        NOW);

        assertThat(quote.takenAt()).isEqualTo(NOW);
    }
}
