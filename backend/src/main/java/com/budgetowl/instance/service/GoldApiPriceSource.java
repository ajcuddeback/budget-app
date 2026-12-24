package com.budgetowl.instance.service;

import com.budgetowl.instance.domain.Metal;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;

/**
 * gold-api.com's free, keyless spot price: {@code GET {base}/price/{symbol}} answering a small JSON
 * object such as {@code {"name":"Gold","price":2341.1,"symbol":"XAU","currency":"USD",
 * "updatedAt":"2026-11-30T09:12:00Z"}} (ADR-0050).
 *
 * <p><b>Everything about the answer is distrusted.</b> Only a {@code 200} is read; the body is cut
 * off past {@link #MAXIMUM_BODY_BYTES}; the JSON is read as a stream with small limits and must be
 * one object. {@code price} must be a JSON number written as plain decimal text ({@link
 * #PLAIN_PRICE}), and is taken from that <em>text</em> into a {@link BigDecimal} — never through a
 * {@code double}, which could not hold 2341.1 exactly either. The whole exchange, body included,
 * runs under one deadline. A {@code symbol} or {@code currency} that is present must be the one
 * asked for and {@code USD}. Whether the price is plausible is {@link MetalPriceService}'s
 * judgement, not this class's.
 *
 * <p><b>The request carries the symbol and nothing else</b>: no query, no cookie, no credential.
 * The client follows no redirects, so a provider cannot send the call anywhere else.
 */
public final class GoldApiPriceSource implements MetalPriceSource {

    /** A real answer is about 200 bytes. */
    static final int MAXIMUM_BODY_BYTES = 16 * 1024;

    /**
     * A generic name, and no version: the request says no more about this instance than it must.
     */
    static final String USER_AGENT = "Budget-Owl";

    /** A price as plain decimal text: up to 7 whole digits and 8 decimals, no sign, no exponent. */
    static final Pattern PLAIN_PRICE = Pattern.compile("^\\d{1,7}(\\.\\d{1,8})?$");

    static final Duration OLDEST_TAKEN_AT = Duration.ofDays(7);

    static final Duration NEWEST_TAKEN_AT = Duration.ofMinutes(5);

    private static final JsonFactory JSON =
            JsonFactory.builder()
                    .streamReadConstraints(
                            StreamReadConstraints.builder()
                                    .maxNestingDepth(8)
                                    .maxNumberLength(40)
                                    .maxStringLength(1_000)
                                    .maxNameLength(64)
                                    .maxDocumentLength(MAXIMUM_BODY_BYTES)
                                    .build())
                    .build();

    private final HttpClient http;
    private final String base;
    private final Duration requestTimeout;
    private final Clock clock;

    /**
     * @param baseUrl already checked by {@code MetalPriceProperties}; trailing slashes are dropped
     */
    public GoldApiPriceSource(HttpClient http, URI baseUrl, Duration requestTimeout, Clock clock) {
        this.http = Objects.requireNonNull(http, "http");
        this.base = baseUrl.toString().replaceAll("/+$", "");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String host() {
        return URI.create(base).getHost().toLowerCase(Locale.ROOT);
    }

    /**
     * One request, under one deadline that covers the body as well as the headers: {@code
     * HttpRequest.timeout} stops at the headers, so a provider that sends them and then stalls
     * would otherwise hold the scheduler's thread for ever. On expiry the exchange is cancelled.
     */
    @Override
    public Quote fetch(Metal metal) throws Unavailable {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(base + "/price/" + metal.symbol()))
                        .timeout(requestTimeout)
                        .header("Accept", "application/json")
                        .header("User-Agent", USER_AGENT)
                        .GET()
                        .build();
        CompletableFuture<HttpResponse<byte[]>> pending =
                http.sendAsync(
                        request,
                        info ->
                                info.statusCode() == 200
                                        ? new CappedBody(MAXIMUM_BODY_BYTES)
                                        : HttpResponse.BodySubscribers.replacing(new byte[0]));
        HttpResponse<byte[]> response;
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
        if (response.statusCode() != 200) {
            throw new Unavailable("status");
        }
        byte[] body = response.body();
        if (body.length > MAXIMUM_BODY_BYTES) {
            throw new Unavailable("too-large");
        }
        return parse(metal, body, clock.instant());
    }

