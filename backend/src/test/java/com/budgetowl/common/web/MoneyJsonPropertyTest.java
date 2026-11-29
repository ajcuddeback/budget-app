package com.budgetowl.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The wire format loses nothing, over the edge cases written out and a seeded sample of everything
 * else {@code NUMERIC(19,4)} can hold.
 *
 * <p>{@code AccountPropertyTest} proves the same of the entity and the column. This proves it of
 * the serializer, which is the other end of the round trip the feature doc asks for: "string in,
 * string out, no float anywhere".
 */
class MoneyJsonPropertyTest {

    private static final long SEED = 20261129L;
    private static final int SAMPLES = 1000;

    private final ObjectMapper json = JsonMapper.builder().addModule(new MoneyJsonModule()).build();

    record Holder(BigDecimal amount) {}

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0",
                "-0",
                "0.0000",
                "-0.0000",
                "0.0001",
                "-0.0001",
                "0.005",
                "0.0050",
                "1.10",
                "00012.3400",
                "100000000000000",
                "999999999999999.9999",
                "-999999999999999.9999"
            })
    void readingThenWritingAnAmountChangesNoDigitAndNoScale(String text) {
        assertRoundTrips(text, "edge case");
    }

    @Test
    void readingThenWritingEverySampledAmountChangesNoDigitAndNoScale() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            String text = amount(random);

            assertRoundTrips(text, "seed " + SEED + ", sample " + sample);
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"0", "-0.0001", "0.0001", "999999999999999.9999", "-999999999999999.9999"})
    void everyAmountIsQuotedOnTheWayOut(String text) {
        assertQuoted(text, "edge case");
    }

    @Test
    void everySampledAmountIsQuotedOnTheWayOut() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < SAMPLES; sample++) {
            String text = amount(random);

            assertQuoted(text, "seed " + SEED + ", sample " + sample);
        }
    }

    private void assertRoundTrips(String text, String context) {
        BigDecimal original = new BigDecimal(text);

        Holder read = json.readValue("{\"amount\":\"" + text + "\"}", Holder.class);
        String written = json.writeValueAsString(read);

        assertThat(read.amount()).as("%s: %s", context, text).isEqualByComparingTo(original);
        assertThat(read.amount().scale()).as("%s: %s", context, text).isEqualTo(original.scale());
        assertThat(written)
                .as("%s: %s", context, text)
                .isEqualTo("{\"amount\":\"" + original.toPlainString() + "\"}");
    }

    private void assertQuoted(String text, String context) {
        String written = json.writeValueAsString(new Holder(new BigDecimal(text)));

        assertThat(written).as("%s: %s", context, text).matches("\\{\"amount\":\"-?[0-9.]+\"\\}");
    }

    /** An optional minus, 1 to 15 integer digits (leading zeros allowed), 0 to 4 decimals. */
    private static String amount(Random random) {
        StringBuilder text = new StringBuilder(random.nextBoolean() ? "-" : "");
        digits(random, text, random.nextInt(1, 16));
        int decimals = random.nextInt(0, 5);
        if (decimals > 0) {
            digits(random, text.append('.'), decimals);
        }
        return text.toString();
    }

    private static void digits(Random random, StringBuilder text, int count) {
        for (int digit = 0; digit < count; digit++) {
            text.append((char) ('0' + random.nextInt(10)));
        }
    }
}
