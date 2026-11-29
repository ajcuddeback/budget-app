package com.budgetowl.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.domain.Samples;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The invariants money rests on (ADR-0024), over the edge cases written out and a seeded sample of
 * everything else. Example tests prove the cases we thought of; these prove the invariant.
 */
class MoneyPropertyTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final long SEED = 20261129L;
    private static final int SAMPLES = 1000;

    /** Everything {@code NUMERIC(19,4)} can hold. */
    private static final String MIN = "-999999999999999.9999";

    private static final String MAX = "999999999999999.9999";

    static Stream<Arguments> splits() {
        return Stream.of(
                Arguments.of("10.0000", 3),
                Arguments.of("-10.0000", 3),
                Arguments.of("0.0000", 1),
                Arguments.of("0.0000", 7),
                Arguments.of("0.0001", 1),
                Arguments.of("0.0001", 2),
                Arguments.of("0.0001", 50),
                Arguments.of("-0.0001", 3),
                Arguments.of("0.0002", 3),
                Arguments.of("0.0049", 50),
                Arguments.of("0.0050", 3),
                Arguments.of("1.0000", 3),
                Arguments.of("2.0000", 3),
                Arguments.of("-2.0000", 3),
                Arguments.of("100.0000", 1),
                Arguments.of("1000000.0000", 50),
                Arguments.of("-1000000.0000", 49),
                Arguments.of(MAX, 7),
                Arguments.of(MIN, 50));
    }

    static Stream<Arguments> pairs() {
        return Stream.of(
                Arguments.of("0.0000", "0.0000"),
                Arguments.of("0.0001", "-0.0001"),
                Arguments.of("0.0050", "0.0050"),
                Arguments.of("-0.0050", "0.0049"),
                Arguments.of("1000000.0000", "-1000000.0000"),
                Arguments.of(MAX, "0.0001"),
                Arguments.of(MIN, "-0.0001"),
                Arguments.of(MAX, MAX),
                Arguments.of(MIN, MAX));
    }

    @ParameterizedTest
    @MethodSource("splits")
    void aSplitAlwaysReconcilesExactly(String amount, int parts) {
        assertSplitReconciles(new BigDecimal(amount), parts, "edge case");
    }

    @Test
    void aSplitOfEverySampledAmountReconcilesExactly() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal amount = Samples.decimal(random, MIN, MAX, Money.SCALE);
            int parts = random.nextInt(1, 51);

            assertSplitReconciles(amount, parts, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest
    @MethodSource("splits")
    void sharesNeverDifferByMoreThanOneMinorUnit(String amount, int parts) {
        assertSplitIsFair(new BigDecimal(amount), parts, "edge case");
    }

    @Test
    void sharesOfEverySampledSplitNeverDifferByMoreThanOneMinorUnit() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal amount = Samples.decimal(random, MIN, MAX, Money.SCALE);
            int parts = random.nextInt(1, 51);

            assertSplitIsFair(amount, parts, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest
    @MethodSource("pairs")
    void additionIsCommutative(String left, String right) {
        assertCommutes(new BigDecimal(left), new BigDecimal(right), "edge case");
    }

    @Test
    void additionIsCommutativeForEverySampledPair() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal left = Samples.decimal(random, MIN, MAX, Money.SCALE);
            BigDecimal right = Samples.decimal(random, MIN, MAX, Money.SCALE);

            assertCommutes(left, right, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest
    @MethodSource("pairs")
    void subtractingIsAddingTheNegation(String left, String right) {
        assertSubtractionIsNegatedAddition(
                new BigDecimal(left), new BigDecimal(right), "edge case");
    }

    @Test
    void subtractingIsAddingTheNegationForEverySampledPair() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal left = Samples.decimal(random, MIN, MAX, Money.SCALE);
            BigDecimal right = Samples.decimal(random, MIN, MAX, Money.SCALE);

            assertSubtractionIsNegatedAddition(left, right, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0",
                "0.0000",
                "0.0001",
                "-0.0001",
                "0.00005",
                "0.00015",
                "-0.00005",
                "10.005",
                "1000000.0000",
                MAX,
                MIN
            })
    void aRoundTripThroughTheStorageScaleChangesNothing(String amount) {
        assertRoundTripIsStable(new BigDecimal(amount), "edge case");
    }

    @Test
    void aRoundTripThroughTheStorageScaleChangesNothingForEverySampledAmount() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal amount = Samples.decimal(random, MIN, MAX, Money.SCALE);

            assertRoundTripIsStable(amount, "seed " + SEED + ", sample " + sample);
        }
    }

    private static void assertSplitReconciles(BigDecimal amount, int parts, String context) {
        Money original = Money.of(amount, GBP);

        List<Money> shares = original.split(parts);
        Money total = shares.stream().reduce(Money.zero(GBP), Money::plus);

        assertThat(total)
                .as("%s: %s split %d ways created or destroyed value", context, amount, parts)
                .isEqualTo(original);
        assertThat(shares).as("%s: %s split %d ways", context, amount, parts).hasSize(parts);
    }

    private static void assertSplitIsFair(BigDecimal amount, int parts, String context) {
        List<Money> shares = Money.of(amount, GBP).split(parts);

        BigDecimal max =
                shares.stream().map(Money::amount).max(BigDecimal::compareTo).orElseThrow();
        BigDecimal min =
                shares.stream().map(Money::amount).min(BigDecimal::compareTo).orElseThrow();

        assertThat(max.subtract(min))
                .as("%s: %s split %d ways should be fair, not merely exact", context, amount, parts)
                .isLessThanOrEqualTo(BigDecimal.ONE.movePointLeft(Money.SCALE));
    }

    private static void assertCommutes(BigDecimal left, BigDecimal right, String context) {
        Money a = Money.of(left, GBP);
        Money b = Money.of(right, GBP);

        Money sum = a.plus(b);

        assertThat(sum).as("%s: %s + %s", context, left, right).isEqualTo(b.plus(a));
    }

    private static void assertSubtractionIsNegatedAddition(
            BigDecimal left, BigDecimal right, String context) {
        Money a = Money.of(left, GBP);
        Money b = Money.of(right, GBP);

        Money difference = a.minus(b);

        assertThat(difference)
                .as("%s: %s - %s", context, left, right)
                .isEqualTo(a.plus(b.negated()));
    }

    private static void assertRoundTripIsStable(BigDecimal amount, String context) {
        Money money = Money.of(amount, GBP);

        Money again = Money.of(money.amount(), GBP);

        assertThat(again).as("%s: %s", context, amount).isEqualTo(money);
        assertThat(money.amount().scale()).as("%s: %s", context, amount).isEqualTo(Money.SCALE);
    }
}
