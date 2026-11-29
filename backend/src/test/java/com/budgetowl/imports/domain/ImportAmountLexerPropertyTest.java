package com.budgetowl.imports.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.domain.Samples;
import com.budgetowl.imports.domain.ImportAmountLexer.Direction;
import com.budgetowl.imports.domain.ImportAmountLexer.Lexed;
import com.budgetowl.imports.domain.ImportAmountLexer.Style;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * For every amount {@code NUMERIC(19,4)} can hold, written in every style a bank writes, the lexer
 * reads back exactly that amount (docs/features/file-import.md, testing notes). The edge amounts
 * are tried in every style; a seeded sample covers the rest.
 *
 * <p>The writer here builds the text by hand from {@code toPlainString} — never through {@code
 * NumberFormat}, which would put a {@code double} into the very test that guards against one.
 */
class ImportAmountLexerPropertyTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final long SEED = 20261129L;
    private static final int SAMPLES = 2000;

    private static final char[] DECIMALS = {'.', ','};

    /** No grouping, or one of the separators banks use: comma, point, spaces, apostrophe. */
    private static final Character[] GROUPINGS = {null, ',', '.', ' ', ' ', ' ', '\''};

    /** A leading minus, a trailing minus, parentheses, and the Unicode minus sign. */
    private static final int SIGN_STYLES = 4;

    /** A decimal separator and a grouping separator that differs from it, or none. */
    record Written(char decimal, Character grouping, int signStyle) {}

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0.0000",
                "0.0001",
                "-0.0001",
                "0.0050",
                "-0.0050",
                "0.5000",
                "100.0000",
                "999.9900",
                "-1000.0000",
                "1234567.8900",
                "999999999999999.9999",
                "-999999999999999.9999"
            })
    void everyAmountInEveryStyleLexesBackExactly(String amount) {
        for (Written style : everyStyle()) {
            assertLexesBack(new BigDecimal(amount), style, "edge case");
        }
    }

    @Test
    void everySampledAmountInASampledStyleLexesBackExactly() {
        Random random = new Random(SEED);
        List<Written> styles = everyStyle();
        for (int sample = 0; sample < SAMPLES; sample++) {
            BigDecimal amount =
                    Samples.decimal(random, "-999999999999999.9999", "999999999999999.9999", 4);
            Written style = styles.get(random.nextInt(styles.size()));

            assertLexesBack(amount, style, "seed " + SEED + ", sample " + sample);
        }
    }

    private static void assertLexesBack(BigDecimal amount, Written style, String context) {
        String text = write(amount, style);

        Lexed lexed =
                ImportAmountLexer.lex(
                        text, Style.of(style.decimal(), style.grouping()), GBP, Direction.NONE);

        assertThat(lexed)
                .as("%s: %s written as '%s' in %s", context, amount, text, style)
                .isInstanceOf(Lexed.Amount.class);
        assertThat(((Lexed.Amount) lexed).value())
                .as("%s: %s written as '%s' in %s", context, amount, text, style)
                .isEqualByComparingTo(amount);
    }

    private static List<Written> everyStyle() {
        List<Written> styles = new ArrayList<>();
        for (char decimal : DECIMALS) {
            for (Character grouping : GROUPINGS) {
                if (grouping != null && grouping == decimal) {
                    continue;
                }
                for (int sign = 0; sign < SIGN_STYLES; sign++) {
                    styles.add(new Written(decimal, grouping, sign));
                }
            }
        }
        return styles;
    }

    /** 1234567.8900 as {@code -1.234.567,89}, {@code (1 234 567.89)}, {@code 1'234'567.89-} … */
    static String write(BigDecimal amount, Written style) {
        String plain = amount.abs().stripTrailingZeros().toPlainString();
        int point = plain.indexOf('.');
        String integer = point < 0 ? plain : plain.substring(0, point);
        String fraction = point < 0 ? "" : plain.substring(point + 1);

        StringBuilder grouped = new StringBuilder();
        for (int index = 0; index < integer.length(); index++) {
            int fromEnd = integer.length() - index;
            grouped.append(integer.charAt(index));
            if (style.grouping() != null && fromEnd > 1 && (fromEnd - 1) % 3 == 0) {
                grouped.append(style.grouping());
            }
        }
        String body = grouped + (fraction.isEmpty() ? "" : style.decimal() + fraction);
        if (amount.signum() >= 0) {
            return body;
        }
        return switch (style.signStyle()) {
            case 0 -> "-" + body;
            case 1 -> body + "-";
            case 2 -> "(" + body + ")";
            default -> "−" + body;
        };
    }
}
