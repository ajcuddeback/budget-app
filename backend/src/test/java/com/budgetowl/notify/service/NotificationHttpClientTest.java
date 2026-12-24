package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.notify.domain.DeliveryFailure;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.apache.hc.core5.http.ContentType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The outbound client against a stub on loopback (ADR-0074 decision 3). No real network. */
class NotificationHttpClientTest {

    @TempDir static Path directory;

    private static StubDestination stub;

    @BeforeAll
    static void start() throws Exception {
        stub = StubDestination.https(directory);
    }

    @AfterAll
    static void stop() {
        stub.close();
    }

    @BeforeEach
    void reset() {
        stub.reset();
    }

    private static NotificationHttpClient.Request post(String host, int port, String path) {
        return new NotificationHttpClient.Request(
                new NotificationTarget(true, host, port, path),
                ContentType.create("text/plain", StandardCharsets.UTF_8),
                "hello".getBytes(StandardCharsets.UTF_8),
                Map.of("Title", "Budget Owl", "Authorization", "Bearer tk_secret"));
    }

    @Test
    void postsTheBodyAndHeadersToTheDestination() {
        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), false);

        assertThat(outcome.delivered()).isTrue();
        StubDestination.Seen seen = stub.requests.getFirst();
        assertThat(seen.method()).isEqualTo("POST");
        assertThat(seen.path()).isEqualTo("/budget");
        assertThat(seen.body()).isEqualTo("hello");
        assertThat(seen.headers())
                .containsEntry("authorization", "Bearer tk_secret")
                .containsEntry("title", "Budget Owl")
                .doesNotContainKey("cookie");
    }

    @Test
    void aRedirectIsNotFollowedAndCountsAsRejected() {
        stub.answer(new StubDestination.Answer(302, "https://169.254.169.254/", Duration.ZERO, 0));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), false);

        assertThat(outcome.delivered()).isFalse();
        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.REJECTED);
        assertThat(outcome.status()).isEqualTo(302);
        assertThat(stub.requests).hasSize(1);
    }

    @Test
    void anErrorAnswerIsRejectedWithItsStatus() {
        stub.answer(new StubDestination.Answer(401, null, Duration.ZERO, 10));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), false);

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.REJECTED);
        assertThat(outcome.status()).isEqualTo(401);
    }

    @Test
    void aServerThatNeverAnswersTimesOutWithinTheDeadline() {
        stub.answer(new StubDestination.Answer(200, null, Duration.ofSeconds(10), 2));

        long started = System.nanoTime();
        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofMillis(500))
                        .send(post(StubDestination.HOST, stub.port(), "/slow"), false);

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.UNREACHABLE);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void aHugeAnswerIsCappedAndStillCountsAsDelivered() {
        stub.answer(new StubDestination.Answer(200, null, Duration.ZERO, 5_000_000));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/big"), false);

        assertThat(outcome.delivered()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "169.254.169.254", "10.0.0.5", "192.168.1.1", "::1"})
    void theProductionRulesRefuseAHostResolvingToAnInternalAddressAndNeverConnect(String address)
            throws Exception {
        InetAddress internal = InetAddress.getByName(address);
        NotificationHttpClient client =
                new NotificationHttpClient(
                        host -> new InetAddress[] {internal},
                        NotificationAddresses::acceptable,
                        stub.trusting(),
                        Duration.ofSeconds(5));

        NotificationHttpClient.Outcome outcome =
                client.send(post(StubDestination.HOST, stub.port(), "/budget"), false);

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
        assertThat(stub.requests).isEmpty();
    }

    @Test
    void oneInternalAddressAmongPublicOnesRefusesTheWholeAnswer() throws Exception {
        NotificationHttpClient client =
                NotificationHttpClient.direct(
                        host ->
                                new InetAddress[] {
                                    InetAddress.getByName("93.184.216.34"),
                                    InetAddress.getByName("127.0.0.1")
                                },
                        Duration.ofSeconds(5));

        NotificationHttpClient.Outcome outcome =
                client.send(post("rebind.example.org", 443, "/"), false);

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
    }

    @Test
    void anIpLiteralIsJudgedByTheSameRules() {
        NotificationHttpClient client = NotificationHttpClient.direct(Duration.ofSeconds(5));

        NotificationHttpClient.Outcome outcome =
                client.send(post("127.0.0.1", stub.port(), "/budget"), true);

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
        assertThat(stub.requests).isEmpty();
    }

    @Test
    void plainHttpToLoopbackIsRefusedEvenWithTheHomeNetworkSwitch() throws Exception {
        try (StubDestination plain = StubDestination.plain()) {
            NotificationHttpClient client = NotificationHttpClient.direct(Duration.ofSeconds(5));
            NotificationHttpClient.Request request =
                    new NotificationHttpClient.Request(
                            new NotificationTarget(false, "127.0.0.1", plain.port(), "/a"),
                            ContentType.TEXT_PLAIN,
                            new byte[0],
                            Map.of());

            NotificationHttpClient.Outcome outcome = client.send(request, true);

            assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
            assertThat(plain.requests).isEmpty();
        }
    }
}
