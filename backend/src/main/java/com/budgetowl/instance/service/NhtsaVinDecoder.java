package com.budgetowl.instance.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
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
 * NHTSA's vPIC VIN decoder: {@code GET {base}/api/vehicles/DecodeVinValues/{VIN}?format=json},
 * answering {@code {"Count":1,"Results":[{"ModelYear":"2021","Make":"HONDA","Model":"Civic",
 * "Trim":"EX",...}]}}, every value a string. Free, keyless, run by the US government (#151,
 * ADR-0073).
 *
 * <p><b>Everything about the answer is distrusted</b>, as {@link GoldApiPriceSource} distrusts its
 * own: only a {@code 200} is read, the body is cut off past {@link #MAXIMUM_BODY_BYTES}, the JSON
 * is read as a stream with small limits, only four fields of the first result are kept, and each is
 * cleaned ({@link #clean}) and bounded. The whole exchange runs under one deadline.
 *
 * <p><b>The request carries the VIN and nothing else</b>: the VIN in the path, a fixed query, no
 * cookie, no auth header, no body. The client follows no redirects. The VIN is never logged.
 */
public final class NhtsaVinDecoder implements VinDecoder {

    /** A real answer is about 4 KB: some 150 fields, most of them empty. */
    static final int MAXIMUM_BODY_BYTES = 64 * 1024;

    static final String USER_AGENT = "Budget-Owl";

    /** As much of make, model or trim as is kept. */
    static final int MAXIMUM_TEXT = 60;

    private static final Pattern VIN = Pattern.compile("^[A-HJ-NPR-Z0-9]{17}$");

    private static final Pattern YEAR = Pattern.compile("^\\d{4}$");

    private static final JsonFactory JSON =
            JsonFactory.builder()
                    .streamReadConstraints(
                            StreamReadConstraints.builder()
                                    .maxNestingDepth(8)
                                    .maxNumberLength(40)
                                    .maxStringLength(2_000)
                                    .maxNameLength(64)
                                    .maxDocumentLength(MAXIMUM_BODY_BYTES)
                                    .build())
                    .build();

    private final HttpClient http;
    private final String base;
    private final Duration requestTimeout;

    /**
     * @param baseUrl already checked by {@code VehicleValueProperties}; trailing slashes dropped
     */
    public NhtsaVinDecoder(HttpClient http, URI baseUrl, Duration requestTimeout) {
        this.http = Objects.requireNonNull(http, "http");
        this.base = baseUrl.toString().replaceAll("/+$", "");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
    }

    @Override
    public String host() {
        return URI.create(base).getHost().toLowerCase(Locale.ROOT);
    }

    @Override
    public Decoded decode(String vin) throws Unavailable {
        // The caller checked it; checked again because it becomes part of a URL.
        if (vin == null || !VIN.matcher(vin).matches()) {
            throw new Unavailable("not-a-vin");
        }
        HttpRequest request =
                HttpRequest.newBuilder(
                                URI.create(
                                        base
                                                + "/api/vehicles/DecodeVinValues/"
                                                + vin
                                                + "?format=json"))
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
                                        ? new GoldApiPriceSource.CappedBody(MAXIMUM_BODY_BYTES)
                                        : HttpResponse.BodySubscribers.replacing(new byte[0]));
        HttpResponse<byte[]> response;
        try {
            response = pending.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            pending.cancel(true);
            throw new Unavailable("timeout", late);
        } catch (ExecutionException failed) {
            // The cause travels no further: its message could quote the request, and so the VIN.
            // The request's own timeout is the same deadline, and can fire first.
            throw new Unavailable(
                    failed.getCause() instanceof HttpTimeoutException ? "timeout" : "unreachable");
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
        return parse(body);
    }

    /** Reads one answer. Package-private so the refusals can be proved without a server. */
    static Decoded parse(byte[] body) throws Unavailable {
        try (JsonParser parser = JSON.createParser(body)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new Unavailable("not-an-object");
            }
            Decoded decoded = null;
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = parser.currentName();
                JsonToken value = parser.nextToken();
                if ("Results".equals(name) && value == JsonToken.START_ARRAY) {
                    decoded = firstResult(parser);
                } else {
                    parser.skipChildren();
                }
            }
            if (parser.currentToken() != JsonToken.END_OBJECT || parser.nextToken() != null) {
                throw new Unavailable("not-an-object");
            }
            if (decoded == null) {
                throw new Unavailable("no-results");
            }
            return decoded;
        } catch (JacksonException malformed) {
            throw new Unavailable("malformed", malformed);
        }
    }

    /** The first object of {@code Results}; any after it are read past and ignored. */
    private static Decoded firstResult(JsonParser parser) throws Unavailable {
        Decoded first = null;
        JsonToken next;
        while ((next = parser.nextToken()) != JsonToken.END_ARRAY) {
            if (next != JsonToken.START_OBJECT) {
                throw new Unavailable("not-a-result");
            }
            String year = null;
            String make = null;
            String model = null;
            String trim = null;
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String name = parser.currentName();
                JsonToken value = parser.nextToken();
                if (value != JsonToken.VALUE_STRING) {
                    parser.skipChildren();
                    continue;
                }
                switch (name) {
                    case "ModelYear" -> year = parser.getString();
                    case "Make" -> make = parser.getString();
                    case "Model" -> model = parser.getString();
                    case "Trim" -> trim = parser.getString();
                    default -> {
                        // Some 150 other fields; none is wanted.
                    }
                }
            }
            if (first == null) {
                first = new Decoded(year(year), clean(make), clean(model), clean(trim));
            }
        }
        return first;
    }

    /** A four-digit year from 1900 to 2100, or none. */
    static Integer year(String text) {
        if (text == null || !YEAR.matcher(text.strip()).matches()) {
            return null;
        }
        int year = Integer.parseInt(text.strip());
        return year >= 1900 && year <= 2100 ? year : null;
    }

    /**
     * Printable text only: control and format characters dropped, runs of space made one, cut to
     * {@link #MAXIMUM_TEXT} code points. Blank, or vPIC's {@code "Not Applicable"}, is none.
     */
    static String clean(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder kept = new StringBuilder(Math.min(text.length(), 200));
        text.codePoints()
                .map(point -> Character.isWhitespace(point) ? ' ' : point)
                .filter(point -> !Character.isISOControl(point))
                .filter(point -> Character.getType(point) != Character.FORMAT)
                .filter(point -> Character.getType(point) != Character.PRIVATE_USE)
                .filter(point -> Character.getType(point) != Character.UNASSIGNED)
                .forEach(kept::appendCodePoint);
        String cleaned = kept.toString().replaceAll(" {2,}", " ").strip();
        if (cleaned.isEmpty() || "not applicable".equalsIgnoreCase(cleaned)) {
            return null;
        }
        if (cleaned.codePointCount(0, cleaned.length()) > MAXIMUM_TEXT) {
            cleaned = cleaned.substring(0, cleaned.offsetByCodePoints(0, MAXIMUM_TEXT)).strip();
        }
        return cleaned;
    }

    @Override
    public String toString() {
        return "NhtsaVinDecoder[host=" + host() + "]";
    }
}
