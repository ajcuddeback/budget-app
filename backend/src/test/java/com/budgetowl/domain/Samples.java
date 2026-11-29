package com.budgetowl.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Random;

/**
 * Inputs for an invariant that needs more breadth than its written-out edge cases.
 *
 * <p>Callers draw from a {@code new Random(seed)} with a fixed seed, so every run draws the same
 * cases and a failure reproduces exactly. Name the seed and the failing input in the assertion
 * message.
 */
public final class Samples {

    private Samples() {}

    /**
     * A decimal in {@code [min, max]} at {@code scale}. Half are uniform across the range; the
     * other half have a random number of digits and a random sign, so a pound is drawn as often as
     * a trillion and the small magnitudes, where rounding bites, are not starved.
     */
    public static BigDecimal decimal(Random random, String min, String max, int scale) {
        BigInteger low =
                new BigDecimal(min).setScale(scale, RoundingMode.UNNECESSARY).unscaledValue();
        BigInteger high =
                new BigDecimal(max).setScale(scale, RoundingMode.UNNECESSARY).unscaledValue();
        BigInteger span = high.subtract(low);
        while (true) {
            BigInteger candidate;
            if (random.nextBoolean()) {
                candidate = low.add(upTo(random, span));
            } else {
                int digits = 1 + random.nextInt(span.toString().length());
                BigInteger magnitude =
                        upTo(random, BigInteger.TEN.pow(digits).subtract(BigInteger.ONE));
                candidate = random.nextBoolean() ? magnitude : magnitude.negate();
            }
            if (candidate.compareTo(low) >= 0 && candidate.compareTo(high) <= 0) {
                return new BigDecimal(candidate, scale);
            }
        }
    }

    /** Uniform in {@code [0, inclusiveMax]}. */
    private static BigInteger upTo(Random random, BigInteger inclusiveMax) {
        BigInteger candidate;
        do {
            candidate = new BigInteger(inclusiveMax.bitLength(), random);
        } while (candidate.compareTo(inclusiveMax) > 0);
        return candidate;
    }
}
