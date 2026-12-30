package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.instance.service.VinDecoder.Decoded;
import com.budgetowl.instance.service.VinDecoder.Unavailable;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * NHTSA's answer is distrusted, and the request carries the VIN and nothing else (ADR-0073). The
 * answers are samples in vPIC's {@code DecodeVinValues} shape, served from the loopback address:
 * nothing here reaches the internet.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NhtsaVinDecoderTest {

    private static final String VIN = "19XFC1F35ME000000";

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile byte[] answer = new byte[0];
    private volatile String location;
    private volatile long delayMillis;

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
                    if (delayMillis > 0) {
                        try {
                            Thread.sleep(delayMillis);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    if (location != null) {
                        exchange.getResponseHeaders().add("Location", location);
                    }
                    exchange.sendResponseHeaders(status, answer.length == 0 ? -1 : answer.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(answer);
                    } catch (IOException cancelled) {
                        // The client stopped reading: what a size cap or a deadline does.
                    }
                });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private NhtsaVinDecoder decoder(Duration deadline) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(Duration.ofSeconds(2))
                        .build();
        return new NhtsaVinDecoder(
                http,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"),
                deadline);
    }

    private NhtsaVinDecoder decoder() {
        return decoder(Duration.ofSeconds(2));
    }

    private static byte[] sample(String name) throws IOException {
        try (InputStream in = NhtsaVinDecoderTest.class.getResourceAsStream("/vin/" + name)) {
            return in.readAllBytes();
        }
    }

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void asks_for_the_vin_in_the_path_with_a_fixed_query_and_nothing_else() throws Exception {
        answer = sample("nhtsa-decode-civic.json");

        Decoded decoded = decoder().decode(VIN);

        assertThat(requests)
                .containsExactly(
                        "GET /api/vehicles/DecodeVinValues/"
                                + VIN
                                + "?format=json cookie=null authorization=null body=0");
        assertThat(decoded.modelYear()).isEqualTo(2021);
        assertThat(decoded.make()).isEqualTo("HONDA");
        assertThat(decoded.model()).isEqualTo("Civic");
        assertThat(decoded.trim()).isEqualTo("EX");
    }

    @Test
    void an_unknown_vin_decodes_to_nothing() throws Exception {
        Decoded decoded = NhtsaVinDecoder.parse(sample("nhtsa-decode-unknown.json"));

        assertThat(decoded.isEmpty()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "19XFC1F35ME00000",
                "19XFC1F35ME0000000",
                "19XFC1F35ME00000O",
                "19xfc1f35me000000",
                "19XFC1F35ME/../../x",
                "19XFC1F35ME00000?"
            })
    void anything_but_a_vin_is_never_sent(String notAVin) {
        assertThatThrownBy(() -> decoder().decode(notAVin))
                .isInstanceOf(Unavailable.class)
                .hasMessage("not-a-vin");
        assertThat(requests).isEmpty();
    }

    @Test
    void only_the_first_result_is_read_and_the_rest_ignored() throws Exception {
        Decoded decoded =
                NhtsaVinDecoder.parse(
                        bytes(
                                """
                                {"Count":2,"Results":[
                                  {"ModelYear":"2019","Make":"FORD","Model":"Focus","Trim":"SE"},
                                  {"ModelYear":"2020","Make":"KIA","Model":"Rio","Trim":"LX"}]}
                                """));

        assertThat(decoded).isEqualTo(new Decoded(2019, "FORD", "Focus", "SE"));
    }

    @Test
    void text_is_cleaned_of_controls_and_extra_space_and_cut_to_sixty_characters()
            throws Exception {
        String long80 = "A".repeat(80);
        Decoded decoded =
                NhtsaVinDecoder.parse(
                        bytes(
                                "{\"Results\":[{\"Make\":\"  HON\\u0000DA\\u200b  \","
                                        + "\"Model\":\"Civic   LX\\n\",\"Trim\":\""
                                        + long80
                                        + "\"}]}"));

        assertThat(decoded.make()).isEqualTo("HONDA");
        assertThat(decoded.model()).isEqualTo("Civic LX");
        assertThat(decoded.trim()).hasSize(60);
    }

    @Test
    void blank_and_not_applicable_are_none() throws Exception {
        Decoded decoded =
                NhtsaVinDecoder.parse(
                        bytes(
                                """
                                {"Results":[{"ModelYear":"","Make":"  ","Model":"Civic",
                                  "Trim":"Not Applicable"}]}
                                """));

        assertThat(decoded).isEqualTo(new Decoded(null, null, "Civic", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"21", "1899", "2101", "20x1", "-2021", "2021.0", "1e3"})
    void a_model_year_that_is_not_a_plain_year_from_1900_to_2100_is_none(String year)
            throws Exception {
        Decoded decoded =
                NhtsaVinDecoder.parse(
                        bytes(
                                "{\"Results\":[{\"ModelYear\":\""
                                        + year
                                        + "\",\"Make\":\"HONDA\"}]}"));

        assertThat(decoded.modelYear()).isNull();
        assertThat(decoded.make()).isEqualTo("HONDA");
    }

    @Test
    void a_field_that_is_not_a_string_is_ignored() throws Exception {
        Decoded decoded =
                NhtsaVinDecoder.parse(
                        bytes(
                                """
                                {"Results":[{"ModelYear":2021,"Make":{"x":"y"},"Model":["a"],
                                  "Trim":"EX"}]}
                                """));

        assertThat(decoded).isEqualTo(new Decoded(null, null, null, "EX"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "[]",
                "{}",
                "{\"Results\":{}}",
                "{\"Results\":[1]}",
                "{\"Results\":[]} trailing",
                "not json",
                "{\"Results\":[{\"Make\":\"A\"}]"
            })
    void an_answer_that_is_not_a_list_of_results_is_refused(String json) {
        assertThatThrownBy(() -> NhtsaVinDecoder.parse(bytes(json)))
                .isInstanceOf(Unavailable.class);
    }

    @Test
    void an_empty_list_of_results_is_refused() {
        assertThatThrownBy(() -> NhtsaVinDecoder.parse(bytes("{\"Results\":[]}")))
                .isInstanceOf(Unavailable.class)
                .hasMessage("no-results");
    }

    @Test
    void deep_json_is_refused() {
        String deep = "[".repeat(50) + "]".repeat(50);

        assertThatThrownBy(
                        () ->
                                NhtsaVinDecoder.parse(
                                        bytes("{\"Other\":" + deep + ",\"Results\":[]}")))
                .isInstanceOf(Unavailable.class)
                .hasMessage("malformed");
    }

    @Test
    void an_answer_past_sixty_four_kilobytes_is_refused() {
        byte[] huge = new byte[NhtsaVinDecoder.MAXIMUM_BODY_BYTES + 10_000];
        Arrays.fill(huge, (byte) ' ');
        answer = huge;

        assertThatThrownBy(() -> decoder().decode(VIN))
                .isInstanceOf(Unavailable.class)
                .hasMessage("too-large");
    }

    @Test
    void a_non_200_is_unavailable_and_its_body_unread() {
        status = 500;
        answer = bytes("{\"Message\":\"oops\"}");

        assertThatThrownBy(() -> decoder().decode(VIN))
                .isInstanceOf(Unavailable.class)
                .hasMessage("status");
    }

    @Test
    void a_redirect_is_not_followed() {
        status = 302;
        location = "http://127.0.0.1:1/elsewhere";

        assertThatThrownBy(() -> decoder().decode(VIN))
                .isInstanceOf(Unavailable.class)
                .hasMessage("status");
        assertThat(requests).hasSize(1);
    }

    @Test
    void a_slow_answer_is_given_up_on_at_the_deadline() {
        delayMillis = 2_000;
        answer = bytes("{\"Results\":[]}");

        assertThatThrownBy(() -> decoder(Duration.ofMillis(300)).decode(VIN))
                .isInstanceOf(Unavailable.class)
                .hasMessage("timeout");
    }

    @Test
    void a_server_that_is_not_there_is_unreachable_and_says_nothing_of_the_vin() {
        server.stop(0);

        assertThatThrownBy(() -> decoder().decode(VIN))
                .isInstanceOf(Unavailable.class)
                .hasMessage("unreachable")
                .hasNoCause();
    }

    @Test
    void the_host_is_named_and_a_decoded_answer_prints_nothing() {
        assertThat(decoder().host()).isEqualTo("127.0.0.1");
        assertThat(new Decoded(2021, "HONDA", "Civic", "EX").toString()).doesNotContain("Civic");
    }
}
