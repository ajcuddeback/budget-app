package com.budgetowl.common;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

/** Whether one figure is within a factor of another, either way: the plausibility checks' test. */
public final class Ratio {

    private Ratio() {}

    /**
     * {@code value} is within a factor of {@code limit} of {@code reference}, up or down. A zero
     * reference allows only zero.
     *
     * @param limit at least one
     */
    public static boolean within(BigDecimal value, BigDecimal reference, BigDecimal limit) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(reference, "reference");
        if (limit.compareTo(BigDecimal.ONE) < 0) {
            throw new IllegalArgumentException("a limit is at least one");
        }
        if (reference.signum() == 0) {
            return value.signum() == 0;
        }
        BigDecimal ratio = value.divide(reference, MathContext.DECIMAL64);
        return ratio.compareTo(limit) <= 0
                && ratio.compareTo(BigDecimal.ONE.divide(limit, MathContext.DECIMAL64)) >= 0;
    }
}
