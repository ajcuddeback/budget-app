package com.budgetowl.common;

import java.math.BigDecimal;
import java.util.Map;

/**
 * An APR as the caller sent it: a percentage, at least 0 and under 1000, with at most three decimal
 * places. One parser for a debt's rate and a card's, so the two cannot accept different figures.
 */
public final class RateText {

    private static final BigDecimal CEILING = new BigDecimal("1000");

    private RateText() {}

    /**
     * @throws InvalidRequestException {@code validation-failed} naming {@code field}. The rejected
     *     text is never echoed back: an APR is a statement about somebody's credit rating
     */
    public static BigDecimal parse(String text, String field) {
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(text.strip());
        } catch (NumberFormatException malformed) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unparseable rate", Map.of("field", field));
        }
        if (parsed.scale() > 3) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a rate has at most three decimal places",
                    Map.of("field", field));
        }
        if (parsed.signum() < 0 || parsed.compareTo(CEILING) >= 0) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a rate is at least 0% and under 1000%",
                    Map.of("field", field));
        }
        return parsed;
    }
}
