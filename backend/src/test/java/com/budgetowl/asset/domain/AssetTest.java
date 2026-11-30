package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import com.budgetowl.instance.domain.Metal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AssetTest {

    private static final Currency USD = Currency.getInstance("USD");

    private static Asset holding(String quantity, MassUnit unit, String purity) {
        Asset asset =
                Asset.of(
                        Household.named("Rivera Household", USD),
                        "Coins",
                        AssetKind.PRECIOUS_METAL,
                        USD);
        asset.holding(Metal.GOLD, new BigDecimal(quantity), unit, new BigDecimal(purity));
        return asset;
    }

    @ParameterizedTest
    @CsvSource({
        "1, TROY_OUNCE, 1, 2341.10, 2341.10",
        "10, TROY_OUNCE, 0.999, 30.00, 299.70",
        "3110.34768, GRAM, 1, 2341.10, 234110.00",
        "311.034768, GRAM, 0.9167, 2341.10, 21460.86",
        "0.5, TROY_OUNCE, 0.9999, 0.03, 0.01",
        "0.000001, GRAM, 0.0001, 2341.10, 0.00"
    })
    void a_holding_is_its_troy_ounces_times_purity_times_spot_rounded_once(
            String quantity, MassUnit unit, String purity, String spot, String expected) {
        assertThat(holding(quantity, unit, purity).valueAt(new BigDecimal(spot)).amount())
                .isEqualByComparingTo(expected);
    }

    @Test
    void a_gram_holding_and_the_same_weight_in_ounces_are_worth_the_same_for_any_spot() {
        Random random = new Random(36L);
        for (int i = 0; i < 500; i++) {
            // Whole tens of ounces, so the gram weight has the six decimals a quantity may carry.
            BigDecimal ounces = BigDecimal.valueOf(random.nextInt(1, 1_000) * 10L);
            BigDecimal spot = BigDecimal.valueOf(random.nextInt(1, 10_000_000), 4);
            BigDecimal grams = ounces.multiply(MassUnit.GRAM.perTroyOunce());
            BigDecimal inOunces =
                    holding(ounces.toPlainString(), MassUnit.TROY_OUNCE, "1")
                            .valueAt(spot)
                            .amount();
            BigDecimal inGrams =
                    holding(grams.stripTrailingZeros().toPlainString(), MassUnit.GRAM, "1")
                            .valueAt(spot)
                            .amount();
            assertThat(inGrams)
                    .as("seed 36, case %d: %s oz at %s", i, ounces, spot)
                    .isEqualByComparingTo(inOunces);
        }
    }

    @Test
    void only_a_metal_holding_follows_a_spot_price() {
        Asset home =
                Asset.of(Household.named("Rivera Household", USD), "Home", AssetKind.PROPERTY, USD);

        assertThatThrownBy(home::followSpotPrice).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "0, 1",
        "-1, 1",
        "1, 0",
        "1, 1.0001",
        "1, 0.00001",
        "0.0000001, 1",
        "1000000000000, 1"
    })
    void a_quantity_or_purity_out_of_range_is_refused(String quantity, String purity) {
        assertThatThrownBy(() -> holding(quantity, MassUnit.GRAM, purity))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_quantity_or_purity_that_is_missing_is_refused() {
        Asset coins = holding("1", MassUnit.GRAM, "1");

        assertThatThrownBy(() -> coins.holding(Metal.GOLD, null, MassUnit.GRAM, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> coins.holding(Metal.GOLD, BigDecimal.ONE, MassUnit.GRAM, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void only_a_metal_holding_has_a_metal_or_a_spot_value() {
        Asset car = home(AssetKind.VEHICLE);
        Asset emptyHolding = home(AssetKind.PRECIOUS_METAL);

        assertThatThrownBy(
                        () ->
                                car.holding(
                                        Metal.GOLD,
                                        BigDecimal.ONE,
                                        MassUnit.TROY_OUNCE,
                                        BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> car.valueAt(BigDecimal.TEN))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(emptyHolding::followSpotPrice).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_holding_that_follows_the_spot_price_is_in_dollars_and_can_go_back_to_manual() {
        Asset coins = holding("2", MassUnit.TROY_OUNCE, "0.9167");

        coins.followSpotPrice();
        assertThat(coins.isLivePriced()).isTrue();
        assertThat(coins.currency()).isEqualTo(Asset.LIVE_PRICE_CURRENCY);

        coins.valueManually();
        assertThat(coins.isLivePriced()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"''", "'   '"})
    void a_blank_name_is_refused(String name) {
        Asset asset = home(AssetKind.PROPERTY);

        assertThatThrownBy(() -> asset.rename(name)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_name_or_note_too_long_is_refused_and_a_blank_note_is_removed() {
        Asset asset = home(AssetKind.PROPERTY);

        assertThatThrownBy(() -> asset.rename("x".repeat(Asset.NAME_MAX_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> asset.annotate("x".repeat(Asset.NOTE_MAX_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);

        asset.annotate("  In the loft  ");
        assertThat(asset.note()).contains("In the loft");
        asset.annotate("   ");
        assertThat(asset.note()).isEmpty();
    }

    @Test
    void touching_a_stopped_clock_still_moves_the_asset_on() {
        Asset asset = home(AssetKind.PROPERTY);
        Instant stopped = Instant.parse("2026-08-20T12:00:00Z");

        asset.touch(stopped);
        asset.touch(stopped);

        assertThat(asset.updatedAt()).isEqualTo(stopped.plus(1, ChronoUnit.MICROS));
    }

    @Test
    void its_text_names_no_name() {
        assertThat(home(AssetKind.PROPERTY).toString()).doesNotContain("Home");
    }

    @Test
    void a_value_is_in_the_asset_currency_and_not_negative() {
        Asset asset = home(AssetKind.PROPERTY);
        AssetValue row = new AssetValue();

        assertThatThrownBy(
                        () ->
                                row.revalue(
                                        asset,
                                        Money.of(BigDecimal.TEN, Currency.getInstance("EUR"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> row.revalue(asset, Money.of(new BigDecimal("-1"), USD)))
                .isInstanceOf(IllegalArgumentException.class);

        row.revalue(asset, Money.of(new BigDecimal("410000"), USD));
        assertThat(row.value()).isEqualByComparingTo("410000");
        assertThat(row.toString()).doesNotContain("410000");
    }

    private static Asset home(AssetKind kind) {
        return Asset.of(Household.named("Rivera Household", USD), "Home", kind, USD);
    }
}
