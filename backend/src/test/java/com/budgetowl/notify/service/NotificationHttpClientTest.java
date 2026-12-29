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

    /** A list as the administrator would save it; entries the list itself refuses are dropped. */
    private static LanHosts listing(String... entries) {
        return LanHosts.of(java.util.List.of(entries));
    }

    private static NotificationHttpClient.Request post(String host, int port, String path) {
        return new NotificationHttpClient.Request(
                new NotificationTarget(true, host, port, path),
                ContentType.create("text/plain", StandardCharsets.UTF_8),
                "hello".getBytes(StandardCharsets.UTF_8),
                Map.of("Title", "Nightjar Budget", "Authorization", "Bearer tk_secret"));
    }

    @Test
    void postsTheBodyAndHeadersToTheDestination() {
        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), LanHosts.none());

        assertThat(outcome.delivered()).isTrue();
        StubDestination.Seen seen = stub.requests.getFirst();
        assertThat(seen.method()).isEqualTo("POST");
        assertThat(seen.path()).isEqualTo("/budget");
        assertThat(seen.body()).isEqualTo("hello");
        assertThat(seen.headers())
                .containsEntry("authorization", "Bearer tk_secret")
                .containsEntry("title", "Nightjar Budget")
                .doesNotContainKey("cookie");
    }

    @Test
    void aRedirectIsNotFollowedAndCountsAsRejected() {
        stub.answer(new StubDestination.Answer(302, "https://169.254.169.254/", Duration.ZERO, 0));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), LanHosts.none());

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
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.REJECTED);
        assertThat(outcome.status()).isEqualTo(401);
    }

    @Test
    void aServerThatNeverAnswersTimesOutWithinTheDeadline() {
        stub.answer(new StubDestination.Answer(200, null, Duration.ofSeconds(10), 2));

        long started = System.nanoTime();
        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofMillis(500))
                        .send(post(StubDestination.HOST, stub.port(), "/slow"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.UNREACHABLE);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void aHugeAnswerIsCappedAndStillCountsAsDelivered() {
        stub.answer(new StubDestination.Answer(200, null, Duration.ZERO, 5_000_000));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/big"), LanHosts.none());

        assertThat(outcome.delivered()).isTrue();
    }

    @Test
    void readsOnlyTheCapOfASlowHugeAnswerAndReturnsWellInsideTheDeadline() {
        stub.answer(StubDestination.Answer.drip(64 * 1024 * 1024));

        long started = System.nanoTime();
        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(10))
                        .send(post(StubDestination.HOST, stub.port(), "/drip"), LanHosts.none());
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        assertThat(outcome.delivered()).isTrue();
        assertThat(took).isLessThan(Duration.ofSeconds(3));
        assertThat(stub.written.get())
                .as("the stub stops once the client hangs up, long before 64 MB")
                .isLessThan(8L * 1024 * 1024);
    }

    @Test
    void aRefusedConnectionCannotHaveArrivedAndMayBeRetried() throws Exception {
        int closed;
        try (java.net.ServerSocket socket =
                new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closed = socket.getLocalPort();
        }

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, closed, "/budget"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.UNREACHABLE);
        assertThat(outcome.retryable()).isTrue();
    }

    @Test
    void aLateAnswerMayHaveArrivedAndIsFinal() {
        stub.answer(new StubDestination.Answer(200, null, Duration.ofSeconds(10), 2));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofMillis(800))
                        .send(post(StubDestination.HOST, stub.port(), "/late"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.UNREACHABLE);
        assertThat(outcome.mayHaveArrived()).isTrue();
        assertThat(outcome.retryable()).isFalse();
    }

    @Test
    void aRefusedAnswerIsFinal() {
        stub.answer(new StubDestination.Answer(503, null, Duration.ZERO, 0));

        NotificationHttpClient.Outcome outcome =
                stub.client(Duration.ofSeconds(5))
                        .send(post(StubDestination.HOST, stub.port(), "/budget"), LanHosts.none());

        assertThat(outcome.retryable()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "169.254.169.254", "::1", "172.17.0.1"})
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
                client.send(post(StubDestination.HOST, stub.port(), "/budget"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
        assertThat(outcome.retryable()).isTrue();
        assertThat(stub.requests).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.5", "192.168.1.30"})
    void anUnlistedPrivateAddressReadsAsUnreachableSoItMapsNothingAndIsNeverCalled(String address)
            throws Exception {
        InetAddress internal = InetAddress.getByName(address);
        NotificationHttpClient client =
                new NotificationHttpClient(
                        host -> new InetAddress[] {internal},
                        NotificationAddresses::acceptable,
                        stub.trusting(),
                        Duration.ofSeconds(5));

        NotificationHttpClient.Outcome outcome =
                client.send(post("db.internal", 8443, "/budget"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.UNREACHABLE);
        assertThat(outcome.retryable()).isTrue();
    }

    @Test
    void aCertificateTheServerCannotTrustFailsTheHandshakeAndMayBeRetried() throws Exception {
        NotificationHttpClient client =
                new NotificationHttpClient(
                        host ->
                                new InetAddress[] {
                                    InetAddress.getByAddress(
                                            StubDestination.HOST, new byte[] {127, 0, 0, 1})
                                },
                        (address, listed, plainHttp) -> true,
                        javax.net.ssl.SSLContext.getDefault(),
                        Duration.ofSeconds(5));

        NotificationHttpClient.Outcome outcome =
                client.send(post(StubDestination.HOST, stub.port(), "/budget"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.UNREACHABLE);
        assertThat(outcome.retryable()).isTrue();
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
                client.send(post("rebind.example.org", 443, "/"), LanHosts.none());

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
    }

    @Test
    void anIpLiteralIsJudgedByTheSameRules() {
        NotificationHttpClient client = NotificationHttpClient.direct(Duration.ofSeconds(5));

        NotificationHttpClient.Outcome outcome =
                client.send(post("127.0.0.1", stub.port(), "/budget"), listing("127.0.0.1"));

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
        assertThat(stub.requests).isEmpty();
    }

    @Test
    void aListedHostResolvingToAPrivateAddressIsCalledAndAnUnlistedOneIsNot() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean passed =
                new java.util.concurrent.atomic.AtomicBoolean();
        NotificationHttpClient client =
                new NotificationHttpClient(
                        host -> new InetAddress[] {InetAddress.getByName("192.168.1.20")},
                        (address, listed, plainHttp) -> {
                            boolean ok =
                                    NotificationAddresses.acceptable(address, listed, plainHttp);
                            passed.compareAndSet(false, ok);
                            return ok;
                        },
                        stub.trusting(),
                        Duration.ofMillis(300));

        client.send(post("ntfy.lan", 8080, "/a"), listing("other.lan:8080"));
        boolean unlistedPassed = passed.get();
        client.send(post("ntfy.lan", 8080, "/a"), listing("ntfy.lan:8080"));

        assertThat(unlistedPassed).isFalse();
        assertThat(passed.get())
                .as("allowed through the address check, then no answer from 192.168.1.20 here")
                .isTrue();
    }

    @Test
    void aListedHostResolvingToTheDockerGatewayIsRefused() throws Exception {
        NotificationHttpClient client =
                NotificationHttpClient.direct(
                        host -> new InetAddress[] {InetAddress.getByName("172.17.0.1")},
                        Duration.ofSeconds(2));

        NotificationHttpClient.Outcome outcome =
                client.send(post("docker.lan", 2375, "/"), listing("docker.lan:2375"));

        assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
    }

    @Test
    void plainHttpToLoopbackIsRefusedEvenWhenListed() throws Exception {
        try (StubDestination plain = StubDestination.plain()) {
            NotificationHttpClient client = NotificationHttpClient.direct(Duration.ofSeconds(5));
            NotificationHttpClient.Request request =
                    new NotificationHttpClient.Request(
                            new NotificationTarget(false, "127.0.0.1", plain.port(), "/a"),
                            ContentType.TEXT_PLAIN,
                            new byte[0],
                            Map.of());

            NotificationHttpClient.Outcome outcome =
                    client.send(request, listing("127.0.0.1:" + plain.port()));

            assertThat(outcome.failure()).isEqualTo(DeliveryFailure.ADDRESS_REFUSED);
            assertThat(plain.requests).isEmpty();
        }
    }
}
