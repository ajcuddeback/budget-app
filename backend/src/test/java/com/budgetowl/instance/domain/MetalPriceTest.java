package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class MetalPriceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 8, 20);

    private static final Instant TAKEN = Instant.parse("2026-08-20T09:12:00Z");

    @Test
    void a_price_is_kept_to_four_places_in_dollars_and_a_later_one_replaces_it() {
        MetalPrice row = MetalPrice.of(Metal.GOLD, DAY, new BigDecimal("2341.1"), TAKEN, TAKEN);

        assertThat(row.price()).isEqualTo(new BigDecimal("2341.1000"));
        assertThat(row.currency()).isEqualTo("USD");
        assertThat(row.metal()).isEqualTo(Metal.GOLD);
        assertThat(row.day()).isEqualTo(DAY);

        Instant later = TAKEN.plusSeconds(3600);
        row.replaceWith(new BigDecimal("2350.123456"), later, later);
        assertThat(row.price()).isEqualTo(new BigDecimal("2350.1235"));
        assertThat(row.takenAt()).isEqualTo(later);
        assertThat(row.fetchedAt()).isEqualTo(later);
        assertThat(row.toString()).contains("GOLD").doesNotContain("2350");
    }

    @Test
    void one_key_per_metal_per_day() {
        MetalPrice.Key gold = new MetalPrice.Key(Metal.GOLD, DAY);

        assertThat(gold)
                .isEqualTo(gold)
                .isEqualTo(new MetalPrice.Key(Metal.GOLD, DAY))
                .hasSameHashCodeAs(new MetalPrice.Key(Metal.GOLD, DAY))
                .isNotEqualTo(new MetalPrice.Key(Metal.SILVER, DAY))
                .isNotEqualTo(new MetalPrice.Key(Metal.GOLD, DAY.plusDays(1)))
                .isNotEqualTo("GOLD");
    }
}
