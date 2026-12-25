package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.bank.domain.FetchWindow;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.Secret;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

class SimpleFinProviderTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final FetchWindow WINDOW = new FetchWindow(NOW.minus(Duration.ofDays(14)), NOW);
    private static final Duration DEADLINE = Duration.ofSeconds(10);

    private static final String CLAIM_PATH = "/simplefin/claim/SETUPSECRET123";
    private static final String CLAIM_URL = "https://" + FakeSimpleFin.HOST + CLAIM_PATH;
    private static final String ACCESS_URL =
            "https://SENTINELUSER:SENTINELPASS@" + FakeSimpleFin.HOST + "/simplefin";
    private static final String BASIC =
            "Basic "
                    + Base64.getEncoder()
                            .encodeToString(
                                    "SENTINELUSER:SENTINELPASS".getBytes(StandardCharsets.UTF_8));
    private static final String ACCOUNTS =
            """
            {"errors":["SENTINELBANKMESSAGE sign in again"],"accounts":[{
              "org":{"name":"Bank"},"id":"a1","name":"Checking","currency":"USD",
              "balance":"100.23","balance-date":1797000000,
              "transactions":[{"id":"t1","posted":1797000000,"amount":"-3.50",
                "description":"SENTINELPAYEE"}]}]}
            """;

    @TempDir static Path directory;
    private static FakeSimpleFin fake;

    @BeforeAll
    static void start() throws Exception {
        fake = FakeSimpleFin.start(directory);
    }

    @AfterAll
    static void stop() {
        fake.close();
    }

    @BeforeEach
    void reset() {
        fake.requests.clear();
        fake.answer(200, ACCOUNTS);
    }

    private SimpleFinProvider provider() {
        return fake.provider(fake.client(DEADLINE), CLOCK);
    }

    private static ProviderException failureOf(ThrowingCall call) {
        ProviderException failure = catchThrowableOfType(ProviderException.class, () -> call.run());
        assertThat(failure).isNotNull();
        assertThat(failure.getCause()).isNull();
        return failure;
    }

    private interface ThrowingCall {
        void run() throws ProviderException;
    }

    private ProviderException fetchFailure(SimpleFinProvider provider) {
        return failureOf(() -> provider.fetchAccounts(Secret.of(ACCESS_URL), WINDOW));
    }

    @Test
    void claimsASetupTokenByPostingToItsUrl() throws Exception {
        fake.answer(200, ACCESS_URL + "\n");

        Secret credential = provider().claim(Secret.of(FakeSimpleFin.token(CLAIM_URL)));

        assertThat(credential.reveal()).isEqualTo(ACCESS_URL);
        assertThat(credential.toString()).doesNotContain("SENTINEL");
        assertThat(fake.requests)
                .singleElement()
                .satisfies(
                        seen -> {
                            assertThat(seen.method()).isEqualTo("POST");
                            assertThat(seen.uri()).isEqualTo(CLAIM_PATH);
                            assertThat(seen.authorization()).isNull();
                        });
        assertThat(provider().id()).isEqualTo(ProviderId.SIMPLEFIN);
    }

    @Test
    void fetchesWithTheCredentialInAHeaderAndTheNameInSni() throws Exception {
        ProviderAccounts answer = provider().fetchAccounts(Secret.of(ACCESS_URL), WINDOW);

        assertThat(answer.accounts()).singleElement();
        assertThat(fake.requests)
                .singleElement()
                .satisfies(
                        seen -> {
                            assertThat(seen.method()).isEqualTo("GET");
                            assertThat(seen.uri())
                                    .isEqualTo(
                                            "/simplefin/accounts?start-date="
                                                    + WINDOW.start().getEpochSecond()
                                                    + "&end-date="
                                                    + NOW.getEpochSecond()
                                                    + "&pending=0&version=2");
                            assertThat(seen.authorization()).isEqualTo(BASIC);
                            assertThat(seen.sni()).isEqualTo(FakeSimpleFin.HOST);
                            assertThat(seen.headers())
                                    .doesNotContain("accept-encoding", "cookie", "upgrade");
                        });
    }

    @ParameterizedTest
    @CsvSource({
        "403, SETUP_TOKEN_REJECTED",
        "404, SETUP_TOKEN_REJECTED",
        "429, RATE_LIMITED",
        "500, PROVIDER_DOWN",
        "302, PROVIDER_DOWN"
    })
    void mapsClaimStatuses(int status, ProviderException.Kind kind) {
        fake.answer(status, "SENTINELBODY");

        ProviderException failure =
                failureOf(() -> provider().claim(Secret.of(FakeSimpleFin.token(CLAIM_URL))));

        assertThat(failure.kind()).isEqualTo(kind);
        assertThat(failure.status()).hasValue(status);
        assertThat(failure.getMessage()).doesNotContain("SENTINEL");
    }

    @ParameterizedTest
    @CsvSource({
        "401, NEEDS_RECONNECT",
        "402, NEEDS_RECONNECT",
        "403, NEEDS_RECONNECT",
        "429, RATE_LIMITED",
        "500, PROVIDER_DOWN",
        "404, PROVIDER_DOWN"
    })
    void mapsFetchStatuses(int status, ProviderException.Kind kind) {
        fake.answer(status, "SENTINELBODY");

        assertThat(fetchFailure(provider()).kind()).isEqualTo(kind);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "not base64 !!",
                "",
                "aHR0cDovL2JyaWRnZS5zaW1wbGVmaW4udGVzdC9j", // http
                "aHR0cHM6Ly9ldmlsLnRlc3QvYw==" // https://evil.test/c
            })
    void refusesABadSetupTokenWithoutCallingAnything(String token) {
        ProviderException failure = failureOf(() -> provider().claim(Secret.of(token)));

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.SETUP_TOKEN_REJECTED);
        assertThat(fake.requests).isEmpty();
    }

    @Test
    void refusesAnOverlongSetupToken() {
        ProviderException failure = failureOf(() -> provider().claim(Secret.of("A".repeat(5000))));

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.SETUP_TOKEN_REJECTED);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://u:p@evil.test/simplefin",
                "http://u:p@bridge.simplefin.test/simplefin",
                "https://bridge.simplefin.test/simplefin",
                "<html>nope</html>"
            })
    void doesNotReturnACredentialTheAllowlistRefuses(String accessUrl) {
        fake.answer(200, accessUrl);

        ProviderException failure =
                failureOf(() -> provider().claim(Secret.of(FakeSimpleFin.token(CLAIM_URL))));

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.SETUP_TOKEN_REJECTED);
    }

    @Test
    void checksTheStoredUrlAgainBeforeEveryUse() {
        SimpleFinProvider narrowed =
                new SimpleFinProvider(
                        new ProviderUrlPolicy(List.of("other.test")), fake.client(DEADLINE), CLOCK);

        assertThat(fetchFailure(narrowed).kind()).isEqualTo(ProviderException.Kind.NEEDS_RECONNECT);
        assertThat(fake.requests).isEmpty();
    }

    /**
     * Through the production wiring, with only the lookup replaced. No public address appears, so
     * nothing leaves the machine's own networks even if the check were gone; and "refused at
     * resolution" is what tells the check from a connection that merely failed.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "127.0.0.1",
                "10.0.0.5",
                "192.168.1.10",
                "169.254.169.254",
                "100.64.0.1",
                "::1",
                "fd00::1",
                "::ffff:10.0.0.1"
            })
    void refusesAPrivateAnswerBeforeConnecting(String address) throws Exception {
        InetAddress[] answer = {InetAddress.getByName(address)};
        SimpleFinProvider provider =
                fake.provider(
                        SimpleFinHttpClient.direct(host -> answer, Duration.ofSeconds(2)), CLOCK);

        ProviderException failure = fetchFailure(provider);

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.PROVIDER_DOWN);
        assertThat(failure.failure()).isEqualTo("UnknownHostException");
        assertThat(fake.requests).isEmpty();
    }

    /** The answer that is checked is the answer connected to: there is no second lookup. */
    @Test
    void looksTheNameUpOnceForEachExchange() throws Exception {
        List<String> lookups = new ArrayList<>();
        SimpleFinProvider provider =
                fake.provider(
                        fake.client(
                                new ProviderDnsResolver(
                                        host -> {
                                            lookups.add(host);
                                            return new InetAddress[] {
                                                InetAddress.getLoopbackAddress()
                                            };
                                        },
                                        address -> true),
                                DEADLINE),
                        CLOCK);

        provider.fetchAccounts(Secret.of(ACCESS_URL), WINDOW);
        provider.fetchAccounts(Secret.of(ACCESS_URL), WINDOW);

        assertThat(lookups).containsExactly(FakeSimpleFin.HOST, FakeSimpleFin.HOST);
    }

    @Test
    void refusesACertificateForAnotherName(@TempDir Path other) throws Exception {
        try (FakeSimpleFin wrong = FakeSimpleFin.start(other, "other.test")) {
            wrong.answer(200, ACCOUNTS);
            SimpleFinProvider provider = wrong.provider(wrong.client(DEADLINE), CLOCK);

            assertThat(fetchFailure(provider).failure()).contains("SSL");
            assertThat(wrong.requests).isEmpty();
        }
    }

    @Test
    void refusesACertificateTheJvmDoesNotTrust() {
        SimpleFinHttpClient client =
                new SimpleFinHttpClient(
                        new ProviderDnsResolver(
                                host -> new InetAddress[] {InetAddress.getLoopbackAddress()},
                                address -> true),
                        defaultContext(),
                        fake.port(),
                        DEADLINE);

        assertThat(fetchFailure(fake.provider(client, CLOCK)).failure()).contains("SSL");
        assertThat(fake.requests).isEmpty();
    }

    private static javax.net.ssl.SSLContext defaultContext() {
        try {
            return javax.net.ssl.SSLContext.getDefault();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Test
    void theProductionClientRefusesLoopback() {
        SimpleFinProvider production =
                SimpleFinProvider.direct(new ProviderUrlPolicy(List.of("localhost")), CLOCK);

        ProviderException failure =
                failureOf(
                        () ->
                                production.fetchAccounts(
                                        Secret.of("https://u:p@localhost/simplefin"), WINDOW));

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.PROVIDER_DOWN);
        assertThat(failure.failure()).isEqualTo("UnknownHostException");
    }

    @Test
    void doesNotFollowARedirect() {
        fake.answer(
                exchange -> {
                    exchange.getResponseHeaders()
                            .add("Location", "https://" + FakeSimpleFin.HOST + "/elsewhere");
                    FakeSimpleFin.respond(exchange, 302, "");
                });

        ProviderException failure = fetchFailure(provider());

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.PROVIDER_DOWN);
        assertThat(failure.status()).hasValue(302);
        assertThat(fake.requests).hasSize(1);
    }

    /**
     * HTTP proxies only. The JDK reads {@code socksProxyHost} too early for a test in a shared JVM
     * to set it, so the plain socket's refusal of SOCKS has no test here.
     */
    @Test
    void ignoresHttpProxySystemProperties() throws Exception {
        String[] names = {"https.proxyHost", "https.proxyPort"};
        String[] values = {"127.0.0.1", "1"};
        String[] before = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            before[i] = System.getProperty(names[i]);
            System.setProperty(names[i], values[i]);
        }
        try {
            assertThat(provider().fetchAccounts(Secret.of(ACCESS_URL), WINDOW).accounts())
                    .hasSize(1);
        } finally {
            for (int i = 0; i < names.length; i++) {
                if (before[i] == null) {
                    System.clearProperty(names[i]);
                } else {
                    System.setProperty(names[i], before[i]);
                }
            }
        }
    }

    @Test
    void stopsReadingAnOversizeAnswer() {
        fake.answer(
                exchange -> {
                    exchange.sendResponseHeaders(200, 0);
                    byte[] chunk = " ".repeat(64 * 1024).getBytes(StandardCharsets.UTF_8);
                    try (OutputStream out = exchange.getResponseBody()) {
                        // Far past the cap, and it would go on for ever if read to the end.
                        while (true) {
                            out.write(chunk);
                        }
                    }
                });

        ProviderException failure = fetchFailure(provider());

        assertThat(failure.failure()).isEqualTo("too-large");
    }

    @Test
    void capsTheClaimAnswerAtAFewKilobytes() {
        fake.answer(200, ACCESS_URL + " ".repeat(5000));

        ProviderException failure =
                failureOf(() -> provider().claim(Secret.of(FakeSimpleFin.token(CLAIM_URL))));

        assertThat(failure.failure()).isEqualTo("too-large");
    }

    /** The owner's case: a 200 that is not JSON. Described by its type and size, never content. */
    @Test
    void describesAnAnswerThatIsNotJsonWithoutItsContent() {
        fake.answer(
                exchange -> {
                    exchange.getResponseHeaders()
                            .add("Content-Type", "Text/HTML; charset=utf-8; x=SENTINELPARAM");
                    FakeSimpleFin.respond(exchange, 200, "<html>SENTINELBODY</html>");
                });

        ProviderException failure = fetchFailure(provider());

        assertThat(failure.failure()).isEqualTo("unreadable");
        assertThat(failure.answer()).isEqualTo(new ProviderException.Answer("text/html", 25, null));
        assertThat(ProviderFailures.of(failure))
                .isEqualTo(com.budgetowl.bank.domain.ProviderFailure.UNREADABLE);
    }

    /** bridge.simplefin.org sends everything to beta-bridge: refused, and said so. */
    @ParameterizedTest
    @ValueSource(strings = {"claim", "fetch"})
    void describesARedirectWithItsHostOnly(String call) {
        fake.answer(
                exchange -> {
                    exchange.getResponseHeaders()
                            .add(
                                    "Location",
                                    "https://SENTINELUSER:SENTINELPASS@Beta-Bridge.SimpleFIN.org/"
                                            + "?q=SENTINELQUERY");
                    exchange.getResponseHeaders().add("Content-Type", "text/html");
                    FakeSimpleFin.respond(exchange, 302, "moved SENTINELBODY");
                });

        ProviderException failure =
                "claim".equals(call)
                        ? failureOf(
                                () -> provider().claim(Secret.of(FakeSimpleFin.token(CLAIM_URL))))
                        : fetchFailure(provider());

        assertThat(failure.status()).hasValue(302);
        assertThat(failure.answer().redirectHost()).isEqualTo("beta-bridge.simplefin.org");
        assertThat(failure.answer().contentType()).isEqualTo("text/html");
        assertThat(ProviderFailures.of(failure))
                .isEqualTo(com.budgetowl.bank.domain.ProviderFailure.REDIRECTED);
        assertThat(fake.requests).as("never followed").hasSize(1);
    }

    @Test
    void writesAnOddMediaTypeOrLocationAsNothingMore() {
        fake.answer(
                exchange -> {
                    exchange.getResponseHeaders().add("Location", "javascript:SENTINEL");
                    exchange.getResponseHeaders().add("Content-Type", "SENTINEL value here");
                    FakeSimpleFin.respond(exchange, 301, "");
                });

        ProviderException failure = fetchFailure(provider());

        assertThat(failure.answer().contentType()).isEqualTo("other");
        assertThat(failure.answer().redirectHost()).isNull();
    }

    @Test
    void refusesACompressedAnswer() {
        fake.answer(
                exchange -> {
                    exchange.getResponseHeaders().add("Content-Encoding", "gzip");
                    FakeSimpleFin.respond(exchange, 200, "bomb");
                });

        assertThat(fetchFailure(provider()).failure()).isEqualTo("compressed");
    }

    @Test
    void endsATrickledBodyAtTheTotalDeadline() {
        fake.answer(
                exchange -> {
                    exchange.sendResponseHeaders(200, 0);
                    try (OutputStream out = exchange.getResponseBody()) {
                        // Each byte arrives well inside any per-read timeout.
                        for (int i = 0; i < 200; i++) {
                            out.write(' ');
                            out.flush();
                            Thread.sleep(100);
                        }
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                });
        SimpleFinProvider provider = fake.provider(fake.client(Duration.ofSeconds(1)), CLOCK);
        long started = System.nanoTime();

        ProviderException failure = fetchFailure(provider);

        assertThat(failure.kind()).isEqualTo(ProviderException.Kind.PROVIDER_DOWN);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void theDeadlineCoversNameLookup() {
        SimpleFinProvider provider =
                fake.provider(
                        fake.client(
                                new ProviderDnsResolver(
                                        host -> {
                                            try {
                                                Thread.sleep(20_000);
                                            } catch (InterruptedException stopped) {
                                                Thread.currentThread().interrupt();
                                            }
                                            return new InetAddress[0];
                                        },
                                        address -> true),
                                Duration.ofMillis(500)),
                        CLOCK);

        assertThat(fetchFailure(provider).failure()).isEqualTo("deadline");
    }

    /**
     * Control C10: at root DEBUG, over every success and failure path, neither the setup token nor
     * the access URL, its credentials, the header made of them, or bank text reaches a log line.
     */
    @Test
    void neverLogsATokenACredentialOrBankTextEvenAtDebug() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Logger httpClient = (Logger) LoggerFactory.getLogger("org.apache.hc");
        Level rootBefore = root.getLevel();
        Level httpBefore = httpClient.getLevel();
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        root.addAppender(captured);
        root.setLevel(Level.DEBUG);
        // As if an operator had turned the client's own logging up as far as it goes.
        httpClient.setLevel(Level.TRACE);
        String token = FakeSimpleFin.token(CLAIM_URL);
        try {
            LoggerFactory.getLogger(getClass()).debug("capture is working");

            fake.answer(200, ACCESS_URL);
            provider().claim(Secret.of(token));
            fake.answer(403, "SENTINELBODY");
            failureOf(() -> provider().claim(Secret.of(token)));
            fake.answer(200, "https://SENTINELUSER:SENTINELPASS@evil.test/x");
            failureOf(() -> provider().claim(Secret.of(token)));

            fake.answer(200, ACCOUNTS);
            provider().fetchAccounts(Secret.of(ACCESS_URL), WINDOW);
            fake.answer(401, "SENTINELBODY");
            fetchFailure(provider());
            fake.answer(200, "SENTINELBODY is not json");
            fetchFailure(provider());
            fake.answer(200, "{\"accounts\": \"SENTINELPAYEE\"}");
            fetchFailure(provider());
            fake.answer(
                    exchange -> {
                        exchange.getResponseHeaders().add("Set-Cookie", "a=SENTINELCOOKIE");
                        exchange.close();
                    });
            fetchFailure(provider());
        } finally {
            root.detachAppender(captured);
            root.setLevel(rootBefore);
            httpClient.setLevel(httpBefore);
        }

        List<String> lines =
                captured.list.stream()
                        .map(
                                event ->
                                        event.getFormattedMessage()
                                                + (event.getThrowableProxy() == null
                                                        ? ""
                                                        : ThrowableProxyUtil.asString(
                                                                event.getThrowableProxy())))
                        .toList();
        assertThat(lines).contains("capture is working");
        assertThat(lines)
                .noneMatch(line -> line.contains("SENTINEL"))
                .noneMatch(line -> line.contains("SETUPSECRET123"))
                .noneMatch(line -> line.contains(token))
                .noneMatch(line -> line.contains(BASIC.substring("Basic ".length())));
    }
}
