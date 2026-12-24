package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * What keeps an asset's value: its entries, its holdings (#99) or the house price index (#150,
 * ADR-0072), and where each value entry came from.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetValuationTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID ASSET = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final LocalDate QUARTER_END = LocalDate.of(2026, 9, 30);

    private static Asset asset(AssetKind kind) {
        return Ids.withId(
                Asset.of(
                        Ids.withId(Household.named("Rivera Household", USD), HOUSEHOLD),
                        "Home",
                        kind,
                        USD),
                ASSET);
    }

    private static Asset home() {
        return asset(AssetKind.PROPERTY);
    }

    @Test
    void a_new_asset_is_valued_by_its_entries_and_follows_nothing() {
        Asset home = home();

        assertThat(home.valuation()).isEqualTo(AssetValuation.MANUAL);
        assertThat(home.isValuedFromHoldings()).isFalse();
        assertThat(home.followsHousePriceIndex()).isFalse();
        assertThat(home.estimate()).isEmpty();
        assertThat(home.indexArea()).isEmpty();
        assertThat(home.indexPlaceId()).isEmpty();
        assertThat(home.indexSeries()).isEmpty();
        assertThat(home.isIndexHeldBack()).isFalse();
    }

    @Test
    void an_investment_can_be_valued_from_its_holdings() {
        Asset investment = asset(AssetKind.INVESTMENT);

        investment.valueFromHoldings();

        assertThat(investment.isValuedFromHoldings()).isTrue();
        assertThat(investment.valuation()).isEqualTo(AssetValuation.HOLDINGS);
    }

    @EnumSource(value = AssetKind.class, names = "INVESTMENT", mode = EnumSource.Mode.EXCLUDE)
    @ParameterizedTest
    void only_an_investment_is_valued_from_holdings(AssetKind kind) {
        Asset other = asset(kind);

        assertThatIllegalStateException().isThrownBy(other::valueFromHoldings);
        assertThat(other.isValuedFromHoldings()).isFalse();
    }

    @Test
    void a_home_follows_the_index_for_its_place_under_the_chosen_series() {
        Asset home = home();

        home.followHousePriceIndex(
                HousePriceArea.METRO, "31080", HousePriceSeries.ALL_TRANSACTIONS);

        assertThat(home.followsHousePriceIndex()).isTrue();
        assertThat(home.estimate()).contains(AssetEstimate.HOUSE_PRICE_INDEX);
        assertThat(home.indexArea()).contains(HousePriceArea.METRO);
        assertThat(home.indexPlaceId()).contains("31080");
        assertThat(home.indexSeries()).contains(HousePriceSeries.ALL_TRANSACTIONS);
    }

    @Test
    void following_again_clears_a_held_back_refresh() {
        Asset home = home();
        home.followHousePriceIndex(HousePriceArea.STATE, "CA", HousePriceSeries.PURCHASE_ONLY);
        home.holdBackIndex(true);

        home.followHousePriceIndex(HousePriceArea.STATE, "NV", HousePriceSeries.PURCHASE_ONLY);

        assertThat(home.isIndexHeldBack()).isFalse();
        assertThat(home.indexPlaceId()).contains("NV");
    }

    @Test
    void a_refresh_can_be_held_back_and_released() {
        Asset home = home();
        home.followHousePriceIndex(HousePriceArea.STATE, "CA", HousePriceSeries.PURCHASE_ONLY);

        home.holdBackIndex(true);
        assertThat(home.isIndexHeldBack()).isTrue();

        home.holdBackIndex(false);
        assertThat(home.isIndexHeldBack()).isFalse();
    }

    @EnumSource(value = AssetKind.class, names = "PROPERTY", mode = EnumSource.Mode.EXCLUDE)
    @ParameterizedTest
    void only_a_home_follows_the_index(AssetKind kind) {
        Asset other = asset(kind);

        assertThatIllegalStateException()
                .isThrownBy(
                        () ->
                                other.followHousePriceIndex(
                                        HousePriceArea.STATE,
                                        "CA",
                                        HousePriceSeries.PURCHASE_ONLY));
        assertThat(other.estimate()).isEmpty();
    }

    @Test
    void a_sold_home_does_not_follow_the_index() {
        Asset home = home();
        home.sellWhole(QUARTER_END, new BigDecimal("450000"), null);

        assertThatIllegalStateException()
                .isThrownBy(
                        () ->
                                home.followHousePriceIndex(
                                        HousePriceArea.STATE,
                                        "CA",
                                        HousePriceSeries.PURCHASE_ONLY));
        assertThat(home.followsHousePriceIndex()).isFalse();
    }

    @Test
    void a_place_id_of_the_wrong_shape_for_its_area_is_refused() {
        Asset home = home();

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                home.followHousePriceIndex(
                                        HousePriceArea.STATE,
                                        "31080",
                                        HousePriceSeries.PURCHASE_ONLY));
        assertThat(home.indexArea()).isEmpty();
    }

    @Test
    void an_area_and_a_series_are_required() {
        Asset home = home();

        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                home.followHousePriceIndex(
                                        null, "CA", HousePriceSeries.PURCHASE_ONLY));
        assertThatNullPointerException()
                .isThrownBy(() -> home.followHousePriceIndex(HousePriceArea.STATE, "CA", null));
    }

    @Test
    void stopping_keeps_the_place_so_starting_again_offers_it() {
        Asset home = home();
        home.followHousePriceIndex(HousePriceArea.STATE, "CA", HousePriceSeries.PURCHASE_ONLY);
        home.holdBackIndex(true);

        home.stopEstimating();

        assertThat(home.followsHousePriceIndex()).isFalse();
        assertThat(home.estimate()).isEmpty();
        assertThat(home.isIndexHeldBack()).isFalse();
        assertThat(home.indexArea()).contains(HousePriceArea.STATE);
        assertThat(home.indexPlaceId()).contains("CA");
        assertThat(home.indexSeries()).contains(HousePriceSeries.PURCHASE_ONLY);
    }

    @Test
    void a_typed_value_belongs_to_its_asset_and_household_on_its_day() {
        AssetValue row =
                AssetValue.of(home(), Money.of(new BigDecimal("410000"), USD), QUARTER_END);

        assertThat(row.source()).isEqualTo(AssetValueSource.MANUAL);
        assertThat(row.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(row.assetId()).isEqualTo(ASSET);
        assertThat(row.valueAsOf()).isEqualTo(QUARTER_END);
        assertThat(row.value()).isEqualByComparingTo("410000");
    }

    @Test
    void a_value_from_a_bank_sync_says_so() {
        AssetValue row =
                AssetValue.fromBank(
                        asset(AssetKind.INVESTMENT),
                        Money.of(new BigDecimal("52000"), USD),
                        QUARTER_END);

        assertThat(row.source()).isEqualTo(AssetValueSource.BANK);
        assertThat(row.value()).isEqualByComparingTo("52000");
    }

    @Test
    void a_value_from_the_index_says_so() {
        AssetValue row =
                AssetValue.fromIndex(home(), Money.of(new BigDecimal("432100"), USD), QUARTER_END);

        assertThat(row.source()).isEqualTo(AssetValueSource.INDEX);
        assertThat(row.valueAsOf()).isEqualTo(QUARTER_END);
    }

    @Test
    void a_point_of_a_depreciation_curve_says_it_was_estimated() {
        AssetValue row =
                AssetValue.estimated(
                        asset(AssetKind.VEHICLE),
                        Money.of(new BigDecimal("23800"), USD),
                        QUARTER_END);

        assertThat(row.source()).isEqualTo(AssetValueSource.ESTIMATE);
        assertThat(row.value()).isEqualByComparingTo("23800");
    }

    @Test
    void a_value_needs_a_saved_asset_and_a_day() {
        Asset unsaved =
                Asset.of(
                        Ids.withId(Household.named("Rivera Household", USD), HOUSEHOLD),
                        "Home",
                        AssetKind.PROPERTY,
                        USD);
        Money value = Money.of(BigDecimal.TEN, USD);

        assertThatNullPointerException().isThrownBy(() -> AssetValue.of(null, value, QUARTER_END));
        assertThatNullPointerException()
                .isThrownBy(() -> AssetValue.of(unsaved, value, QUARTER_END));
        assertThatNullPointerException().isThrownBy(() -> AssetValue.of(home(), value, null));
    }

    @Test
    void a_value_entrys_text_is_its_ids_and_never_the_amount() {
        UUID entry = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
        AssetValue row =
                Ids.withId(
                        AssetValue.of(home(), Money.of(new BigDecimal("410000"), USD), QUARTER_END),
                        entry);

        assertThat(row.id()).isEqualTo(entry);
        assertThat(row.toString()).isEqualTo("AssetValue[id=" + entry + ", assetId=" + ASSET + "]");
    }
}
