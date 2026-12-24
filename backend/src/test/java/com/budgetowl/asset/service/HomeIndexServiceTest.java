package com.budgetowl.asset.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.service.HomeIndexService.Estimate;
import com.budgetowl.common.Money;
import com.budgetowl.common.Ratio;
import com.budgetowl.instance.domain.IndexQuarter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The estimate's rule (ADR-0072): pure, no database, no clock. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HomeIndexServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static TreeMap<IndexQuarter, BigDecimal> ohio() {
        TreeMap<IndexQuarter, BigDecimal> series = new TreeMap<>();
        series.put(new IndexQuarter(2015, 1), new BigDecimal("220.4500"));
        series.put(new IndexQuarter(2015, 2), new BigDecimal("224.1000"));
        series.put(new IndexQuarter(2026, 2), new BigDecimal("428.3000"));
        series.put(new IndexQuarter(2026, 3), new BigDecimal("431.1700"));
        return series;
    }

    private static Money usd(String amount) {
        return Money.of(amount, "USD");
    }

    @Test
    void each_quarter_after_the_anchors_is_the_anchor_times_the_change_dated_its_last_day() {
        List<Estimate> estimates =
                HomeIndexService.estimates(
                        usd("200000.00"), LocalDate.of(2015, 2, 14), ohio(), null, TODAY);

        assertThat(estimates)
                .extracting(Estimate::day)
                .containsExactly(
                        LocalDate.of(2015, 6, 30),
                        LocalDate.of(2026, 6, 30),
                        LocalDate.of(2026, 9, 30));
        // 200000 × 431.17 ÷ 220.45 = 391172.6014..., rounded once.
        assertThat(estimates.getLast().value()).isEqualTo(usd("391172.60"));
        assertThat(estimates.getFirst().value()).isEqualTo(usd("203311.41"));
    }

    @Test
    void rounding_is_half_even_on_the_exact_quotient_once() {
        TreeMap<IndexQuarter, BigDecimal> series = new TreeMap<>();
        series.put(new IndexQuarter(2025, 1), new BigDecimal("200.0000"));
        series.put(new IndexQuarter(2025, 2), new BigDecimal("201.0000"));

        // 0.10 × 201 ÷ 200 = 0.1005, which half-even takes to 0.10, not 0.11.
        List<Estimate> estimates =
                HomeIndexService.estimates(
                        usd("0.10"), LocalDate.of(2025, 1, 1), series, null, TODAY);

        assertThat(estimates.getFirst().value()).isEqualTo(usd("0.10"));
    }

    @Test
    void an_anchor_in_the_newest_quarter_has_no_estimate_yet() {
        assertThat(
                        HomeIndexService.estimates(
                                usd("410000.00"), LocalDate.of(2026, 8, 1), ohio(), null, TODAY))
                .isEmpty();
    }

    @Test
    void an_anchor_after_the_newest_quarter_has_no_estimate_yet() {
        assertThat(
                        HomeIndexService.estimates(
                                usd("410000.00"), LocalDate.of(2026, 11, 1), ohio(), null, TODAY))
                .isEmpty();
    }

    @Test
    void an_anchor_quarter_the_series_lacks_gives_nothing_rather_than_a_guess() {
        assertThat(
                        HomeIndexService.estimates(
                                usd("410000.00"), LocalDate.of(2020, 5, 1), ohio(), null, TODAY))
                .isEmpty();
    }

    @Test
    void nothing_is_estimated_on_or_after_the_day_it_was_sold() {
        List<Estimate> estimates =
                HomeIndexService.estimates(
                        usd("200000.00"),
                        LocalDate.of(2015, 2, 14),
                        ohio(),
                        LocalDate.of(2026, 9, 30),
                        TODAY);

        assertThat(estimates.getLast().day()).isEqualTo(LocalDate.of(2026, 6, 30));
    }

    @Test
    void a_currency_without_minor_units_is_rounded_to_whole_units() {
        List<Estimate> estimates =
                HomeIndexService.estimates(
                        Money.of("30000000", "JPY"), LocalDate.of(2015, 1, 5), ohio(), null, TODAY);

        // 30,000,000 × 431.17 ÷ 220.45 = 58,675,890.22..., to the yen.
        assertThat(estimates.getLast().value()).isEqualTo(Money.of("58675890", "JPY"));
    }

    @Test
    void the_sanity_bound_is_a_quarter_either_way() {
        BigDecimal before = new BigDecimal("400000.00");

        assertThat(
                        Ratio.within(
                                new BigDecimal("500000.00"),
                                before,
                                HomeIndexService.MAXIMUM_CHANGE))
                .isTrue();
        assertThat(
                        Ratio.within(
                                new BigDecimal("500000.01"),
                                before,
                                HomeIndexService.MAXIMUM_CHANGE))
                .isFalse();
        assertThat(
                        Ratio.within(
                                new BigDecimal("320000.00"),
                                before,
                                HomeIndexService.MAXIMUM_CHANGE))
                .isTrue();
        assertThat(
                        Ratio.within(
                                new BigDecimal("319999.99"),
                                before,
                                HomeIndexService.MAXIMUM_CHANGE))
                .isFalse();
    }
}
