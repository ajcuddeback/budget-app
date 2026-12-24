package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * The key Hibernate uses to tell one stored metal reading from another: a reading is the price of
 * one metal at one moment, so the same metal at the same instant is the same row.
 */
class MetalPriceReadingKeyTest {

    private static final Instant TAKEN = Instant.parse("2026-08-20T09:12:00Z");

    @Test
    void one_key_per_metal_per_moment() {
        MetalPriceReading.Key gold = new MetalPriceReading.Key(Metal.GOLD, TAKEN);

        assertThat(gold)
                .isEqualTo(gold)
                .isEqualTo(new MetalPriceReading.Key(Metal.GOLD, TAKEN))
                .hasSameHashCodeAs(new MetalPriceReading.Key(Metal.GOLD, TAKEN))
                .isNotEqualTo(new MetalPriceReading.Key(Metal.SILVER, TAKEN))
                .isNotEqualTo(new MetalPriceReading.Key(Metal.GOLD, TAKEN.plusSeconds(1)))
                .isNotEqualTo("GOLD");
        assertThat(gold.metal()).isEqualTo(Metal.GOLD);
        assertThat(gold.takenAt()).isEqualTo(TAKEN);
    }
}
