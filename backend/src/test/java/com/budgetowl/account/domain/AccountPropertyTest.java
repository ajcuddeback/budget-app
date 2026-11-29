package com.budgetowl.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import com.budgetowl.domain.Samples;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The rules whose interesting inputs are unbounded (ADR-0024), over the edge cases written out and
 * a seeded sample of everything else.
 *
 * <p>The example tests in {@link AccountTest} prove the cases somebody thought of — three digits,
 * five digits, Arabic-Indic digits, a leading plus. These prove the invariant, which is the thing
 * ADR-0028 actually relies on: <em>nothing</em> but four ASCII digits is accepted, so the column
 * cannot grow into a full account number by any input at all.
 */
class AccountPropertyTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final long SEED = 20261129L;
    private static final int SAMPLES = 1000;

    /** The full width of {@code NUMERIC(19,4)}: 15 digits before the point, four after. */
    private static final String MIN = "-999999999999999.9999";

    private static final String MAX = "999999999999999.9999";

    /** The highest character the sampled text draws from: past every Latin script, into Arabic. */
    private static final int TOP_CHAR = 0x0660;

    static Stream<String> nearMissesForLastFour() {
        return Stream.of(
                "",
                "1",
                "123",
                "12345",
                "123456",
                "123a",
                "12 4",
                " 1234",
                "1234 ",
                "1234\n",
                "\n1234",
                "\u00001234",
                "+123",
                "-123",
                "12.3",
                "١٢٣٤",
                "１２３４");
    }

    static Stream<String> names() {
        String longest = "x".repeat(Account.NAME_MAX_LENGTH);
        return Stream.of(
                "",
                " ",
                "\t\n",
                "a",
                " a ",
                " a ",
                " a",
                longest,
                longest + "x",
                " " + longest + " ",
                "\t" + longest + "x");
    }

    static Stream<Arguments> balancePairs() {
        return Stream.of(
                Arguments.of("0.0000", "0.0001"),
                Arguments.of("0.0001", "0.0000"),
                Arguments.of("-0.0001", "0.0001"),
                Arguments.of(MAX, MIN),
                Arguments.of(MIN, MAX),
                Arguments.of("0.0050", "0.0049"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0000", "0.0001", "-0.0001", "0.0050", "1234.5678", MAX, MIN})
    void anOpeningBalanceIsNeverRoundedOrDrifted(String amount) {
        assertStoredExactly(new BigDecimal(amount), "edge case");
    }

    @Test
    void noSampledOpeningBalanceIsEverRoundedOrDrifted() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal amount = Samples.decimal(random, MIN, MAX, Money.SCALE);

            assertStoredExactly(amount, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest
    @MethodSource("balancePairs")
    void correctingAnOpeningBalanceReplacesItExactly(String first, String second) {
        assertCorrectedExactly(new BigDecimal(first), new BigDecimal(second), "edge case");
    }

    @Test
    void correctingToAnySampledOpeningBalanceReplacesItExactly() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal first = Samples.decimal(random, MIN, MAX, Money.SCALE);
            BigDecimal second = Samples.decimal(random, MIN, MAX, Money.SCALE);

            assertCorrectedExactly(first, second, "seed " + SEED + ", sample " + sample);
        }
    }

    @Test
    void everyFourDigitCombinationIsAcceptable() {
        // All ten thousand of them: few enough to check every one rather than a sample.
        for (int number = 0; number <= 9999; number++) {
            String digits = "%04d".formatted(number);
            Account account = account();

            account.identifyBy(digits);

            assertThat(account.lastFour()).as("last four %s", digits).contains(digits);
        }
    }

    @ParameterizedTest
    @MethodSource("nearMissesForLastFour")
    void nothingElseIsAcceptableAsLastFour(String candidate) {
        // The invariant ADR-0028 rests on. A five-digit string, a four-character string with one
        // non-digit, a Unicode digit, a newline — the field cannot hold any of them, so it cannot
        // hold a full account number however it is written to.
        assertRefusedAsLastFour(candidate, "edge case");
    }

    @Test
    void noSampledTextButFourAsciiDigitsIsAcceptableAsLastFour() {
        Random random = new Random(SEED);
        int checked = 0;
        while (checked < SAMPLES) {
            String candidate = nearlyDigits(random, random.nextInt(0, 7));
            if (candidate.matches("[0-9]{4}")) {
                continue;
            }

            assertRefusedAsLastFour(candidate, "seed " + SEED + ", sample " + checked);
            checked++;
        }
    }

    @ParameterizedTest
    @MethodSource("names")
    void aNameIsAcceptedExactlyWhenItsTrimmedFormFitsAndIsStoredTrimmed(String candidate) {
        assertNameRule(candidate, "edge case");
    }

    @Test
    void everySampledNameIsAcceptedExactlyWhenItsTrimmedFormFitsAndIsStoredTrimmed() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            String candidate = text(random, random.nextInt(0, 91));

            assertNameRule(candidate, "seed " + SEED + ", sample " + sample);
        }
    }

    private static void assertStoredExactly(BigDecimal amount, String context) {
        Account account =
                Account.of(household(), "Current", AccountType.CHECKING, Money.of(amount, GBP));

        BigDecimal stored = account.openingBalance().amount();

        assertThat(stored)
                .as("%s: %s was created or destroyed by storing it", context, amount)
                .isEqualByComparingTo(amount);
    }

    private static void assertCorrectedExactly(
            BigDecimal first, BigDecimal second, String context) {
        Account account =
                Account.of(household(), "Current", AccountType.CHECKING, Money.of(first, GBP));

        account.correctOpeningBalance(Money.of(second, GBP));

        assertThat(account.openingBalance().amount())
                .as("%s: %s corrected to %s", context, first, second)
                .isEqualByComparingTo(second);
    }

    private static void assertRefusedAsLastFour(String candidate, String context) {
        Account account = account();

        assertThatThrownBy(() -> account.identifyBy(candidate))
                .as("%s: %s", context, escaped(candidate))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(account.lastFour()).as("%s: %s", context, escaped(candidate)).isEmpty();
    }

    private static void assertNameRule(String candidate, String context) {
        Account account = account();
        String trimmed = candidate.strip();

        if (trimmed.isEmpty() || trimmed.length() > Account.NAME_MAX_LENGTH) {
            assertThatThrownBy(() -> account.rename(candidate))
                    .as("%s: %s", context, escaped(candidate))
                    .isInstanceOf(IllegalArgumentException.class);
        } else {
            assertThatCode(() -> account.rename(candidate))
                    .as("%s: %s", context, escaped(candidate))
                    .doesNotThrowAnyException();
            assertThat(account.name()).as("%s: %s", context, escaped(candidate)).isEqualTo(trimmed);
        }
    }

    /** Text half of whose characters are ASCII digits, so it lands near four digits often. */
    private static String nearlyDigits(Random random, int length) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            text.append(
                    random.nextBoolean()
                            ? (char) ('0' + random.nextInt(10))
                            : (char) random.nextInt(0, TOP_CHAR + 1));
        }
        return text.toString();
    }

    /** Any characters up to {@link #TOP_CHAR}, one in four of them whitespace. */
    private static String text(Random random, int length) {
        String whitespace = " \t\n\r\u000B\u000C\u001C\u0085 ";
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            text.append(
                    random.nextInt(4) == 0
                            ? whitespace.charAt(random.nextInt(whitespace.length()))
                            : (char) random.nextInt(0, TOP_CHAR + 1));
        }
        return text.toString();
    }

    /** Control characters printed as code points, so a failure message shows what was tried. */
    private static String escaped(String candidate) {
        StringBuilder shown = new StringBuilder("\"");
        candidate
                .chars()
                .forEach(
                        c ->
                                shown.append(
                                        c < 0x20 || c > 0x7E
                                                ? "\\u%04X".formatted(c)
                                                : String.valueOf((char) c)));
        return shown.append('"').toString();
    }

    private static Household household() {
        return Ids.withId(Household.named("Home", GBP));
    }

    private static Account account() {
        return Account.of(household(), "Current", AccountType.CHECKING, Money.zero(GBP));
    }
}
