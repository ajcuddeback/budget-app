package com.budgetowl.instance.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * FHFA's House Price Index master file: {@code GET} of one public CSV, no key, no query (ADR-0072).
 *
 * <p><b>Read as it arrives, under one deadline, up to a cap.</b> The body is handed to a {@link
 * HousePriceIndexFile} piece by piece, so the file is never held whole; past {@code maximumBytes}
 * the download stops and is refused. {@code HttpRequest.timeout} stops at the headers, so the whole
 * exchange, body included, also runs under {@code requestTimeout}, and is cancelled on expiry. Only
 * a {@code 200} is read. The client follows no redirects, so the file cannot be fetched from
 * anywhere the URL does not name.
 */
public final class FhfaIndexSource implements HousePriceIndexSource {

    /**
     * A generic name, and no version: the request says no more about this instance than it must.
     */
    static final String USER_AGENT = "Budget-Owl";

    private final HttpClient http;
    private final URI url;
    private final Duration requestTimeout;
    private final long maximumBytes;

    /**
     * @param url already checked by {@code HousePriceIndexProperties}
     */
    public FhfaIndexSource(HttpClient http, URI url, Duration requestTimeout, long maximumBytes) {
        this.http = Objects.requireNonNull(http, "http");
        this.url = Objects.requireNonNull(url, "url");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.maximumBytes = maximumBytes;
    }

    @Override
    public String host() {
        return url.getHost().toLowerCase(Locale.ROOT);
    }

    @Override
    public HousePriceIndexFile.Contents download() throws Unavailable {
        HttpRequest request =
                HttpRequest.newBuilder(url)
                        .timeout(requestTimeout)
                        .header("Accept", "text/csv, text/plain")
                        .header("User-Agent", USER_AGENT)
                        .GET()
                        .build();
        CompletableFuture<HttpResponse<Read>> pending =
                http.sendAsync(
                        request,
                        info ->
                                info.statusCode() == 200
                                        ? new Reading(maximumBytes)
                                        : HttpResponse.BodySubscribers.replacing(
                                                Read.failed("status")));
        HttpResponse<Read> response;
        try {
            response = pending.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            pending.cancel(true);
            throw new Unavailable("timeout", late);
        } catch (ExecutionException failed) {
            throw new Unavailable(OutboundFailure.reason(failed), failed.getCause());
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new Unavailable("interrupted", interrupted);
        }
        Read read = response.body();
        if (response.statusCode() != 200 || read.failure() != null) {
            throw new Unavailable(read.failure() == null ? "status" : read.failure());
        }
        return read.contents();
    }

    /** What reading a body came to: the file's contents, or a fixed word saying why not. */
    record Read(HousePriceIndexFile.Contents contents, String failure) {

        static Read failed(String failure) {
            return new Read(null, failure);
        }
    }

    /**
     * Feeds the body to the file reader as it arrives and stops reading at the cap or at the
     * reader's first refusal. Signals arrive one at a time (the Flow contract), so no locking.
     */
    static final class Reading implements HttpResponse.BodySubscriber<Read> {

        private final long limit;
        private final HousePriceIndexFile file = new HousePriceIndexFile();
        private final CompletableFuture<Read> result = new CompletableFuture<>();
        private Flow.Subscription subscription;
        private long received;

        Reading(long limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<Read> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription given) {
            this.subscription = given;
            given.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (result.isDone()) {
                return;
            }
            for (ByteBuffer item : items) {
                received += item.remaining();
                if (received > limit) {
                    subscription.cancel();
                    result.complete(Read.failed("too-large"));
                    return;
                }
                file.accept(item);
                if (file.refusal() != null) {
                    subscription.cancel();
                    result.complete(Read.failed(file.refusal()));
                    return;
                }
            }
        }

        @Override
        public void onError(Throwable failure) {
            result.completeExceptionally(failure);
        }

        @Override
        public void onComplete() {
            if (result.isDone()) {
                return;
            }
            try {
                result.complete(new Read(file.finish(), null));
            } catch (HousePriceIndexFile.Refused refused) {
                result.complete(Read.failed(refused.reason()));
            }
        }
    }
}
