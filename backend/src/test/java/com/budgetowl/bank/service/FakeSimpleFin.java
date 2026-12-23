package com.budgetowl.bank.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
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
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.ExtendedSSLSession;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * A SimpleFIN stand-in on loopback, over real TLS with a certificate made for the run (no key is
 * committed). Nothing here touches the network.
 */
final class FakeSimpleFin implements AutoCloseable {

    static final String HOST = "bridge.simplefin.test";

    private static final char[] PASSWORD = "throwaway-test-store".toCharArray();

    record Seen(
            String method, String uri, String authorization, String sni, List<String> headers) {}

    final List<Seen> requests = new CopyOnWriteArrayList<>();
    private final HttpsServer server;
    private final SSLContext trusting;
    private volatile HttpHandler handler = exchange -> respond(exchange, 404, "");

    private FakeSimpleFin(HttpsServer server, SSLContext trusting) {
        this.server = server;
        this.trusting = trusting;
    }

    static FakeSimpleFin start(Path directory) throws Exception {
        return start(directory, HOST);
    }

    /**
     * @param certificateHost the name in the server's certificate
     */
    static FakeSimpleFin start(Path directory, String certificateHost) throws Exception {
        Path store = directory.resolve(certificateHost + ".p12");
        List<String> command =
                new ArrayList<>(
                        List.of(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-keyalg",
                                "EC",
                                "-alias",
                                "fake",
                                "-validity",
                                "2",
                                "-dname",
                                "CN=" + certificateHost,
                                "-ext",
                                "SAN=dns:" + certificateHost,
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
        trust.setCertificateEntry("fake", keys.getCertificate("fake"));
        TrustManagerFactory trustManagers =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trust);
        SSLContext trusting = SSLContext.getInstance("TLS");
        trusting.init(null, trustManagers.getTrustManagers(), null);

        HttpsServer server =
                HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(serving));
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        FakeSimpleFin fake = new FakeSimpleFin(server, trusting);
        server.createContext("/", fake::handle);
        server.start();
        return fake;
    }

    private void handle(HttpExchange exchange) throws IOException {
        ExtendedSSLSession session =
                (ExtendedSSLSession) ((HttpsExchange) exchange).getSSLSession();
        String sni =
                session.getRequestedServerNames().stream()
                        .map(name -> ((SNIHostName) name).getAsciiName())
                        .findFirst()
                        .orElse("");
        requests.add(
                new Seen(
                        exchange.getRequestMethod(),
                        exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        sni,
                        exchange.getRequestHeaders().keySet().stream()
                                .map(String::toLowerCase)
                                .toList()));
        exchange.getRequestBody().readAllBytes();
        handler.handle(exchange);
    }

    void answer(HttpHandler next) {
        this.handler = next;
    }

    void answer(int status, String body) {
        answer(exchange -> respond(exchange, status, body));
    }

    static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    int port() {
        return server.getAddress().getPort();
    }

    /** A client that may reach this server: the one seam production does not have. */
    SimpleFinHttpClient client(Duration deadline) {
        return client(
                new ProviderDnsResolver(
                        host -> new InetAddress[] {InetAddress.getLoopbackAddress()},
                        address -> true),
                deadline);
    }

    SimpleFinHttpClient client(ProviderDnsResolver resolver, Duration deadline) {
        return new SimpleFinHttpClient(resolver, trusting, port(), deadline);
    }

    SimpleFinProvider provider(SimpleFinHttpClient client, Clock clock) {
        return new SimpleFinProvider(new ProviderUrlPolicy(List.of(HOST)), client, clock);
    }

    static String token(String claimUrl) {
        return Base64.getEncoder().encodeToString(claimUrl.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
