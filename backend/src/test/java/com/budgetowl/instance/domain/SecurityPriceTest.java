package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class SecurityPriceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 8, 20);

    @Test
    void one_key_per_symbol_per_day() {
        SecurityPrice.Key vti = new SecurityPrice.Key("VTI", DAY);

        assertThat(vti)
                .isEqualTo(vti)
                .isEqualTo(new SecurityPrice.Key("VTI", DAY))
                .hasSameHashCodeAs(new SecurityPrice.Key("VTI", DAY))
                .isNotEqualTo(new SecurityPrice.Key("VXUS", DAY))
                .isNotEqualTo(new SecurityPrice.Key("VTI", DAY.plusDays(1)))
                .isNotEqualTo("VTI");
    }
}
