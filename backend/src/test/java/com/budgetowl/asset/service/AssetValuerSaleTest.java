package com.budgetowl.asset.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.household.domain.Household;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * What a past day's net worth reads of an asset that has been sold (#103): the days before the sale
 * keep what the holding held then, and from the day of the sale it is worth nothing.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetValuerSaleTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final LocalDate START = LocalDate.of(2026, 3, 1);

    private static Asset coins() {
        Asset asset =
                Asset.of(
                        Household.named("Rivera Household", USD),
                        "Coins",
                        AssetKind.PRECIOUS_METAL,
                        USD);
        asset.holding(Metal.GOLD, new BigDecimal("10"), MassUnit.TROY_OUNCE, BigDecimal.ONE);
        asset.followSpotPrice();
        ReflectionTestUtils.setField(asset, "id", java.util.UUID.randomUUID());
        return asset;
    }

    private static List<MetalPrice> spot() {
        List<MetalPrice> prices = new java.util.ArrayList<>();
        for (int day = 0; day < 60; day++) {
            LocalDate on = START.plusDays(day);
            Instant at = on.atStartOfDay().toInstant(java.time.ZoneOffset.UTC);
            prices.add(MetalPrice.of(Metal.GOLD, on, new BigDecimal("100"), at, at));
        }
        return prices;
    }

    /** Ten ounces from 1 March, all sold on 1 April. */
    private static MetalMovements.Timeline held() {
        return new MetalMovements.Timeline(
                List.of(
                        new Movement(START, new BigDecimal("10")),
                        new Movement(LocalDate.of(2026, 4, 1), new BigDecimal("-10"))));
    }

    @Test
    void a_live_holding_is_valued_at_what_it_held_that_day_not_what_it_holds_now() {
        Asset asset = coins();
        asset.followEntries(BigDecimal.ZERO);
        Map<com.budgetowl.instance.domain.Metal, List<MetalPrice>> prices = new HashMap<>();
        prices.put(Metal.GOLD, spot());
        Map<java.util.UUID, MetalMovements.Timeline> held = new HashMap<>();
        held.put(asset.id(), held());

        assertThat(
                        AssetValuer.valueOn(
                                        asset,
                                        LocalDate.of(2026, 3, 15),
                                        new HashMap<>(),
                                        prices,
                                        held)
                                .amount())
                .as("before the sale it was 10 ounces at 100")
                .isEqualByComparingTo("1000");
        assertThat(
                        AssetValuer.valueOn(
                                        asset,
                                        LocalDate.of(2026, 4, 1),
                                        new HashMap<>(),
                                        prices,
                                        held)
                                .amount())
                .as("from the day of the sale there is nothing")
                .isEqualByComparingTo("0");
    }

    @Test
    void a_cursor_reads_the_same_days_the_same_way() {
        Asset asset = coins();
        asset.followEntries(BigDecimal.ZERO);
        AssetValuer.Cursor cursor = new AssetValuer.Cursor(asset, List.of(), spot(), held());

        assertThat(cursor.valueOn(LocalDate.of(2026, 3, 15)).amount()).isEqualByComparingTo("1000");
        assertThat(cursor.valueOn(LocalDate.of(2026, 3, 31)).amount()).isEqualByComparingTo("1000");
        assertThat(cursor.valueOn(LocalDate.of(2026, 4, 1)).amount()).isEqualByComparingTo("0");
        assertThat(cursor.valueOn(LocalDate.of(2026, 4, 20)).amount()).isEqualByComparingTo("0");
        // And going back a day still reads that day's.
        assertThat(cursor.valueOn(LocalDate.of(2026, 3, 20)).amount()).isEqualByComparingTo("1000");
    }

    @Test
    void a_sold_home_is_worth_nothing_from_its_day_and_what_it_was_before_that() {
        Asset home =
                Asset.of(Household.named("Rivera Household", USD), "Home", AssetKind.PROPERTY, USD);
        ReflectionTestUtils.setField(home, "id", java.util.UUID.randomUUID());
        home.sellWhole(LocalDate.of(2026, 4, 1), new BigDecimal("400000"), null);
        AssetValue value =
                AssetValue.of(
                        home, com.budgetowl.common.Money.of(new BigDecimal("410000"), USD), START);
        Map<java.util.UUID, List<AssetValue>> manual = new HashMap<>();
        manual.put(home.id(), List.of(value));

        assertThat(
                        AssetValuer.valueOn(
                                        home,
                                        LocalDate.of(2026, 3, 31),
                                        manual,
                                        new HashMap<>(),
                                        new HashMap<>())
                                .amount())
                .isEqualByComparingTo("410000");
        assertThat(
                        AssetValuer.valueOn(
                                        home,
                                        LocalDate.of(2026, 4, 1),
                                        manual,
                                        new HashMap<>(),
                                        new HashMap<>())
                                .amount())
                .isEqualByComparingTo("0");
        assertThat(AssetValuer.valueOf(home, value, new HashMap<>()).value().amount())
                .as("and today")
                .isEqualByComparingTo("0");
    }
}
