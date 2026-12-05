package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.domain.MetalCostBasis.Lot;
import com.budgetowl.asset.domain.MetalCostBasis.Result;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalCostBasisTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 1);

    private static Lot bought(UUID id, String quantity, String amount) {
        return new Lot(
                id,
                MetalEntryKind.BOUGHT,
                DAY,
                new BigDecimal(quantity),
                amount == null ? null : new BigDecimal(amount));
    }

    private static Lot sold(UUID id, String quantity, String amount) {
        return new Lot(
                id,
                MetalEntryKind.SOLD,
                DAY,
                new BigDecimal(quantity),
                amount == null ? null : new BigDecimal(amount));
    }

    @Test
    void a_part_sale_costs_its_share_of_the_pool_and_shows_the_gain() {
        UUID buy = UUID.randomUUID();
        UUID sale = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(List.of(bought(buy, "10", "1000.00"), sold(sale, "4", "500.00")));

        assertThat(results.get(sale).cost()).isEqualByComparingTo("400.0000");
        assertThat(results.get(sale).gain()).isEqualByComparingTo("100.0000");
    }

    @Test
    void average_cost_blends_purchases_and_a_sale_does_not_change_the_average() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID sale = UUID.randomUUID();
        UUID rest = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(
                        List.of(
                                bought(first, "10", "1000.00"),
                                bought(second, "10", "2000.00"),
                                sold(sale, "5", "900.00"),
                                sold(rest, "15", "3000.00")));

        // 3000 over 20 units is 150 a unit.
        assertThat(results.get(sale).cost()).isEqualByComparingTo("750.0000");
        assertThat(results.get(sale).gain()).isEqualByComparingTo("150.0000");
        // The rest is what is left of the pool: 2250 for 15 units, at the same 150 a unit.
        assertThat(results.get(rest).cost()).isEqualByComparingTo("2250.0000");
        assertThat(results.get(rest).gain()).isEqualByComparingTo("750.0000");
    }

    @Test
    void selling_everything_takes_the_whole_pool_with_no_rounding_left_over() {
        UUID buy = UUID.randomUUID();
        UUID one = UUID.randomUUID();
        UUID two = UUID.randomUUID();
        UUID three = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(
                        List.of(
                                bought(buy, "3", "100.00"),
                                sold(one, "1", "40.00"),
                                sold(two, "1", "40.00"),
                                sold(three, "1", "40.00")));

        BigDecimal cost =
                results.get(one).cost().add(results.get(two).cost()).add(results.get(three).cost());
        assertThat(cost).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_loss_is_negative() {
        UUID buy = UUID.randomUUID();
        UUID sale = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(List.of(bought(buy, "2", "1000.00"), sold(sale, "2", "800.00")));

        assertThat(results.get(sale).gain()).isEqualByComparingTo("-200.0000");
    }

    @Test
    void an_unpriced_purchase_makes_every_later_sale_unknown() {
        UUID opening = UUID.randomUUID();
        UUID priced = UUID.randomUUID();
        UUID sale = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(
                        List.of(
                                bought(opening, "5", null),
                                bought(priced, "5", "500.00"),
                                sold(sale, "2", "300.00")));

        assertThat(results).isEmpty();
    }

    @Test
    void emptying_the_pool_starts_a_known_one_again() {
        UUID opening = UUID.randomUUID();
        UUID firstSale = UUID.randomUUID();
        UUID priced = UUID.randomUUID();
        UUID secondSale = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(
                        List.of(
                                bought(opening, "5", null),
                                sold(firstSale, "5", "600.00"),
                                bought(priced, "4", "400.00"),
                                sold(secondSale, "1", "150.00")));

        assertThat(results).doesNotContainKey(firstSale);
        assertThat(results.get(secondSale).cost()).isEqualByComparingTo("100.0000");
        assertThat(results.get(secondSale).gain()).isEqualByComparingTo("50.0000");
    }

    @Test
    void a_sale_with_no_price_has_a_cost_and_no_gain() {
        UUID buy = UUID.randomUUID();
        UUID sale = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(List.of(bought(buy, "4", "400.00"), sold(sale, "1", null)));

        assertThat(results.get(sale).cost()).isEqualByComparingTo("100.0000");
        assertThat(results.get(sale).gain()).isNull();
    }

    @Test
    void the_cost_of_an_uneven_share_is_rounded_once_half_even_to_four_decimals() {
        UUID buy = UUID.randomUUID();
        UUID sale = UUID.randomUUID();

        Map<UUID, Result> results =
                MetalCostBasis.of(List.of(bought(buy, "3", "100.00"), sold(sale, "1", "50.00")));

        assertThat(results.get(sale).cost()).isEqualByComparingTo("33.3333");
        assertThat(results.get(sale).cost().scale()).isEqualTo(4);
    }
}
