package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.instance.service.HousePriceIndexSource.Unavailable;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The download carries nothing about the household, and the answer is distrusted (ADR-0072).
 * Against a local server on the loopback address: nothing here reaches the internet.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FhfaIndexSourceTest {

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile byte[] answer = new byte[0];
    private volatile String location;
    private volatile boolean stallBody;
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void start() throws IOException {
        answer = HousePriceIndexFileTest.sample();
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
                                    + " agent="
                                    + exchange.getRequestHeaders().getFirst("User-Agent")
                                    + " body="
                                    + exchange.getRequestBody().readAllBytes().length);
                    if (location != null) {
                        exchange.getResponseHeaders().add("Location", location);
                    }
                    exchange.sendResponseHeaders(status, stallBody ? 0 : answer.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        if (stallBody) {
                            out.write(answer, 0, 20);
                            out.flush();
                            release.await(30, TimeUnit.SECONDS);
                        }
                        out.write(answer);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    } catch (IOException gone) {
                        // The client cancelled, which is what a refusal does.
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

    private FhfaIndexSource source(long maximumBytes, Duration deadline) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(Duration.ofSeconds(2))
                        .build();
        URI url =
                URI.create(
                        "http://127.0.0.1:"
                                + server.getAddress().getPort()
                                + "/hpi/download/monthly/hpi_master.csv");
        return new FhfaIndexSource(http, url, deadline, maximumBytes);
    }

    private FhfaIndexSource source() {
        return source(1_000_000, Duration.ofSeconds(5));
    }

    @Test
    void the_file_is_downloaded_and_read() throws Exception {
        assertThat(source().download().series()).hasSize(5);
    }

    @Test
    void the_request_is_one_get_of_the_file_carrying_nothing() throws Exception {
        source().download();

        assertThat(requests)
                .containsExactly(
                        "GET /hpi/download/monthly/hpi_master.csv cookie=null authorization=null"
                                + " agent=Budget-Owl body=0");
    }

    @Test
    void anything_but_200_is_refused() {
        status = 503;

        assertThatThrownBy(() -> source().download())
                .isInstanceOf(Unavailable.class)
                .hasMessage("status");
    }

    @Test
    void a_redirect_is_not_followed() {
        status = 302;
        location = "http://127.0.0.1:1/elsewhere.csv";

        assertThatThrownBy(() -> source().download())
                .isInstanceOf(Unavailable.class)
                .hasMessage("status");
        assertThat(requests).hasSize(1);
    }

    @Test
    void a_body_past_the_cap_is_refused() {
        assertThatThrownBy(() -> source(100, Duration.ofSeconds(5)).download())
                .isInstanceOf(Unavailable.class)
                .hasMessage("too-large");
    }

    @Test
    void a_body_that_stalls_is_cut_off_at_the_deadline() {
        stallBody = true;
        long started = System.nanoTime();

        assertThatThrownBy(() -> source(1_000_000, Duration.ofMillis(500)).download())
                .isInstanceOf(Unavailable.class)
                .hasMessage("timeout");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void a_file_the_reader_refuses_is_unavailable_with_its_reason() {
        answer = "not,the,index\n1,2,3\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThatThrownBy(() -> source().download())
                .isInstanceOf(Unavailable.class)
                .hasMessage("missing-column");
    }

    @Test
    void the_host_is_the_configured_one() {
        assertThat(source().host()).isEqualTo("127.0.0.1");
    }
}
