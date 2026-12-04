package com.budgetowl.asset.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.asset.domain.MetalMovements.Timeline;
import com.budgetowl.asset.service.MetalHistoryCalculator.Holding;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.service.MetalPriceService.SpotReading;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalHistoryCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final ZoneId UTC = ZoneOffset.UTC;

    private static SpotReading reading(String at, String price) {
        return new SpotReading(Metal.GOLD, Instant.parse(at), new BigDecimal(price));
    }

    private static Holding holding(MassUnit unit, String purity, Movement... movements) {
        return new Holding(unit, new BigDecimal(purity), new Timeline(List.of(movements)));
    }

    private static Movement bought(String date, String quantity) {
        return new Movement(LocalDate.parse(date), new BigDecimal(quantity));
    }

    private static Movement sold(String date, String quantity) {
        return new Movement(LocalDate.parse(date), new BigDecimal(quantity).negate());
    }

    // ------------------------------------------------------------------------------- resolution

    @Test
    void one_week_is_every_reading_while_live_prices_are_on() {
        assertThat(resolution(MetalHistoryRange.ONE_WEEK, true, 40, null))
                .isEqualTo(MetalHistoryResolution.READINGS);
    }

    @Test
    void one_month_is_every_reading_unless_that_is_denser_than_four_hourly() {
        assertThat(resolution(MetalHistoryRange.ONE_MONTH, true, 180, null))
                .isEqualTo(MetalHistoryResolution.READINGS);
        assertThat(resolution(MetalHistoryRange.ONE_MONTH, true, 181, null))
                .isEqualTo(MetalHistoryResolution.FOUR_HOURLY);
    }

    @Test
    void three_months_and_a_year_are_daily() {
        assertThat(resolution(MetalHistoryRange.THREE_MONTHS, true, 500, null))
                .isEqualTo(MetalHistoryResolution.DAILY);
        assertThat(resolution(MetalHistoryRange.ONE_YEAR, true, 5000, null))
                .isEqualTo(MetalHistoryResolution.DAILY);
    }

    @Test
    void all_is_weekly_and_monthly_once_it_covers_more_than_two_years() {
        assertThat(resolution(MetalHistoryRange.ALL, true, 9, TODAY.minusYears(2)))
                .isEqualTo(MetalHistoryResolution.WEEKLY);
        assertThat(resolution(MetalHistoryRange.ALL, true, 9, TODAY.minusYears(2).minusDays(1)))
                .isEqualTo(MetalHistoryResolution.MONTHLY);
        assertThat(resolution(MetalHistoryRange.ALL, true, 0, null))
                .isEqualTo(MetalHistoryResolution.WEEKLY);
    }

    @Test
    void with_live_prices_off_the_short_ranges_are_daily() {
        assertThat(resolution(MetalHistoryRange.ONE_WEEK, false, 40, null))
                .isEqualTo(MetalHistoryResolution.DAILY);
        assertThat(resolution(MetalHistoryRange.ONE_MONTH, false, 40, null))
                .isEqualTo(MetalHistoryResolution.DAILY);
    }

    private static MetalHistoryResolution resolution(
            MetalHistoryRange range, boolean live, int densest, LocalDate earliest) {
        return MetalHistoryCalculator.resolutionFor(range, live, densest, earliest, TODAY);
    }

    @Test
    void a_range_names_are_a_closed_set() {
        assertThat(MetalHistoryRange.parse("1w")).isEqualTo(MetalHistoryRange.ONE_WEEK);
        assertThat(MetalHistoryRange.parse("all")).isEqualTo(MetalHistoryRange.ALL);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> MetalHistoryRange.parse("2y"))
                .isInstanceOf(com.budgetowl.common.InvalidRequestException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> MetalHistoryRange.parse(null))
                .isInstanceOf(com.budgetowl.common.InvalidRequestException.class);
    }

    // ----------------------------------------------------------------------------------- thinning

    private static final List<SpotReading> TWO_DAYS =
            List.of(
                    reading("2026-12-01T01:00:00Z", "1"),
                    reading("2026-12-01T05:00:00Z", "2"),
                    reading("2026-12-01T09:30:00Z", "3"),
                    reading("2026-12-02T01:00:00Z", "4"),
                    reading("2026-12-02T23:59:00Z", "5"));

    @Test
    void every_reading_keeps_them_all() {
        assertThat(MetalHistoryCalculator.thin(TWO_DAYS, MetalHistoryResolution.READINGS, UTC))
                .isEqualTo(TWO_DAYS);
    }

    @Test
    void daily_keeps_the_last_reading_of_each_day() {
        assertThat(MetalHistoryCalculator.thin(TWO_DAYS, MetalHistoryResolution.DAILY, UTC))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("3", "5");
    }

    @Test
    void daily_days_are_the_instance_zones_not_utc() {
        // 23:00 UTC on the 1st is already the 2nd in Berlin (UTC+1), so it is the 2nd's last.
        List<SpotReading> late =
                List.of(reading("2026-12-01T10:00:00Z", "1"), reading("2026-12-01T23:00:00Z", "2"));

        assertThat(
                        MetalHistoryCalculator.thin(
                                late, MetalHistoryResolution.DAILY, ZoneId.of("Europe/Berlin")))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("1", "2");
        assertThat(MetalHistoryCalculator.thin(late, MetalHistoryResolution.DAILY, UTC))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("2");
    }

    @Test
    void four_hourly_keeps_the_last_reading_in_each_four_hour_bucket() {
        assertThat(MetalHistoryCalculator.thin(TWO_DAYS, MetalHistoryResolution.FOUR_HOURLY, UTC))
                .extracting(r -> r.price().toPlainString())
                // 01:00 | 05:00 | 09:30 | 01:00 next day | 23:59
                .containsExactly("1", "2", "3", "4", "5");
        List<SpotReading> dense =
                List.of(
                        reading("2026-12-01T00:10:00Z", "1"),
                        reading("2026-12-01T01:10:00Z", "2"),
                        reading("2026-12-01T03:59:00Z", "3"),
                        reading("2026-12-01T04:00:00Z", "4"));
        assertThat(MetalHistoryCalculator.thin(dense, MetalHistoryResolution.FOUR_HOURLY, UTC))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("3", "4");
    }

    @Test
    void weekly_keeps_the_last_reading_of_each_iso_week() {
        List<SpotReading> weeks =
                List.of(
                        reading("2026-11-30T12:00:00Z", "1"), // Monday, week 49
                        reading("2026-12-06T12:00:00Z", "2"), // Sunday, week 49
                        reading("2026-12-07T12:00:00Z", "3")); // Monday, week 50

        assertThat(MetalHistoryCalculator.thin(weeks, MetalHistoryResolution.WEEKLY, UTC))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("2", "3");
    }

    @Test
    void weekly_does_not_split_a_week_at_new_year() {
        List<SpotReading> turn =
                List.of(
                        reading("2026-12-31T12:00:00Z", "1"), // Thursday, ISO week 53 of 2026
                        reading("2027-01-01T12:00:00Z", "2")); // Friday, the same ISO week

        assertThat(MetalHistoryCalculator.thin(turn, MetalHistoryResolution.WEEKLY, UTC))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("2");
    }

    @Test
    void monthly_keeps_the_last_reading_of_each_month() {
        List<SpotReading> months =
                List.of(
                        reading("2026-10-03T12:00:00Z", "1"),
                        reading("2026-10-30T12:00:00Z", "2"),
                        reading("2026-11-02T12:00:00Z", "3"),
                        reading("2027-10-02T12:00:00Z", "4"));

        assertThat(MetalHistoryCalculator.thin(months, MetalHistoryResolution.MONTHLY, UTC))
                .extracting(r -> r.price().toPlainString())
                .containsExactly("2", "3", "4");
    }

    @Test
    void thinning_nothing_gives_nothing() {
        assertThat(MetalHistoryCalculator.thin(List.of(), MetalHistoryResolution.DAILY, UTC))
                .isEmpty();
    }

    // ------------------------------------------------------------------------------------ valuing

    @Test
    void a_holding_is_worth_quantity_times_purity_times_spot_in_troy_ounces() {
        Holding bars = holding(MassUnit.TROY_OUNCE, "0.999", bought("2026-01-01", "20"));

        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(bars),
                                LocalDate.parse("2026-06-01"),
                                new BigDecimal("28.62")))
                .isEqualByComparingTo("571.83");
    }

    @Test
    void grams_are_divided_by_31_1034768_once_at_the_end() {
        Holding sovereigns = holding(MassUnit.GRAM, "0.9167", bought("2026-01-01", "79.88"));

        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(sovereigns),
                                LocalDate.parse("2026-06-01"),
                                new BigDecimal("2318.75")))
                .isEqualByComparingTo("5458.96");
    }

    @Test
    void the_quantity_is_the_one_held_on_the_day_not_the_one_held_now() {
        Holding bars =
                holding(
                        MassUnit.TROY_OUNCE,
                        "0.9999",
                        bought("2026-01-01", "10"),
                        sold("2026-03-01", "6"),
                        bought("2026-05-01", "1"));
        BigDecimal spot = new BigDecimal("2000");

        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(bars), LocalDate.parse("2025-12-31"), spot))
                .isEqualByComparingTo("0");
        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(bars), LocalDate.parse("2026-02-28"), spot))
                .isEqualByComparingTo("19998.00");
        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(bars), LocalDate.parse("2026-03-01"), spot))
                .isEqualByComparingTo("7999.20");
        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(bars), LocalDate.parse("2026-12-01"), spot))
                .isEqualByComparingTo("9999.00");
    }

    @Test
    void two_holdings_of_one_metal_are_each_rounded_to_cents_and_added() {
        // Each is 2199.8569...: 2199.86 apiece is 4399.72, where rounding the exact sum
        // (4399.7139...) once would give 4399.71. The Assets page rounds each holding, so does
        // this.
        Holding one = holding(MassUnit.TROY_OUNCE, "0.9999", bought("2026-01-01", "1.1"));

        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(one, one),
                                LocalDate.parse("2026-06-01"),
                                new BigDecimal("2000.07")))
                .isEqualByComparingTo("4399.72");
    }

    @Test
    void sold_down_to_nothing_is_worth_nothing() {
        Holding gone =
                holding(
                        MassUnit.TROY_OUNCE,
                        "0.999",
                        bought("2026-01-01", "5"),
                        sold("2026-02-01", "5"));

        assertThat(
                        MetalHistoryCalculator.valueOf(
                                List.of(gone), LocalDate.parse("2026-03-01"), new BigDecimal("30")))
                .isEqualByComparingTo("0");
    }
}
