package com.budgetowl.checkin.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChargeRuleTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID PAYEE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID RENT = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final UUID COUNCIL_TAX = UUID.fromString("00000000-0000-0000-0000-00000000000e");
    private static final UUID ADA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID GRACE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000099");

    @Test
    void aChargeRuleMapsAPayeeAndAccountToABill() {
        ChargeRule rule = ChargeRule.of(HOUSEHOLD, PAYEE, ACCOUNT, RENT, ADA);

        assertThat(rule.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(rule.payeeId()).isEqualTo(PAYEE);
        assertThat(rule.accountId()).isEqualTo(ACCOUNT);
        assertThat(rule.billId()).isEqualTo(RENT);
        assertThat(rule.createdBy()).isEqualTo(ADA);
    }

    @Test
    void aChargeRuleNeedsEveryId() {
        assertThatNullPointerException()
                .isThrownBy(() -> ChargeRule.of(null, PAYEE, ACCOUNT, RENT, ADA))
                .withMessage("householdId");
        assertThatNullPointerException()
                .isThrownBy(() -> ChargeRule.of(HOUSEHOLD, null, ACCOUNT, RENT, ADA))
                .withMessage("payeeId");
        assertThatNullPointerException()
                .isThrownBy(() -> ChargeRule.of(HOUSEHOLD, PAYEE, null, RENT, ADA))
                .withMessage("accountId");
        assertThatNullPointerException()
                .isThrownBy(() -> ChargeRule.of(HOUSEHOLD, PAYEE, ACCOUNT, null, ADA))
                .withMessage("billId");
    }

    @Test
    void remappingPointsTheRuleAtAnotherBillAndRecordsWhoDidIt() {
        ChargeRule rule = ChargeRule.of(HOUSEHOLD, PAYEE, ACCOUNT, RENT, ADA);

        rule.mapTo(COUNCIL_TAX, GRACE);

        assertThat(rule.billId()).isEqualTo(COUNCIL_TAX);
        assertThat(rule.createdBy()).isEqualTo(GRACE);
        assertThat(rule.payeeId()).isEqualTo(PAYEE);
    }

    @Test
    void printsOnlyItsId() {
        ChargeRule rule = Ids.withId(ChargeRule.of(HOUSEHOLD, PAYEE, ACCOUNT, RENT, ADA), ID);

        assertThat(rule).hasToString("ChargeRule[id=" + ID + "]");
        assertThat(rule.id()).isEqualTo(ID);
    }
}
