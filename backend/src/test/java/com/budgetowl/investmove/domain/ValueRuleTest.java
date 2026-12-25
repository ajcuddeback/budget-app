package com.budgetowl.investmove.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** ADR-0079: exactly one rule per investment, decided by how it is valued. */
class ValueRuleTest {

    @Test
    void a_bank_link_values_it_whatever_else_is_true() {
        assertThat(ValueRule.of(true, false)).isEqualTo(ValueRule.FROM_BANK);
        assertThat(ValueRule.of(true, true)).isEqualTo(ValueRule.FROM_BANK);
        assertThat(ValueRule.FROM_BANK.changesValue()).isFalse();
    }

    @Test
    void typed_by_hand_gets_a_value_entry() {
        assertThat(ValueRule.of(false, false)).isEqualTo(ValueRule.VALUE_ENTRY);
        assertThat(ValueRule.VALUE_ENTRY.changesValue()).isTrue();
    }

    @Test
    void valued_from_its_holdings_moves_its_cash_line() {
        assertThat(ValueRule.of(false, true)).isEqualTo(ValueRule.CASH_LINE);
        assertThat(ValueRule.CASH_LINE.changesValue()).isTrue();
    }
}
