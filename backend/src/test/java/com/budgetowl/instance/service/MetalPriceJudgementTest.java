package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Which prices are kept: {@code MetalPriceService.judge} (ADR-0050). */
class MetalPriceJudgementTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    private static Optional<MetalPrice> last(String price, Duration ago) {
        Instant at = NOW.minus(ago);
        return Optional.of(
                MetalPrice.of(
                        Metal.GOLD, LocalDate.of(2026, 11, 29), new BigDecimal(price), at, at));
    }

    @ParameterizedTest
    @CsvSource({
        "0, not-positive",
        "-1, not-positive",
        "0.00001, not-positive",
        "1000000, too-large",
        "999999.99999, too-large",
        "1.123456789, too-precise",
        // Huge exponents are refused by comparison, before setScale could expand them.
        "1E+600000000, too-large",
        "-1E+600000000, not-positive",
        "1E-600000000, too-precise"
    })
    @Timeout(5)
    void a_price_outside_the_range_is_refused(String price, String reason) {
        assertThat(MetalPriceService.judge(new BigDecimal(price), Optional.empty(), NOW))
                .contains(reason);
    }

    @ParameterizedTest
    @CsvSource({"4682.21", "1170.54"})
    void a_move_of_more_than_double_or_half_in_a_week_is_refused(String price) {
        assertThat(
                        MetalPriceService.judge(
                                new BigDecimal(price), last("2341.10", Duration.ofHours(4)), NOW))
                .contains("implausible-move");
    }

    @ParameterizedTest
    @CsvSource({"4682.20", "1170.55", "2350.00"})
    void a_move_within_the_band_is_kept(String price) {
        assertThat(
                        MetalPriceService.judge(
                                new BigDecimal(price), last("2341.10", Duration.ofHours(4)), NOW))
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"9000.00"})
    void a_price_older_than_a_week_is_no_reference(String price) {
        assertThat(
                        MetalPriceService.judge(
                                new BigDecimal(price), last("2341.10", Duration.ofDays(8)), NOW))
                .isEmpty();
    }
}
