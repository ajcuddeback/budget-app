package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.domain.VehicleDepreciation.Point;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The depreciation curve's arithmetic (ADR-0073): exact, rounded once, floored, by the month. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class VehicleDepreciationTest {

    private static final Currency USD = Currency.getInstance("USD");

    private static final LocalDate BOUGHT = LocalDate.of(2023, 3, 15);

    private static VehicleDepreciation used(String start, String rate) {
        return new VehicleDepreciation(
                Money.of(new BigDecimal(start), USD), BOUGHT, new BigDecimal(rate), false, true);
    }

    private static VehicleDepreciation bornNew(String start, String rate) {
        return new VehicleDepreciation(
                Money.of(new BigDecimal(start), USD), BOUGHT, new BigDecimal(rate), true, true);
    }

    private static BigDecimal after(VehicleDepreciation curve, int months) {
        return curve.valueAfterMonths(months).amount();
    }

    @Test
    void a_used_car_loses_the_yearly_rate_each_whole_year() {
        VehicleDepreciation curve = used("32000", "15");

        assertThat(after(curve, 0)).isEqualByComparingTo("32000.00");
        assertThat(after(curve, 12)).isEqualByComparingTo("27200.00");
        assertThat(after(curve, 24)).isEqualByComparingTo("23120.00");
        assertThat(after(curve, 36)).isEqualByComparingTo("19652.00");
    }

    @Test
    void a_new_car_loses_a_fifth_in_its_first_year_then_the_yearly_rate() {
        VehicleDepreciation curve = bornNew("32000", "15");

        assertThat(after(curve, 12)).isEqualByComparingTo("25600.00");
        assertThat(after(curve, 24)).isEqualByComparingTo("21760.00");
    }

    @Test
    void a_new_cars_first_year_is_the_yearly_rate_when_that_is_more() {
        VehicleDepreciation curve = bornNew("10000", "30");

        assertThat(after(curve, 12)).isEqualByComparingTo("7000.00");
    }

    @Test
    void between_year_ends_the_value_falls_in_equal_monthly_steps() {
        VehicleDepreciation curve = used("32000", "15");

        // A twelfth of the year's 4,800 each month.
        assertThat(after(curve, 1)).isEqualByComparingTo("31600.00");
        assertThat(after(curve, 6)).isEqualByComparingTo("29600.00");
        assertThat(after(curve, 18)).isEqualByComparingTo("25160.00");
    }

    @Test
    void every_figure_is_rounded_half_even_to_cents_once() {
        // 10000.10 × (1 − 0.15 × 1/12) = 9875.09875 → 9875.10
        assertThat(after(used("10000.10", "15"), 1)).isEqualByComparingTo("9875.10");
        // 1001 × 0.85 = 850.85 exactly: no rounding at all, so no drift from intermediate steps.
        assertThat(after(used("1001", "15"), 12)).isEqualByComparingTo("850.85");
        assertThat(after(used("10000.10", "15"), 7).stripTrailingZeros().scale())
                .isLessThanOrEqualTo(2);
    }

    @Test
    void a_currency_without_minor_units_is_rounded_to_whole_units() {
        VehicleDepreciation yen =
                new VehicleDepreciation(
                        Money.of(new BigDecimal("3000001"), Currency.getInstance("JPY")),
                        BOUGHT,
                        new BigDecimal("15"),
                        false,
                        true);

        assertThat(yen.valueAfterMonths(1).amount()).isEqualByComparingTo("2962501");
    }

    @Test
    void it_never_goes_below_a_tenth_of_where_it_started() {
        VehicleDepreciation curve = used("32000", "40");

        assertThat(curve.floor().amount()).isEqualByComparingTo("3200.00");
        assertThat(after(curve, 12 * 30)).isEqualByComparingTo("3200.00");
    }

    @Test
    void a_floor_that_would_round_to_nothing_is_one_minor_unit() {
        VehicleDepreciation cents = used("0.04", "40");
        VehicleDepreciation yen =
                new VehicleDepreciation(
                        Money.of(new BigDecimal("4"), Currency.getInstance("JPY")),
                        BOUGHT,
                        new BigDecimal("40"),
                        false,
                        true);

        assertThat(cents.floor().amount()).isEqualByComparingTo("0.01");
        assertThat(yen.floor().amount()).isEqualByComparingTo("1");
        assertThat(after(cents, 12 * 30)).isEqualByComparingTo("0.01");
        assertThat(after(yen, 12 * 30)).isEqualByComparingTo("1");
        // The curve still ends, and never on zero.
        for (VehicleDepreciation curve : List.of(cents, yen)) {
            List<Point> points = curve.pointsThrough(BOUGHT.plusYears(60));
            assertThat(points).allSatisfy(p -> assertThat(p.value().amount()).isPositive());
            assertThat(points.getLast().value()).isEqualTo(curve.floor());
        }
    }

    @Test
    void the_next_point_is_the_next_anniversary_until_the_floor() {
        VehicleDepreciation curve = used("32000", "15");

        assertThat(curve.nextPointAfter(BOUGHT)).contains(BOUGHT.plusMonths(1));
        assertThat(curve.nextPointAfter(BOUGHT.plusDays(3))).contains(BOUGHT.plusMonths(1));
        assertThat(curve.nextPointAfter(BOUGHT.plusMonths(1))).contains(BOUGHT.plusMonths(2));
        assertThat(curve.nextPointAfter(BOUGHT.minusDays(1))).contains(BOUGHT);
        assertThat(used("32000", "40").nextPointAfter(BOUGHT.plusYears(60))).isEmpty();
    }

    @Test
    void points_fall_on_each_monthly_anniversary_from_the_purchase() {
        List<Point> points = used("32000", "15").pointsThrough(BOUGHT.plusMonths(3));

        assertThat(points)
                .extracting(Point::date)
                .containsExactly(
                        BOUGHT, BOUGHT.plusMonths(1), BOUGHT.plusMonths(2), BOUGHT.plusMonths(3));
        assertThat(points.getFirst().value().amount()).isEqualByComparingTo("32000.00");
    }

    @Test
    void a_curve_from_a_typed_value_has_no_point_on_its_start() {
        VehicleDepreciation fromTyped =
                new VehicleDepreciation(
                        Money.of(new BigDecimal("18500"), USD),
                        BOUGHT,
                        new BigDecimal("15"),
                        false,
                        false);

        List<Point> points = fromTyped.pointsThrough(BOUGHT.plusMonths(2));

        assertThat(points)
                .extracting(Point::date)
                .containsExactly(BOUGHT.plusMonths(1), BOUGHT.plusMonths(2));
    }

    @Test
    void no_point_is_dated_after_the_day_asked_for_or_before_the_start() {
        assertThat(used("32000", "15").pointsThrough(BOUGHT.minusDays(1))).isEmpty();
        assertThat(used("32000", "15").pointsThrough(BOUGHT.plusMonths(1).minusDays(1)))
                .extracting(Point::date)
                .containsExactly(BOUGHT);
    }

    @Test
    void the_points_stop_once_the_floor_is_reached() {
        List<Point> points = used("32000", "40").pointsThrough(BOUGHT.plusYears(60));

        assertThat(points.getLast().value().amount()).isEqualByComparingTo("3200.00");
        assertThat(
                        points.stream()
                                .filter(
                                        p ->
                                                p.value().amount().compareTo(new BigDecimal("3200"))
                                                        == 0))
                .hasSize(1);
        // 5 % a year is the slowest curve: it still ends well inside the cap on values.
        assertThat(used("32000", "5").pointsThrough(BOUGHT.plusYears(100)).size()).isLessThan(600);
    }

    @Test
    void the_end_of_a_long_month_becomes_the_end_of_a_short_one() {
        VehicleDepreciation curve =
                new VehicleDepreciation(
                        Money.of(new BigDecimal("20000"), USD),
                        LocalDate.of(2024, 1, 31),
                        new BigDecimal("15"),
                        false,
                        true);

        assertThat(curve.pointsThrough(LocalDate.of(2024, 3, 31)))
                .extracting(Point::date)
                .containsExactly(
                        LocalDate.of(2024, 1, 31),
                        LocalDate.of(2024, 2, 29),
                        LocalDate.of(2024, 3, 31));
    }

    @ParameterizedTest
    @ValueSource(strings = {"4.9", "40.1", "0", "-15", "15.25", "100"})
    void a_rate_outside_five_to_forty_percent_or_finer_than_a_tenth_is_refused(String rate) {
        assertThat(VehicleDepreciation.isRateAllowed(new BigDecimal(rate))).isFalse();
        assertThatThrownBy(() -> used("32000", rate)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5", "15", "12.5", "40", "40.0"})
    void a_rate_from_five_to_forty_percent_is_allowed(String rate) {
        assertThat(VehicleDepreciation.isRateAllowed(new BigDecimal(rate))).isTrue();
    }

    @Test
    void a_curve_cannot_start_at_nothing() {
        assertThatThrownBy(() -> used("0", "15")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bought_new_is_what_the_household_said_or_else_a_model_year_of_the_purchase_year() {
        assertThat(VehicleDepreciation.boughtNew(true, null, BOUGHT)).isTrue();
        assertThat(VehicleDepreciation.boughtNew(false, 2024, BOUGHT)).isFalse();
        assertThat(VehicleDepreciation.boughtNew(null, 2023, BOUGHT)).isTrue();
        assertThat(VehicleDepreciation.boughtNew(null, 2024, BOUGHT)).isTrue();
        assertThat(VehicleDepreciation.boughtNew(null, 2019, BOUGHT)).isFalse();
        assertThat(VehicleDepreciation.boughtNew(null, null, BOUGHT)).isFalse();
    }

    @Test
    void its_string_says_nothing_about_the_amount() {
        assertThat(used("32000", "15").toString()).doesNotContain("32000");
    }
}
