package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.instance.domain.IndexQuarter;
import java.math.BigDecimal;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** How a downloaded series is judged before it replaces the stored one (ADR-0072). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HousePriceIndexServiceTest {

    private static TreeMap<IndexQuarter, BigDecimal> series(Object... pairs) {
        TreeMap<IndexQuarter, BigDecimal> points = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            String[] quarter = ((String) pairs[i]).split("-Q");
            points.put(
                    new IndexQuarter(Integer.parseInt(quarter[0]), Integer.parseInt(quarter[1])),
                    new BigDecimal((String) pairs[i + 1]));
        }
        return points;
    }

    @Test
    void a_steady_series_with_nothing_stored_is_kept() {
        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q1", "418.95", "2026-Q2", "428.30"), series()))
                .isTrue();
    }

    @Test
    void a_quarter_that_jumps_past_half_again_from_the_one_before_is_refused() {
        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q1", "400.00", "2026-Q2", "600.01"), series()))
                .isFalse();
        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q1", "400.00", "2026-Q2", "266.66"), series()))
                .isFalse();
    }

    @Test
    void quarters_ten_years_apart_may_have_moved_far() {
        assertThat(
                        HousePriceIndexService.plausible(
                                series("2015-Q1", "220.45", "2025-Q1", "405.10"), series()))
                .isTrue();
    }

    @Test
    void a_stored_quarter_revised_past_a_quarter_either_way_is_refused() {
        TreeMap<IndexQuarter, BigDecimal> stored = series("2026-Q2", "428.30");

        assertThat(HousePriceIndexService.plausible(series("2026-Q2", "430.00"), stored)).isTrue();
        assertThat(HousePriceIndexService.plausible(series("2026-Q2", "535.38"), stored)).isFalse();
        assertThat(HousePriceIndexService.plausible(series("2026-Q2", "342.63"), stored)).isFalse();
    }

    @Test
    void a_quarter_after_the_stored_ones_is_judged_only_against_the_one_before_it() {
        TreeMap<IndexQuarter, BigDecimal> stored = series("2026-Q2", "428.30");

        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q2", "428.30", "2026-Q3", "431.17"), stored))
                .isTrue();
    }

    @Test
    void a_series_that_drops_a_quarter_already_stored_is_refused() {
        TreeMap<IndexQuarter, BigDecimal> stored =
                series("2015-Q1", "220.45", "2026-Q2", "428.30", "2026-Q3", "431.17");

        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q2", "428.30", "2026-Q3", "431.17"), stored))
                .isFalse();
    }

    @Test
    void across_a_gap_each_missing_quarter_allows_one_more_step() {
        // Two quarters apart: at most ×1.5², 2.25.
        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q1", "100.00", "2026-Q3", "225.00"), series()))
                .isTrue();
        assertThat(
                        HousePriceIndexService.plausible(
                                series("2026-Q1", "100.00", "2026-Q3", "225.01"), series()))
                .isFalse();
    }
}
