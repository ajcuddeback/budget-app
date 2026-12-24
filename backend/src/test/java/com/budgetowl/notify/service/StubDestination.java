package com.budgetowl.notify.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * An ntfy server or webhook stand-in on loopback, over real TLS with a certificate made for the run
 * (no key is committed), or plain HTTP. Nothing here touches the network.
 */
final class StubDestination implements AutoCloseable {

    static final String HOST = "ntfy.test";

    private static final char[] PASSWORD = "throwaway-test-store".toCharArray();

    /** One request as it arrived. Header names are lower case. */
    record Seen(String method, String path, Map<String, String> headers, String body) {}

    /** What the stub does with the next request. */
    record Answer(int status, String location, Duration delay, int bodyBytes, boolean drip) {
        Answer(int status, String location, Duration delay, int bodyBytes) {
            this(status, location, delay, bodyBytes, false);
        }

        static Answer ok() {
            return new Answer(200, null, Duration.ZERO, 2);
        }

        /** A 200 whose body of {@code bytes} arrives 8 KB every 20 ms. */
        static Answer drip(int bytes) {
            return new Answer(200, null, Duration.ZERO, bytes, true);
        }
    }

    /** Body bytes the stub managed to write, for the read-cap test. */
    final java.util.concurrent.atomic.AtomicLong written =
            new java.util.concurrent.atomic.AtomicLong();

    final List<Seen> requests = new CopyOnWriteArrayList<>();
    private final HttpServer server;
    private final SSLContext trusting;
    private volatile Answer answer = Answer.ok();

    private StubDestination(HttpServer server, SSLContext trusting) {
        this.server = server;
        this.trusting = trusting;
    }

    static StubDestination https(Path directory) throws Exception {
        Path store = directory.resolve(HOST + ".p12");
        List<String> command =
                new ArrayList<>(
                        List.of(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-keyalg",
                                "EC",
                                "-alias",
                                "stub",
                                "-validity",
                                "2",
                                "-dname",
                                "CN=" + HOST,
                                "-ext",
                                "SAN=dns:" + HOST,
                                "-storetype",
                                "PKCS12",
                                "-keystore",
                                store.toString(),
                                "-storepass",
                                new String(PASSWORD)));
        Process keytool =
                new ProcessBuilder(command)
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
        if (!keytool.waitFor(60, TimeUnit.SECONDS) || keytool.exitValue() != 0) {
            throw new IllegalStateException("keytool failed");
        }
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, PASSWORD);
        }
        KeyManagerFactory keyManagers =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagers.init(keys, PASSWORD);
        SSLContext serving = SSLContext.getInstance("TLS");
        serving.init(keyManagers.getKeyManagers(), null, null);

        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry("stub", keys.getCertificate("stub"));
        TrustManagerFactory trustManagers =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trust);
        SSLContext trusting = SSLContext.getInstance("TLS");
        trusting.init(null, trustManagers.getTrustManagers(), null);

        HttpsServer server =
                HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(serving));
        return start(server, trusting);
    }

    static StubDestination plain() throws Exception {
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        return start(server, SSLContext.getDefault());
    }

    private static StubDestination start(HttpServer server, SSLContext trusting) {
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        StubDestination stub = new StubDestination(server, trusting);
        server.createContext("/", stub::handle);
        server.start();
        return stub;
    }

    private void handle(HttpExchange exchange) throws IOException {
        Map<String, String> headers =
                exchange.getRequestHeaders().entrySet().stream()
                        .collect(
                                Collectors.toMap(
                                        entry -> entry.getKey().toLowerCase(),
                                        entry -> String.join(",", entry.getValue()),
                                        (a, b) -> a));
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        requests.add(
                new Seen(
                        exchange.getRequestMethod(),
                        exchange.getRequestURI().toString(),
                        headers,
                        body));
        Answer now = answer;
        try {
            if (!now.delay().isZero()) {
                Thread.sleep(now.delay());
            }
            if (now.location() != null) {
                exchange.getResponseHeaders().add("Location", now.location());
            }
            byte[] reply =
                    "x".repeat(Math.max(0, now.bodyBytes())).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(now.status(), reply.length == 0 ? -1 : reply.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(reply);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException gone) {
            // The client hung up first (a deadline, or a capped read): what the test wants.
        } finally {
            exchange.close();
        }
    }

    void answer(Answer next) {
        this.answer = next;
    }

    void reset() {
        requests.clear();
        written.set(0);
        answer = Answer.ok();
    }

    int port() {
        return server.getAddress().getPort();
    }

    SSLContext trusting() {
        return trusting;
    }

    /**
     * A client that reaches this stub at {@link #HOST}: the name resolves to loopback, and loopback
     * is accepted only under that name. Every other address is judged by the production rules.
     */
    NotificationHttpClient client(Duration deadline) {
        return new NotificationHttpClient(
                host ->
                        HOST.equals(host)
                                ? new InetAddress[] {
                                    InetAddress.getByAddress(HOST, new byte[] {127, 0, 0, 1})
                                }
                                : InetAddress.getAllByName(host),
                (address, lan, plainHttp) ->
                        address.toString().startsWith(HOST + "/")
                                || NotificationAddresses.acceptable(address, lan, plainHttp),
                trusting,
                deadline);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
