package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * The composite keys JPA compares rows by: equal only when every part is. If two keys for the same
 * ticker and day were unequal, a refresh would insert a second price for that day instead of
 * replacing the first, and the investment would be valued twice; a metal reading is likewise one
 * metal at one moment.
 */
class PriceKeysTest {

    private static final LocalDate DAY = LocalDate.of(2026, 8, 20);

    private static final Instant TAKEN = Instant.parse("2026-08-20T09:12:00Z");

    @Test
    void one_security_price_per_symbol_per_day() {
        SecurityPrice.Key vti = new SecurityPrice.Key("VTI", DAY);

        assertThat(vti)
                .isEqualTo(vti)
                .isEqualTo(new SecurityPrice.Key("VTI", DAY))
                .hasSameHashCodeAs(new SecurityPrice.Key("VTI", DAY))
                .isNotEqualTo(new SecurityPrice.Key("VXUS", DAY))
                .isNotEqualTo(new SecurityPrice.Key("VTI", DAY.plusDays(1)))
                .isNotEqualTo("VTI")
                .isNotEqualTo(null);
        assertThat(vti.symbol()).isEqualTo("VTI");
        assertThat(vti.day()).isEqualTo(DAY);
    }

    @Test
    void one_metal_reading_per_metal_per_moment() {
        MetalPriceReading.Key gold = new MetalPriceReading.Key(Metal.GOLD, TAKEN);

        assertThat(gold)
                .isEqualTo(gold)
                .isEqualTo(new MetalPriceReading.Key(Metal.GOLD, TAKEN))
                .hasSameHashCodeAs(new MetalPriceReading.Key(Metal.GOLD, TAKEN))
                .isNotEqualTo(new MetalPriceReading.Key(Metal.SILVER, TAKEN))
                .isNotEqualTo(new MetalPriceReading.Key(Metal.GOLD, TAKEN.plusSeconds(1)))
                .isNotEqualTo(Metal.GOLD)
                .isNotEqualTo(null);
        assertThat(gold.metal()).isEqualTo(Metal.GOLD);
        assertThat(gold.takenAt()).isEqualTo(TAKEN);
    }
}
