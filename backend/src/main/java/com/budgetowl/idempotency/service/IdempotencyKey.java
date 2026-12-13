package com.budgetowl.idempotency.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A validated {@code Idempotency-Key} header value (ADR-0063): 8 to 128 characters, each one of
 * {@code A-Za-z0-9_-}.
 *
 * <p>The alphabet is narrow on purpose. The value is stored, compared and put in a unique index,
 * and a caller-chosen string with no shape is how a log line or a query gets surprised. A phone
 * generates a UUID per user action, which fits.
 *
 * <p>The value is never echoed in a refusal: it is caller-supplied text and nothing about it
 * belongs in a log line.
 */
public record IdempotencyKey(String value) {

    public static final String HEADER = "Idempotency-Key";

    static final int MINIMUM_LENGTH = 8;
    static final int MAXIMUM_LENGTH = 128;

    private static final Pattern SHAPE = Pattern.compile("[A-Za-z0-9_-]{8,128}");

    public IdempotencyKey {
        if (value == null || !SHAPE.matcher(value).matches()) {
            throw invalid("the key is not 8 to 128 characters of A-Z a-z 0-9 _ -");
        }
    }

    /**
     * The key of a request, from every value its header was sent with.
     *
     * @param headerValues empty when the header is absent
     * @return empty when no header was sent — behaviour is then exactly as it was without this
     *     feature
     * @throws InvalidRequestException when the header was sent more than once or is malformed. Two
     *     values are refused rather than one chosen: which one the client meant is a guess, and a
     *     wrong guess is a duplicate payment.
     */
    public static java.util.Optional<IdempotencyKey> fromHeader(List<String> headerValues) {
        if (headerValues.isEmpty()) {
            return java.util.Optional.empty();
        }
        if (headerValues.size() > 1) {
            throw invalid("the header was sent more than once");
        }
        return java.util.Optional.of(new IdempotencyKey(headerValues.getFirst()));
    }

    private static InvalidRequestException invalid(String detail) {
        return new InvalidRequestException(
                ErrorCode.IDEMPOTENCY_KEY_INVALID, detail, Map.of("header", HEADER));
    }

    /** The value is a caller's string; a log line or a stack trace names the record, not it. */
    @Override
    public String toString() {
        return "IdempotencyKey[length=" + value.length() + "]";
    }
}
