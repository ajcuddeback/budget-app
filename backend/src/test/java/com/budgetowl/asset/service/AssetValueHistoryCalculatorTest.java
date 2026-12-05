package com.budgetowl.asset.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.service.AssetValueHistoryCalculator.Step;
import com.budgetowl.asset.service.AssetValueHistoryCalculator.Timeline;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** The value history's arithmetic (#102): steps, the range's start, the end, ties and sums. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetValueHistoryCalculatorTest {

    private static final Currency USD = Currency.getInstance("USD");

    private static final LocalDate END = LocalDate.parse("2026-12-05");

    private static Step step(String day, String value) {
        return new Step(LocalDate.parse(day), new BigDecimal(value));
    }

    private static List<String> render(List<Step> steps) {
        return steps.stream().map(step -> step.day() + "=" + step.value().toPlainString()).toList();
    }

    @Test
    void a_series_has_a_point_where_the_value_changes_and_one_for_today() {
        Timeline home = new Timeline(List.of(step("2026-01-10", "300"), step("2026-06-01", "320")));

        assertThat(render(AssetValueHistoryCalculator.points(home, null, END)))
                .containsExactly("2026-01-10=300", "2026-06-01=320", "2026-12-05=320");
    }

    @Test
    void a_range_starts_with_the_value_in_effect_then_not_with_the_changes_before_it() {
        Timeline home =
                new Timeline(
                        List.of(
                                step("2025-01-10", "300"),
                                step("2026-03-01", "310"),
                                step("2026-11-20", "330")));

        assertThat(
                        render(
                                AssetValueHistoryCalculator.points(
                                        home, LocalDate.parse("2026-11-05"), END)))
                .containsExactly("2026-11-05=310", "2026-11-20=330", "2026-12-05=330");
    }

    @Test
    void days_before_the_first_entry_are_absent_not_zero() {
        Timeline home = new Timeline(List.of(step("2026-11-20", "330")));

        assertThat(
                        render(
                                AssetValueHistoryCalculator.points(
                                        home, LocalDate.parse("2026-11-05"), END)))
                .containsExactly("2026-11-20=330", "2026-12-05=330");
    }

    @Test
    void an_asset_with_no_entries_has_no_points() {
        assertThat(AssetValueHistoryCalculator.points(new Timeline(List.of()), null, END))
                .isEmpty();
    }

    @Test
    void a_total_adds_what_each_asset_was_worth_and_skips_one_not_yet_valued() {
        Timeline home = new Timeline(List.of(step("2026-01-10", "300")));
        Timeline cabin = new Timeline(List.of(step("2026-06-01", "90")));

        assertThat(render(AssetValueHistoryCalculator.points(List.of(home, cabin), null, END)))
                .containsExactly("2026-01-10=300", "2026-06-01=390", "2026-12-05=390");
    }

    @Test
    void a_value_in_effect_on_a_day_is_the_one_before_a_later_change() {
        Timeline home = new Timeline(List.of(step("2026-01-10", "300"), step("2026-06-01", "320")));

        assertThat(home.on(LocalDate.parse("2026-05-31"))).isEqualByComparingTo("300");
        assertThat(home.on(LocalDate.parse("2026-06-01"))).isEqualByComparingTo("320");
        assertThat(home.on(LocalDate.parse("2026-01-09"))).isNull();
    }

    @Test
    void on_a_tie_for_the_date_the_one_created_last_is_in_effect() {
        Asset asset = Asset.of(Household.named("Rivera", USD), "Home", AssetKind.PROPERTY, USD);
        ReflectionTestUtils.setField(asset, "id", UUID.randomUUID());
        LocalDate day = LocalDate.parse("2026-06-01");
        // The repository returns them oldest first, ties by created: the later wins.
        List<AssetValue> entries =
                List.of(
                        AssetValue.of(asset, Money.of(new BigDecimal("100"), USD), day),
                        AssetValue.of(asset, Money.of(new BigDecimal("250"), USD), day));

        Timeline timeline = AssetValueHistoryCalculator.timeline(entries);

        assertThat(timeline.steps()).hasSize(1);
        assertThat(timeline.on(day)).isEqualByComparingTo("250");
    }
}
