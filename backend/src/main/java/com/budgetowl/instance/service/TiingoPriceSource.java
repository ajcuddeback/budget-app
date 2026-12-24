package com.budgetowl.instance.service;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;

/**
 * Tiingo's end-of-day prices: {@code GET {base}/tiingo/daily/{ticker}/prices} with the header
 * {@code Authorization: Token {key}}, answering a JSON array holding the latest day, such as {@code
 * [{"date":"2026-12-22T00:00:00.000Z","close":312.45,...}]} (ADR-0071).
 *
 * <p><b>Everything about the answer is distrusted</b>, as {@link GoldApiPriceSource} distrusts its
 * own: only a {@code 200} is read, the body is cut off past {@link #MAXIMUM_BODY_BYTES}, the JSON
 * is read as a stream with small limits, {@code close} must be a JSON number written as plain
 * decimal text and is taken from that text into a {@link BigDecimal}, never through a {@code
 * double}, and the whole exchange runs under one deadline. The day must be recent ({@link #OLDEST})
 * and not in the future. Whether the price is plausible is {@link SecurityPriceService}'s
 * judgement.
 *
 * <p><b>The request carries the ticker and the self-hoster's key, nothing else</b>: no query, no
 * cookie, no body. The key is sent only as a header to the configured host, and is never logged,
 * returned or printed. The client follows no redirects.
 */
public final class TiingoPriceSource implements SecurityPriceSource {

    /** A real answer is a few hundred bytes. */
    static final int MAXIMUM_BODY_BYTES = 64 * 1024;

    static final String USER_AGENT = "Budget-Owl";

    /** A price as plain decimal text: up to 7 whole digits and 8 decimals, no sign, no exponent. */
    static final Pattern PLAIN_PRICE = Pattern.compile("^\\d{1,7}(\\.\\d{1,8})?$");

    /** A close older than this is a ticker that stopped trading, not today's price. */
    static final Duration OLDEST = Duration.ofDays(10);

    static final Duration NEWEST = Duration.ofDays(1);

    /** At most this many days in one answer; the latest is all that is asked for. */
    static final int MAXIMUM_ROWS = 400;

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
    private final String key;
    private final Duration requestTimeout;
    private final Clock clock;

    /**
     * @param baseUrl already checked by {@code SecurityPriceProperties}; trailing slashes dropped
     * @param key the self-hoster's key, already checked, or empty for none
     */
    public TiingoPriceSource(
            HttpClient http, URI baseUrl, String key, Duration requestTimeout, Clock clock) {
        this.http = Objects.requireNonNull(http, "http");
        this.base = baseUrl.toString().replaceAll("/+$", "");
        this.key = key == null ? "" : key;
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public String host() {
        return URI.create(base).getHost().toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean configured() {
        return !key.isEmpty();
    }

    /** Tiingo's form of a ticker: lower case, with a share class after a dash ({@code brk-b}). */
    static String path(String symbol) {
        return "/tiingo/daily/" + symbol.toLowerCase(Locale.ROOT).replace('.', '-') + "/prices";
    }

    @Override
    public Quote fetch(String symbol) throws Unavailable {
        if (!configured()) {
            throw new Unavailable("no-key");
        }
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(base + path(symbol)))
                        .timeout(requestTimeout)
                        .header("Accept", "application/json")
                        .header("User-Agent", USER_AGENT)
                        .header("Authorization", "Token " + key)
                        .GET()
                        .build();
        CompletableFuture<HttpResponse<byte[]>> pending =
                http.sendAsync(
                        request,
                        info ->
                                info.statusCode() == 200
                                        ? new GoldApiPriceSource.CappedBody(MAXIMUM_BODY_BYTES)
                                        : HttpResponse.BodySubscribers.replacing(new byte[0]));
        HttpResponse<byte[]> response;
        try {
            response = pending.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            pending.cancel(true);
            throw new Unavailable("timeout", late);
        } catch (ExecutionException failed) {
            // The cause's type only travels on: a message could quote the request.
            throw new Unavailable("unreachable");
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
        return parse(symbol, body, clock.instant());
    }

    /** Reads one answer: the last day of the array. Package-private so refusals can be proved. */
    static Quote parse(String symbol, byte[] body, Instant receivedAt) throws Unavailable {
        BigDecimal price = null;
        Instant takenAt = null;
        int rows = 0;
        try (JsonParser parser = JSON.createParser(body)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new Unavailable("not-an-array");
            }
            JsonToken next;
            while ((next = parser.nextToken()) == JsonToken.START_OBJECT) {
                if (++rows > MAXIMUM_ROWS) {
                    throw new Unavailable("too-many-rows");
                }
                BigDecimal rowPrice = null;
                Instant rowDate = null;
                while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                    String name = parser.currentName();
                    JsonToken value = parser.nextToken();
                    switch (name) {
                        case "close" -> rowPrice = plain(value, parser);
                        case "date" -> rowDate = instantOrNull(value, parser);
                        default -> parser.skipChildren();
                    }
                }
                // Each day is read whole; the last one is the answer.
                price = rowPrice;
                takenAt = rowDate;
            }
            if (next != JsonToken.END_ARRAY || parser.nextToken() != null) {
                throw new Unavailable("not-an-array");
            }
        } catch (JacksonException | NumberFormatException malformed) {
            throw new Unavailable("malformed", malformed);
        }
        if (price == null) {
            throw new Unavailable("no-price");
        }
        if (takenAt == null) {
            throw new Unavailable("no-date");
        }
        if (takenAt.isBefore(receivedAt.minus(OLDEST))) {
            throw new Unavailable("stale");
        }
        if (takenAt.isAfter(receivedAt.plus(NEWEST))) {
            throw new Unavailable("future");
        }
        return new Quote(symbol, price, takenAt);
    }

    /**
     * Plain digits only, before any BigDecimal exists: an exponent such as {@code 1e600000000} is a
     * short token that would cost minutes and gigabytes to scale.
     */
    private static BigDecimal plain(JsonToken value, JsonParser parser) throws Unavailable {
        if (value != JsonToken.VALUE_NUMBER_INT && value != JsonToken.VALUE_NUMBER_FLOAT) {
            throw new Unavailable("price-not-a-number");
        }
        String text = parser.getString();
        if (!PLAIN_PRICE.matcher(text).matches()) {
            throw new Unavailable("price-not-plain");
        }
        return new BigDecimal(text);
    }

    private static Instant instantOrNull(JsonToken value, JsonParser parser) {
        if (value != JsonToken.VALUE_STRING) {
            parser.skipChildren();
            return null;
        }
        String text = parser.getString();
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }

    /** The key is never printed. */
    @Override
    public String toString() {
        return "TiingoPriceSource[host=" + host() + "]";
    }
}
