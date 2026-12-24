package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Usage of a credit limit: the arithmetic every surface shares (#64, #31). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CreditUsageTest {

    private static Money usd(String amount) {
        return Money.of(amount, "USD");
    }

    @Test
    void usage_is_owed_over_limit_and_available_is_what_is_left() {
        CreditUsage usage =
                CreditUsage.of(usd("1725.00"), usd("5000.00"), UsageThresholds.DEFAULTS);

        assertThat(usage.utilization()).isEqualByComparingTo("0.3450");
        assertThat(usage.utilization().scale()).isEqualTo(4);
        assertThat(usage.available().amount()).isEqualByComparingTo("3275.00");
        assertThat(usage.level()).isEqualTo(UsageLevel.NOTE);
        assertThat(usage.levelPercent()).isEqualTo(30);
    }

    @Test
    void over_the_limit_is_high_and_available_goes_below_zero() {
        CreditUsage usage =
                CreditUsage.of(usd("5100.00"), usd("5000.00"), UsageThresholds.DEFAULTS);

        assertThat(usage.utilization()).isEqualByComparingTo("1.0200");
        assertThat(usage.available().amount()).isEqualByComparingTo("-100.00");
        assertThat(usage.level()).isEqualTo(UsageLevel.HIGH);
        assertThat(usage.levelPercent()).isEqualTo(90);
    }

    @Test
    void a_card_in_credit_uses_nothing_and_has_more_than_its_limit_available() {
        CreditUsage usage = CreditUsage.of(usd("-20.00"), usd("500.00"), UsageThresholds.DEFAULTS);

        assertThat(usage.utilization()).isEqualByComparingTo("0");
        assertThat(usage.available().amount()).isEqualByComparingTo("520.00");
        assertThat(usage.level()).isEqualTo(UsageLevel.NONE);
        assertThat(usage.levelPercent()).isNull();
    }

    @Test
    void usage_is_never_worked_out_across_two_currencies() {
        assertThatThrownBy(
                        () ->
                                CreditUsage.of(
                                        usd("10"),
                                        Money.of("500", "GBP"),
                                        UsageThresholds.DEFAULTS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_limit_of_zero_is_not_a_limit() {
        assertThatThrownBy(() -> CreditUsage.of(usd("10"), usd("0"), UsageThresholds.DEFAULTS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void the_ratio_is_rounded_half_even_to_four_places() {
        // 1 / 3 = 0.33333…
        assertThat(CreditUsage.of(usd("1"), usd("3"), UsageThresholds.DEFAULTS).utilization())
                .isEqualTo(new BigDecimal("0.3333"));
    }
}
