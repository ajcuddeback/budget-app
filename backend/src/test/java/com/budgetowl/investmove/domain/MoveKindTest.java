package com.budgetowl.investmove.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoveKindTest {

    @Test
    void money_that_left_the_account_went_in_and_money_that_arrived_came_out() {
        assertThat(MoveKind.of(new BigDecimal("-0.01"))).isEqualTo(MoveKind.CONTRIBUTION);
        assertThat(MoveKind.of(new BigDecimal("500.00"))).isEqualTo(MoveKind.WITHDRAWAL);
    }

    @Test
    void a_row_of_nothing_moved_nothing() {
        assertThatThrownBy(() -> MoveKind.of(new BigDecimal("0.0000")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MoveKind.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_kind_fits_only_rows_going_its_way() {
        assertThat(MoveKind.CONTRIBUTION.fits(new BigDecimal("-5"))).isTrue();
        assertThat(MoveKind.CONTRIBUTION.fits(new BigDecimal("5"))).isFalse();
        assertThat(MoveKind.CONTRIBUTION.fits(BigDecimal.ZERO)).isFalse();
        assertThat(MoveKind.CONTRIBUTION.fits(null)).isFalse();
        assertThat(MoveKind.WITHDRAWAL.fits(new BigDecimal("5"))).isTrue();
        assertThat(MoveKind.WITHDRAWAL.fits(new BigDecimal("-5"))).isFalse();
    }

    @Test
    void into_the_investment_is_the_row_turned_round() {
        assertThat(MoveKind.intoInvestment(new BigDecimal("-500.00")))
                .isEqualByComparingTo("500.00");
        assertThat(MoveKind.intoInvestment(new BigDecimal("100.00")))
                .isEqualByComparingTo("-100.00");
    }
}
