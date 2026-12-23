package com.budgetowl.bank.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.net.ssl.SSLContext;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.config.TlsConfig;
import org.apache.hc.client5.http.impl.DefaultSchemePortResolver;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.BasicHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.DefaultHttpClientConnectionOperator;
import org.apache.hc.client5.http.impl.io.ManagedHttpClientConnectionFactory;
import org.apache.hc.client5.http.impl.routing.DefaultRoutePlanner;
import org.apache.hc.client5.http.io.DetachedSocketFactory;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.config.Http1Config;
import org.apache.hc.core5.http.config.RegistryBuilder;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;

/**
 * One HTTPS exchange with a bank provider (controls C8 to C10).
 *
 * <ul>
 *   <li>The connection goes to the address {@link ProviderDnsResolver} checked; SNI, certificate
 *       and host name checks use the name.
 *   <li>Direct: no HTTP or SOCKS proxy, whatever the system properties say.
 *   <li>No redirects, retries, cookies, cached credentials or compression.
 *   <li>One deadline over everything, name lookup to last byte, and a cap on the body.
 *   <li>A new client and connection each time, so every call resolves and checks again.
 * </ul>
 */
final class SimpleFinHttpClient {

    private static final String SCHEME = "https";
    private static final String USER_AGENT = "Budget-Owl";
    private static final int OK = 200;

    /** A plain socket that ignores {@code socksProxyHost}. */
    private static final DetachedSocketFactory DIRECT = proxy -> new Socket(Proxy.NO_PROXY);

    private final ProviderDnsResolver resolver;
    private final SSLContext tls;
    private final int port;
    private final Duration deadline;

    /** Everything a test changes to reach a fake provider on loopback. */
    SimpleFinHttpClient(ProviderDnsResolver resolver, SSLContext tls, int port, Duration deadline) {
        this.resolver = resolver;
        this.tls = tls;
        this.port = port;
        this.deadline = deadline;
    }

    /** Public addresses only, port 443, the JVM's trusted certificates. */
    static SimpleFinHttpClient direct(Duration deadline) {
        return direct(InetAddress::getAllByName, deadline);
    }

    /** The production wiring with only the name lookup replaceable, so a test can prove it. */
    static SimpleFinHttpClient direct(ProviderDnsResolver.Lookup lookup, Duration deadline) {
        try {
            return new SimpleFinHttpClient(
                    new ProviderDnsResolver(lookup, PublicAddresses::isPublic),
                    SSLContext.getDefault(),
                    443,
                    deadline);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("TLS is unavailable", impossible);
        }
    }

    /**
     * @param path the path and query, already from an allowed URL
     * @param authorization the {@code Authorization} header, when the call has one
     */
    record Call(
            String method,
            String host,
            String path,
            Optional<String> authorization,
            int maximumBytes) {
        @Override
        public String toString() {
            return "Call[" + method + " " + host + "]";
        }
    }

    /** The status, and the body of a {@code 200}. Any other body is never read. */
    record Answer(int status, byte[] body) {
        @Override
        public String toString() {
            return "Answer[" + status + "]";
        }
    }

    Answer exchange(Call call) throws ProviderException {
        HttpClientLogSilencer.install();
        FutureTask<Answer> task = new FutureTask<>(() -> send(call));
        Thread.ofVirtual().name("bank-provider-call").start(task);
        try {
            return task.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            // Interrupting a virtual thread closes the socket it is blocked on.
            task.cancel(true);
            throw ProviderException.of(ProviderException.Kind.PROVIDER_DOWN, "deadline");
        } catch (InterruptedException interrupted) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw ProviderException.of(ProviderException.Kind.PROVIDER_DOWN, "interrupted");
        } catch (ExecutionException failed) {
            // The class of the failure only. Its message can quote the URL or the response.
            Throwable cause = failed.getCause();
            if (cause instanceof ProviderException known) {
                throw known;
            }
            throw ProviderException.of(
                    ProviderException.Kind.PROVIDER_DOWN, cause.getClass().getSimpleName());
        }
    }

    private Answer send(Call call) throws IOException, ProviderException {
        HttpUriRequestBase request =
                new HttpUriRequestBase(
                        call.method(),
                        URI.create(SCHEME + "://" + call.host() + ":" + port + call.path()));
        request.setHeader("Accept", "application/json");
        request.setHeader("User-Agent", USER_AGENT);
        call.authorization().ifPresent(value -> request.setHeader("Authorization", value));
        if ("POST".equals(call.method())) {
            request.setEntity(new ByteArrayEntity(new byte[0], null));
        }
        CloseableHttpClient client = client();
        try {
            // The response is deliberately not closed on its own: closing it would read the rest
            // of a body that may just have been refused. The connection is thrown away instead.
            ClassicHttpResponse response =
                    client.executeOpen(new HttpHost(SCHEME, call.host(), port), request, null);
            return read(response, call.maximumBytes());
        } finally {
            request.cancel();
            client.close(CloseMode.IMMEDIATE);
        }
    }

    private static Answer read(ClassicHttpResponse response, int maximumBytes)
            throws IOException, ProviderException {
        int status = response.getCode();
        if (status != OK) {
            return new Answer(status, new byte[0]);
        }
        Header encoding = response.getFirstHeader("Content-Encoding");
        if (encoding != null && !"identity".equalsIgnoreCase(encoding.getValue())) {
            // None was asked for, and none is unpacked: the cap is on the bytes that are used.
            throw ProviderException.of(ProviderException.Kind.PROVIDER_DOWN, "compressed");
        }
        HttpEntity entity = response.getEntity();
        if (entity == null) {
            return new Answer(status, new byte[0]);
        }
        InputStream content = entity.getContent();
        byte[] body = content.readNBytes(maximumBytes + 1);
        if (body.length > maximumBytes) {
            throw ProviderException.of(ProviderException.Kind.PROVIDER_DOWN, "too-large");
        }
        return new Answer(status, body);
    }

    private CloseableHttpClient client() {
        Timeout timeout = Timeout.ofMilliseconds(deadline.toMillis());
        TlsSocketStrategy strategy = new DefaultClientTlsStrategy(tls);
        BasicHttpClientConnectionManager connections =
                new BasicHttpClientConnectionManager(
                        new DefaultHttpClientConnectionOperator(
                                DIRECT,
                                DefaultSchemePortResolver.INSTANCE,
                                resolver,
                                RegistryBuilder.<TlsSocketStrategy>create()
                                        .register(SCHEME, strategy)
                                        .build()),
                        ManagedHttpClientConnectionFactory.builder()
                                .http1Config(
                                        Http1Config.custom()
                                                .setMaxHeaderCount(64)
                                                .setMaxLineLength(8192)
                                                .build())
                                .build());
        connections.setConnectionConfig(
                ConnectionConfig.custom()
                        .setConnectTimeout(timeout)
                        .setSocketTimeout(timeout)
                        .build());
        connections.setTlsConfig(TlsConfig.custom().setHandshakeTimeout(timeout).build());
        return HttpClients.custom()
                .setConnectionManager(connections)
                .setRoutePlanner(new DefaultRoutePlanner(DefaultSchemePortResolver.INSTANCE))
                .setDefaultRequestConfig(
                        RequestConfig.custom()
                                .setRedirectsEnabled(false)
                                .setProtocolUpgradeEnabled(false)
                                .setResponseTimeout(timeout)
                                .build())
                .setConnectionReuseStrategy((request, response, context) -> false)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableAuthCaching()
                .disableContentCompression()
                .disableDefaultUserAgent()
                .build();
    }
}
