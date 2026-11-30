package com.budgetowl.instance.service;

import com.budgetowl.instance.domain.Metal;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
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
 * one object. {@code price} must be a JSON number, and is taken from its <em>text</em> into a
 * {@link BigDecimal} — never through a {@code double}, which could not hold 2341.1 exactly either.
 * A {@code symbol} or {@code currency} that is present must be the one asked for and {@code USD}.
 * Whether the price is plausible is {@link MetalPriceService}'s judgement, not this class's.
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

    @Override
    public Quote fetch(Metal metal) throws Unavailable {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(base + "/price/" + metal.symbol()))
                        .timeout(requestTimeout)
                        .header("Accept", "application/json")
                        .header("User-Agent", USER_AGENT)
                        .GET()
                        .build();
        byte[] body;
        try {
            HttpResponse<InputStream> response =
                    http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream stream = response.body()) {
                if (response.statusCode() != 200) {
                    throw new Unavailable("status");
                }
                body = stream.readNBytes(MAXIMUM_BODY_BYTES + 1);
            }
        } catch (IOException failed) {
            throw new Unavailable("unreachable", failed);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Unavailable("interrupted", interrupted);
        }
        if (body.length > MAXIMUM_BODY_BYTES) {
            throw new Unavailable("too-large");
        }
        return parse(metal, body, clock.instant());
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
                        price = new BigDecimal(parser.getString());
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
        // A provider's clock that runs ahead is not allowed to make a price look newer than it is.
        boolean usable =
                takenAt != null && !takenAt.isAfter(receivedAt.plus(Duration.ofMinutes(5)));
        return new Quote(metal, price, usable ? takenAt : receivedAt);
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
