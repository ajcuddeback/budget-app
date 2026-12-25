package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** A vehicle's details and its depreciation estimate (#151, ADR-0073). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetVehicleTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final String VIN = "1HGCM82633A004352";
    private static final LocalDate BOUGHT = LocalDate.of(2024, 3, 15);
    private static final BigDecimal PAID = new BigDecimal("28000.00");
    private static final BigDecimal RATE = new BigDecimal("15.0");

    private static Asset asset(AssetKind kind) {
        return Asset.of(Household.named("Rivera Household", USD), "Car", kind, USD);
    }

    private static Asset car() {
        return asset(AssetKind.VEHICLE);
    }

    private static Asset purchasedCar(Boolean boughtNew) {
        Asset car = car();
        car.purchased(PAID, BOUGHT, boughtNew);
        return car;
    }

    @Test
    void a_typed_vin_is_trimmed_and_upper_cased() {
        assertThat(Asset.normalizeVin("  1hgcm82633a004352 ")).isEqualTo(VIN);
        assertThat(Asset.normalizeVin(null)).isNull();
    }

    @Test
    void a_vin_is_seventeen_digits_and_capitals() {
        assertThat(Asset.isVin(VIN)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
            strings = {
                "1HGCM82633A00435",
                "1HGCM82633A0043521",
                "1hgcm82633a004352",
                "1HGCM82633A00435I",
                "1HGCM82633A00435O",
                "1HGCM82633A00435Q",
                "1HGCM82633A00435-"
            })
    void anything_else_is_not_a_vin(String text) {
        assertThat(Asset.isVin(text)).isFalse();
    }

    @Test
    void a_new_vehicle_has_no_details_and_no_estimate() {
        Asset car = car();

        assertThat(car.modelYear()).isEmpty();
        assertThat(car.vehicleMake()).isEmpty();
        assertThat(car.vehicleModel()).isEmpty();
        assertThat(car.vehicleTrim()).isEmpty();
        assertThat(car.vinEnding()).isEmpty();
        assertThat(car.purchasePrice()).isEmpty();
        assertThat(car.purchaseDate()).isEmpty();
        assertThat(car.boughtNew()).isEmpty();
        assertThat(car.estimateRate()).isEmpty();
        assertThat(car.estimate()).isEmpty();
        assertThat(car.depreciation()).isEmpty();
    }

    @Test
    void a_vehicle_is_described_by_its_year_make_model_and_trim_trimmed() {
        Asset car = car();

        car.describeVehicle(2021, " Honda ", "Accord", "  EX-L ");

        assertThat(car.modelYear()).contains(2021);
        assertThat(car.vehicleMake()).contains("Honda");
        assertThat(car.vehicleModel()).contains("Accord");
        assertThat(car.vehicleTrim()).contains("EX-L");
    }

    @Test
    void blank_details_are_none() {
        Asset car = car();
        car.describeVehicle(2021, "Honda", "Accord", "EX-L");

        car.describeVehicle(null, " ", "", null);

        assertThat(car.modelYear()).isEmpty();
        assertThat(car.vehicleMake()).isEmpty();
        assertThat(car.vehicleModel()).isEmpty();
        assertThat(car.vehicleTrim()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {1900, 2100})
    void a_model_year_from_1900_to_2100_is_kept(int year) {
        Asset car = car();

        car.describeVehicle(year, null, null, null);

        assertThat(car.modelYear()).contains(year);
    }

    @ParameterizedTest
    @ValueSource(ints = {1899, 2101})
    void a_model_year_outside_1900_to_2100_is_refused(int year) {
        Asset car = car();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> car.describeVehicle(year, "Honda", null, null));
        assertThat(car.vehicleMake()).isEmpty();
    }

    @Test
    void vehicle_text_of_sixty_characters_is_kept_and_one_more_is_refused() {
        Asset car = car();
        String sixty = "\uD83D\uDE97".repeat(Asset.VEHICLE_TEXT_MAX_LENGTH);

        car.describeVehicle(null, sixty, sixty, sixty);

        assertThat(car.vehicleMake()).contains(sixty);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> car.describeVehicle(null, sixty + "x", null, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> car.describeVehicle(null, null, sixty + "x", null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> car.describeVehicle(null, null, null, sixty + "x"));
    }

    @Test
    void only_the_last_six_characters_of_a_saved_vin_are_ever_shown() {
        Asset car = car();

        car.identify(VIN);

        assertThat(car.vinEnding()).contains("004352");
    }

    @Test
    void a_vin_can_be_forgotten() {
        Asset car = car();
        car.identify(VIN);

        car.identify(null);

        assertThat(car.vinEnding()).isEmpty();
    }

    @Test
    void a_vin_that_is_not_a_vin_is_refused() {
        Asset car = car();

        assertThatIllegalArgumentException().isThrownBy(() -> car.identify("1HGCM82633A00435"));
        assertThat(car.vinEnding()).isEmpty();
    }

    @Test
    void the_purchase_is_what_was_paid_when_and_whether_new() {
        Asset car = purchasedCar(true);

        assertThat(car.purchasePrice()).contains(PAID);
        assertThat(car.purchaseDate()).contains(BOUGHT);
        assertThat(car.boughtNew()).contains(true);
    }

    @Test
    void a_vehicle_given_away_free_can_be_recorded_and_the_purchase_cleared() {
        Asset car = car();

        car.purchased(BigDecimal.ZERO, BOUGHT, false);
        assertThat(car.purchasePrice()).contains(BigDecimal.ZERO);
        assertThat(car.boughtNew()).contains(false);

        car.purchased(null, null, null);
        assertThat(car.purchasePrice()).isEmpty();
        assertThat(car.purchaseDate()).isEmpty();
        assertThat(car.boughtNew()).isEmpty();
    }

    @Test
    void a_negative_purchase_price_is_refused() {
        Asset car = car();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> car.purchased(new BigDecimal("-0.01"), BOUGHT, true));
        assertThat(car.purchaseDate()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"PROPERTY", "INVESTMENT", "OTHER"})
    void only_a_vehicle_has_vehicle_details(AssetKind kind) {
        Asset other = asset(kind);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> other.describeVehicle(2021, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> other.identify(VIN));
        assertThatIllegalArgumentException().isThrownBy(() -> other.purchased(PAID, BOUGHT, true));
        assertThatIllegalArgumentException().isThrownBy(() -> other.rememberRate(RATE));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> other.depreciate(RATE, EstimateStart.PURCHASE, PAID, BOUGHT));
    }

    @Test
    void depreciating_keeps_the_curves_start_and_rate() {
        Asset car = purchasedCar(false);
        LocalDate typedOn = LocalDate.of(2025, 6, 1);

        car.depreciate(RATE, EstimateStart.VALUE, new BigDecimal("24000.00"), typedOn);

        assertThat(car.estimate()).contains(AssetEstimate.DEPRECIATION);
        assertThat(car.followsHousePriceIndex()).isFalse();
        assertThat(car.estimateRate()).contains(RATE);
        assertThat(car.estimateFrom()).contains(EstimateStart.VALUE);
        assertThat(car.estimateStartValue()).contains(new BigDecimal("24000.00"));
        assertThat(car.estimateStartDate()).contains(typedOn);
    }

    @Test
    void a_curve_from_a_new_purchase_drops_its_first_year_and_includes_its_start() {
        Asset car = purchasedCar(true);

        car.depreciate(RATE, EstimateStart.PURCHASE, PAID, BOUGHT);

        assertThat(car.depreciation())
                .contains(new VehicleDepreciation(Money.of(PAID, USD), BOUGHT, RATE, true, true));
    }

    @Test
    void a_curve_from_a_used_purchase_has_no_first_year_drop() {
        Asset car = purchasedCar(false);

        car.depreciate(RATE, EstimateStart.PURCHASE, PAID, BOUGHT);

        assertThat(car.depreciation())
                .contains(new VehicleDepreciation(Money.of(PAID, USD), BOUGHT, RATE, false, true));
    }

    @Test
    void a_curve_from_a_typed_value_has_no_first_year_drop_and_no_point_on_its_start() {
        Asset car = purchasedCar(true);
        LocalDate typedOn = LocalDate.of(2025, 6, 1);

        car.depreciate(RATE, EstimateStart.VALUE, new BigDecimal("24000.00"), typedOn);

        assertThat(car.depreciation())
                .contains(
                        new VehicleDepreciation(
                                Money.of(new BigDecimal("24000.00"), USD),
                                typedOn,
                                RATE,
                                false,
                                false));
    }

    @Test
    void an_estimate_needs_what_was_paid_and_when() {
        Asset noPrice = car();
        noPrice.purchased(null, BOUGHT, true);
        Asset noDate = car();
        noDate.purchased(PAID, null, true);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> noPrice.depreciate(RATE, EstimateStart.VALUE, PAID, BOUGHT));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> noDate.depreciate(RATE, EstimateStart.VALUE, PAID, BOUGHT));
        assertThat(noPrice.estimate()).isEmpty();
    }

    @Test
    void an_estimate_needs_to_know_where_it_starts() {
        Asset car = purchasedCar(true);

        assertThatNullPointerException().isThrownBy(() -> car.depreciate(RATE, null, PAID, BOUGHT));
    }

    @Test
    void a_curve_the_depreciation_refuses_turns_nothing_on() {
        Asset car = purchasedCar(true);

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                car.depreciate(
                                        new BigDecimal("41"),
                                        EstimateStart.PURCHASE,
                                        PAID,
                                        BOUGHT));
        assertThat(car.estimate()).isEmpty();
        assertThat(car.estimateRate()).isEmpty();
    }

    @Test
    void stopping_the_estimate_keeps_its_rate_for_next_time() {
        Asset car = purchasedCar(true);
        car.depreciate(RATE, EstimateStart.PURCHASE, PAID, BOUGHT);

        car.stopEstimating();

        assertThat(car.estimate()).isEmpty();
        assertThat(car.depreciation()).isEmpty();
        assertThat(car.estimateRate()).contains(RATE);
        assertThat(car.estimateFrom()).contains(EstimateStart.PURCHASE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5", "40", "12.5"})
    void a_rate_from_five_to_forty_percent_is_remembered(String rate) {
        Asset car = car();

        car.rememberRate(new BigDecimal(rate));

        assertThat(car.estimateRate()).contains(new BigDecimal(rate));
        assertThat(car.estimate()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"4.9", "40.1", "12.55"})
    void a_rate_outside_the_rule_is_not_remembered(String rate) {
        Asset car = car();
        car.rememberRate(RATE);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> car.rememberRate(new BigDecimal(rate)));
        assertThat(car.estimateRate()).contains(RATE);
    }

    @Test
    void a_remembered_rate_can_be_forgotten() {
        Asset car = car();
        car.rememberRate(RATE);

        car.rememberRate(null);

        assertThat(car.estimateRate()).isEmpty();
    }
}
