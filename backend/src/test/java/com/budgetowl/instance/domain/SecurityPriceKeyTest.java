package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * The key Hibernate uses to tell one stored quote from another. If two keys for the same ticker and
 * day were unequal, a refresh would insert a second price for that day instead of replacing the
 * first, and the investment would be valued twice.
 */
class SecurityPriceKeyTest {

    private static final LocalDate DAY = LocalDate.of(2026, 8, 20);

    @Test
    void one_key_per_ticker_per_day() {
        SecurityPrice.Key vti = new SecurityPrice.Key("VTI", DAY);

        assertThat(vti)
                .isEqualTo(vti)
                .isEqualTo(new SecurityPrice.Key("VTI", DAY))
                .hasSameHashCodeAs(new SecurityPrice.Key("VTI", DAY))
                .isNotEqualTo(new SecurityPrice.Key("VXUS", DAY))
                .isNotEqualTo(new SecurityPrice.Key("VTI", DAY.plusDays(1)))
                .isNotEqualTo("VTI");
        assertThat(vti.symbol()).isEqualTo("VTI");
        assertThat(vti.day()).isEqualTo(DAY);
    }
}
