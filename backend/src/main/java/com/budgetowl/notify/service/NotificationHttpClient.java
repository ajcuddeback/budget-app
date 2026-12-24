package com.budgetowl.notify.service;

import com.budgetowl.bank.service.HttpClientLogSilencer;
import com.budgetowl.notify.domain.DeliveryFailure;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import javax.net.ssl.SSLContext;
import org.apache.hc.client5.http.classic.methods.HttpPost;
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
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.config.Http1Config;
import org.apache.hc.core5.http.config.RegistryBuilder;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;

/**
 * One {@code POST} to a member's destination (ADR-0074 decision 3), built as the bank client is
 * (ADR-0066):
 *
 * <ul>
 *   <li>The connection goes to the addresses {@link NotificationDnsResolver} checked, under {@link
 *       NotificationAddresses}' rules for this target; SNI, certificate and host name checks use
 *       the name.
 *   <li>Direct: no HTTP or SOCKS proxy, whatever the system properties say.
 *   <li>No redirects, retries, cookies, cached credentials or compression.
 *   <li>One deadline over everything, name lookup to last byte; at most {@link #READ_CAP} bytes of
 *       the answer read, and then thrown away.
 *   <li>A new client and connection each time, so every send resolves and checks again.
 * </ul>
 *
 * <p>The answer is never returned to anyone: only whether it was a success, or a coarse reason and
 * the status.
 */
public final class NotificationHttpClient {

    /** How much of an answer is read before the connection is dropped. */
    static final int READ_CAP = 4096;

    private static final String USER_AGENT = "Budget-Owl";

    /** A plain socket that ignores {@code socksProxyHost}. */
    private static final DetachedSocketFactory DIRECT = proxy -> new Socket(Proxy.NO_PROXY);

    /** Which addresses a target may reach; {@link NotificationAddresses} in production. */
    @FunctionalInterface
    interface AddressRule {
        boolean acceptable(InetAddress address, boolean lanAllowed, boolean plainHttp);
    }

    private final NotificationDnsResolver.Lookup lookup;
    private final AddressRule rule;
    private final SSLContext tls;
    private final Duration deadline;

    NotificationHttpClient(
            NotificationDnsResolver.Lookup lookup,
            AddressRule rule,
            SSLContext tls,
            Duration deadline) {
        this.lookup = lookup;
        this.rule = rule;
        this.tls = tls;
        this.deadline = deadline;
    }

    /** Production: real DNS, {@link NotificationAddresses}, the JVM's trusted certificates. */
    public static NotificationHttpClient direct(Duration deadline) {
        return direct(InetAddress::getAllByName, deadline);
    }

    /** The production rules with only the name lookup replaced, so a test can prove them. */
    static NotificationHttpClient direct(NotificationDnsResolver.Lookup lookup, Duration deadline) {
        try {
            return new NotificationHttpClient(
                    lookup, NotificationAddresses::acceptable, SSLContext.getDefault(), deadline);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("TLS is unavailable", impossible);
        }
    }

    /**
     * What to send.
     *
     * @param headers beyond {@code Content-Type} and {@code User-Agent}; may carry a token
     */
    public record Request(
            NotificationTarget target,
            ContentType contentType,
            byte[] body,
            Map<String, String> headers) {
        @Override
        public String toString() {
            return "Request[" + target.displayHost() + "]";
        }
    }

    /** How a send ended. {@code status} is the HTTP status of a {@code REJECTED} answer. */
    public record Outcome(boolean delivered, DeliveryFailure failure, Integer status) {

        static Outcome ok() {
            return new Outcome(true, null, null);
        }

        static Outcome failed(DeliveryFailure failure) {
            return new Outcome(false, failure, null);
        }

        static Outcome rejected(int status) {
            return new Outcome(false, DeliveryFailure.REJECTED, status);
        }

        public Optional<DeliveryFailure> failureReason() {
            return Optional.ofNullable(failure);
        }
    }

    /**
     * @param lanAllowed the administrator's home network switch, as it is now
     */
    public Outcome send(Request request, boolean lanAllowed) {
        HttpClientLogSilencer.install();
        FutureTask<Outcome> task = new FutureTask<>(() -> exchange(request, lanAllowed));
        Thread.ofVirtual().name("notification-send").start(task);
        try {
            return task.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            // Interrupting a virtual thread closes the socket it is blocked on.
            task.cancel(true);
            return Outcome.failed(DeliveryFailure.UNREACHABLE);
        } catch (InterruptedException interrupted) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            return Outcome.failed(DeliveryFailure.UNREACHABLE);
        } catch (ExecutionException failed) {
            // The cause is not logged or kept: its message can quote the URL.
            return failed.getCause() instanceof NotificationDnsResolver.RefusedAddressException
                    ? Outcome.failed(DeliveryFailure.ADDRESS_REFUSED)
                    : Outcome.failed(DeliveryFailure.UNREACHABLE);
        }
    }

    private Outcome exchange(Request request, boolean lanAllowed) throws IOException {
        NotificationTarget target = request.target();
        boolean plainHttp = !target.https();
        Predicate<InetAddress> acceptable =
                address -> rule.acceptable(address, lanAllowed, plainHttp);
        HttpPost post = new HttpPost(URI.create(target.url()));
        post.setHeader("User-Agent", USER_AGENT);
        request.headers().forEach(post::setHeader);
        post.setEntity(new ByteArrayEntity(request.body(), request.contentType()));
        CloseableHttpClient client = client(new NotificationDnsResolver(lookup, acceptable));
        try {
            // Not closed on its own: closing would read the rest of a body that may be huge. The
            // connection is thrown away instead.
            ClassicHttpResponse response =
                    client.executeOpen(
                            new HttpHost(target.scheme(), target.host(), target.port()),
                            post,
                            null);
            int status = response.getCode();
            drain(response);
            return status >= 200 && status < 300 ? Outcome.ok() : Outcome.rejected(status);
        } catch (NotificationDnsResolver.RefusedAddressException refused) {
            return Outcome.failed(DeliveryFailure.ADDRESS_REFUSED);
        } finally {
            post.cancel();
            client.close(CloseMode.IMMEDIATE);
        }
    }

    /** Reads at most {@link #READ_CAP} bytes so a server is not cut off mid-answer, then stops. */
    private static void drain(ClassicHttpResponse response) throws IOException {
        HttpEntity entity = response.getEntity();
        if (entity == null) {
            return;
        }
        try (InputStream content = entity.getContent()) {
            if (content != null) {
                content.readNBytes(READ_CAP);
            }
        } catch (IOException ignored) {
            // The answer is never used; a server that resets after its status line still answered.
        }
    }

    private CloseableHttpClient client(NotificationDnsResolver resolver) {
        Timeout timeout = Timeout.ofMilliseconds(deadline.toMillis());
        TlsSocketStrategy strategy = new DefaultClientTlsStrategy(tls);
        BasicHttpClientConnectionManager connections =
                new BasicHttpClientConnectionManager(
                        new DefaultHttpClientConnectionOperator(
                                DIRECT,
                                DefaultSchemePortResolver.INSTANCE,
                                resolver,
                                RegistryBuilder.<TlsSocketStrategy>create()
                                        .register("https", strategy)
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
                .setConnectionReuseStrategy((req, resp, context) -> false)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableAuthCaching()
                .disableContentCompression()
                .disableDefaultUserAgent()
                .build();
    }
}