    /**
     * Collects a body up to {@code limit + 1} bytes and then stops reading, so an endless answer
     * costs at most that much memory. Its signals arrive one at a time (the Flow contract), so it
     * needs no locking.
     */
    static final class CappedBody implements HttpResponse.BodySubscriber<byte[]> {

        private final int limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        CappedBody(int limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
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
                int take = Math.min(item.remaining(), limit + 1 - bytes.size());
                byte[] chunk = new byte[take];
                item.get(chunk);
                bytes.write(chunk, 0, take);
                if (bytes.size() > limit) {
                    subscription.cancel();
                    result.complete(bytes.toByteArray());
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
            result.complete(bytes.toByteArray());
        }
    }

    /** Reads one answer. Package-private so the refusals can be proved without a server. */
    static Quote parse(Metal metal, byte[] body, Instant receivedAt) throws Unavailable {
        BigDecimal price = null;
        Instant takenAt = null;
        try (JsonParser parser = JSON.createParser(body)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new Unavailable("not-an-object");
            }
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = parser.currentName();
                JsonToken value = parser.nextToken();
                switch (name) {
                    case "price" -> {
                        if (value != JsonToken.VALUE_NUMBER_INT
                                && value != JsonToken.VALUE_NUMBER_FLOAT) {
                            throw new Unavailable("price-not-a-number");
                        }
                        String text = parser.getString();
                        // Plain digits only, before any BigDecimal exists: an exponent such as
                        // 1e600000000 is a short token that would cost minutes and gigabytes to
                        // scale.
                        if (!PLAIN_PRICE.matcher(text).matches()) {
                            throw new Unavailable("price-not-plain");
                        }
                        price = new BigDecimal(text);
                    }
                    case "symbol" -> {
                        if (value != JsonToken.VALUE_STRING
                                || !metal.symbol().equalsIgnoreCase(parser.getString())) {
                            throw new Unavailable("wrong-symbol");
                        }
                    }
                    case "currency" -> {
                        if (value != JsonToken.VALUE_STRING
                                || !"USD".equalsIgnoreCase(parser.getString())) {
                            throw new Unavailable("wrong-currency");
                        }
                    }
                    case "updatedAt" -> takenAt = instantOrNull(value, parser);
                    default -> parser.skipChildren();
                }
            }
            if (parser.currentToken() != JsonToken.END_OBJECT || parser.nextToken() != null) {
                throw new Unavailable("not-an-object");
            }
        } catch (JacksonException | NumberFormatException malformed) {
            throw new Unavailable("malformed", malformed);
        }
        if (price == null) {
            throw new Unavailable("no-price");
        }
        return new Quote(metal, price, clamp(takenAt, receivedAt));
    }

    /**
     * When the provider says the price was true, held to [received − 7 days, received + 5 minutes]:
     * its clock may not make a price look newer than it is, nor file it in a past week's history.
     * No statement at all means when it was received.
     */
    static Instant clamp(Instant takenAt, Instant receivedAt) {
        if (takenAt == null) {
            return receivedAt;
        }
        Instant earliest = receivedAt.minus(OLDEST_TAKEN_AT);
        Instant latest = receivedAt.plus(NEWEST_TAKEN_AT);
        if (takenAt.isBefore(earliest)) {
            return earliest;
        }
        return takenAt.isAfter(latest) ? latest : takenAt;
    }

    private static Instant instantOrNull(JsonToken value, JsonParser parser) {
        if (value != JsonToken.VALUE_STRING) {
            parser.skipChildren();
            return null;
        }
        try {
            return Instant.parse(parser.getString());
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
