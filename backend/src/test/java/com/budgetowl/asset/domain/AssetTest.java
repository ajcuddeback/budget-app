package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.household.domain.Household;
import com.budgetowl.instance.domain.Metal;
import java.math.BigDecimal;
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
    @CsvSource({"0, 1", "-1, 1", "1, 0", "1, 1.0001", "1, 0.00001", "0.0000001, 1"})
    void a_quantity_or_purity_out_of_range_is_refused(String quantity, String purity) {
        assertThatThrownBy(() -> holding(quantity, MassUnit.GRAM, purity))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
