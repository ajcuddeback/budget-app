package com.budgetowl.common;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * docs/memory/gotchas.md, "AmountText.parse is not a safe backstop for text nobody validated": its
 * Javadoc calls it the backstop for an amount with no DTO {@code @Pattern}, and it hands the text
 * to {@code new BigDecimal(String)}, which reads exponents and non-ASCII digits.
 */
class AmountTextExponentTest {

    private static final Currency USD = Currency.getInstance("USD");

    @ParameterizedTest
    @ValueSource(strings = {"1E3", "1e2", "12.5E-1"})
    void refusesAnAmountWrittenWithAnExponent(String text) {
        assertThatThrownBy(() -> AmountText.parse(text, USD, AmountText.Sign.SIGNED, "amount"))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void refusesAnAmountWrittenInNonAsciiDigits() {
        // U+0661 U+0662 U+0663, Arabic-Indic one, two, three.
        String text = new String(new int[] {0x0661, 0x0662, 0x0663}, 0, 3);

        assertThatThrownBy(() -> AmountText.parse(text, USD, AmountText.Sign.SIGNED, "amount"))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @Timeout(5) // the gotcha measured 4.4 s of CPU for this one string
    void refusesAHugeExponentQuicklyRatherThanSpendingSecondsOnIt() {
        assertThatThrownBy(
                        () ->
                                AmountText.parse(
                                        "1E+10000000", USD, AmountText.Sign.SIGNED, "amount"))
                .isInstanceOf(InvalidRequestException.class);
    }
}
