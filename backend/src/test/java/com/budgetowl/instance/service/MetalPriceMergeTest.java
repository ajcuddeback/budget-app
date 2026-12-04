package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.domain.MetalPriceReading;
import com.budgetowl.instance.service.MetalPriceService.SpotReading;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** How the daily rows and the full-detail readings become one history (#80). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalPriceMergeTest {

    private static final Instant NINE = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant THREE_PM = Instant.parse("2026-12-01T15:00:00Z");

    private static MetalPrice daily(Metal metal, String day, String price, Instant takenAt) {
        return MetalPrice.of(metal, LocalDate.parse(day), new BigDecimal(price), takenAt, takenAt);
    }

    private static MetalPriceReading reading(Metal metal, Instant takenAt, String price) {
        return MetalPriceReading.of(metal, takenAt, new BigDecimal(price), takenAt);
    }

    @Test
    void a_daily_row_that_is_a_reading_is_counted_once() {
        List<SpotReading> merged =
                MetalPriceService.merge(
                        List.of(daily(Metal.GOLD, "2026-12-01", "2002", THREE_PM)),
                        List.of(
                                reading(Metal.GOLD, NINE, "2001"),
                                reading(Metal.GOLD, THREE_PM, "2002")));

        assertThat(merged).extracting(SpotReading::at).containsExactly(NINE, THREE_PM);
    }

    @Test
    void a_daily_row_with_no_reading_stands_alone_beside_the_readings_after_it() {
        // The price from before readings were kept, and the readings of the upgrade day.
        List<SpotReading> merged =
                MetalPriceService.merge(
                        List.of(
                                daily(Metal.GOLD, "2026-11-30", "1990", NINE.minusSeconds(86_400)),
                                daily(Metal.GOLD, "2026-12-01", "2002", THREE_PM)),
                        List.of(reading(Metal.GOLD, THREE_PM, "2002")));

        assertThat(merged)
                .extracting(r -> r.price().toPlainString())
                .containsExactly("1990.0000", "2002.0000");
    }

    @Test
    void metals_are_kept_apart_and_the_result_is_oldest_first() {
        List<SpotReading> merged =
                MetalPriceService.merge(
                        List.of(daily(Metal.SILVER, "2026-12-01", "28", NINE)),
                        List.of(reading(Metal.GOLD, THREE_PM, "2002")));

        assertThat(merged).extracting(SpotReading::metal).containsExactly(Metal.SILVER, Metal.GOLD);
    }

    @Test
    void without_readings_the_history_is_the_daily_rows() {
        List<SpotReading> merged =
                MetalPriceService.merge(
                        List.of(daily(Metal.GOLD, "2026-12-01", "2002", THREE_PM)), List.of());

        assertThat(merged).hasSize(1);
    }
}
