package com.budgetowl.idempotency.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What makes two requests "the same request" for an {@code Idempotency-Key} (ADR-0063): the
 * SHA-256, in lower-case hex, of the method, the route <em>template</em>, the path variables, the
 * query parameters and the canonical body.
 *
 * <p><b>Why a fingerprint at all.</b> A key says "this is the same user action"; the fingerprint
 * says whether the request that came with it is. A client that reuses a key for a different payment
 * has a bug, and answering it with the first payment's response would tell the user a payment they
 * just made had happened. It is refused instead.
 *
 * <p><b>Canonical body.</b> Object keys sorted, insignificant whitespace gone, numbers by value
 * ({@code 1.0} and {@code 1}), so a client that re-serialises a retry with a different key order
 * still matches. Strings stay exactly as sent: {@code "10.00"} and {@code "10.0"} are different
 * requests, because the server answers them differently. A body that is not JSON is hashed as the
 * bytes it is — the handler refuses it anyway, and the transaction it ran in is rolled back.
 *
 * <p>Every part is length-prefixed, so {@code ("a", "bc")} and {@code ("ab", "c")} cannot collide.
 * Pure: no Spring, no clock, no state.
 */
public final class RequestFingerprint {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private RequestFingerprint() {}

    /**
     * @param method the HTTP method
     * @param routeTemplate the matched pattern, such as {@code /api/goals/{id}/contributions} — not
     *     the URL, whose variables are separate
     * @param pathVariables by name
     * @param query by name, every value a parameter was sent with, in order
     * @param body the raw request body; empty for none
     */
    public static String of(
            String method,
            String routeTemplate,
            Map<String, String> pathVariables,
            Map<String, List<String>> query,
            byte[] body) {
        MessageDigest sha256 = digest();
        part(sha256, method);
        part(sha256, routeTemplate);

        Map<String, String> sortedVariables = new TreeMap<>(pathVariables);
        part(sha256, Integer.toString(sortedVariables.size()));
        sortedVariables.forEach(
                (name, value) -> {
                    part(sha256, name);
                    part(sha256, value);
                });

        Map<String, List<String>> sortedQuery = new TreeMap<>(query);
        part(sha256, Integer.toString(sortedQuery.size()));
        sortedQuery.forEach(
                (name, values) -> {
                    part(sha256, name);
                    part(sha256, Integer.toString(values.size()));
                    values.forEach(value -> part(sha256, value));
                });

        part(sha256, canonicalBody(body));
        return HexFormat.of().formatHex(sha256.digest());
    }

    /** Exposed for the tests: the body as it is compared. */
    static String canonicalBody(byte[] body) {
        if (body.length == 0) {
            return "";
        }
        try {
            StringBuilder out = new StringBuilder(body.length);
            write(JSON.readTree(body), out);
            return out.toString();
        } catch (RuntimeException notJson) {
            // Not JSON, or not JSON this reader accepts. The handler will answer it; all that is
            // needed here is that two identical bodies still match each other.
            return "raw:" + HexFormat.of().formatHex(digest().digest(body));
        }
    }

    private static void write(JsonNode node, StringBuilder out) {
        if (node.isObject()) {
            out.append('{');
            List<Map.Entry<String, JsonNode>> sorted = new ArrayList<>(node.properties());
            sorted.sort(Map.Entry.comparingByKey());
            boolean first = true;
            for (Map.Entry<String, JsonNode> property : sorted) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(JSON.writeValueAsString(property.getKey())).append(':');
                write(property.getValue(), out);
            }
            out.append('}');
        } else if (node.isArray()) {
            out.append('[');
            boolean first = true;
            for (JsonNode element : node) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                write(element, out);
            }
            out.append(']');
        } else if (node.isString()) {
            out.append(JSON.writeValueAsString(node.stringValue()));
        } else if (node.isNumber()) {
            BigDecimal number = node.decimalValue();
            out.append(number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString());
        } else if (node.isBoolean()) {
            out.append(node.booleanValue());
        } else {
            out.append("null");
        }
    }

    private static void part(MessageDigest sha256, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        sha256.update((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
        sha256.update(bytes);
        sha256.update((byte) '\n');
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            // Every Java platform ships SHA-256; this is not a condition a caller can reach.
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
