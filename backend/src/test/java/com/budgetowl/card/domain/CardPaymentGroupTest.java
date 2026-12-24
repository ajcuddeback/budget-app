package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CardPaymentGroupTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID CURRENT = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000099");
    private static final LocalDate PAID_ON = LocalDate.of(2026, 4, 3);

    @Test
    void aLumpSumBelongsToItsHouseholdAndTotalsWhatItPays() {
        CardPaymentGroup group = group("612.40");

        assertThat(group.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(group.total()).isEqualByComparingTo("612.40");
        assertThat(group.externalId()).isEmpty();
    }

    @Test
    void aLumpSumNeedsAHouseholdAnAccountADateAndATotal() {
        Money total = Money.of("1.00", "GBP");

        assertThatNullPointerException()
                .isThrownBy(() -> CardPaymentGroup.of(null, CURRENT, PAID_ON, total))
                .withMessage("householdId");
        assertThatNullPointerException()
                .isThrownBy(() -> CardPaymentGroup.of(HOUSEHOLD, null, PAID_ON, total))
                .withMessage("fromAccountId");
        assertThatNullPointerException()
                .isThrownBy(() -> CardPaymentGroup.of(HOUSEHOLD, CURRENT, null, total))
                .withMessage("date");
        assertThatNullPointerException()
                .isThrownBy(() -> CardPaymentGroup.of(HOUSEHOLD, CURRENT, PAID_ON, null))
                .withMessage("total");
    }

    @Test
    void anImportRemembersTheBankLineItMatched() {
        CardPaymentGroup group = group("612.40");

        group.importedAs("ofx-991");

        assertThat(group.externalId()).contains("ofx-991");
    }

    @Test
    void theTotalFollowsWhatIsStillInTheGroup() {
        CardPaymentGroup group = group("612.40");

        group.totalling(new BigDecimal("0.01"));

        assertThat(group.total()).isEqualByComparingTo("0.01");
    }

    @Test
    void aGroupThatWouldPayNothingIsRefused() {
        CardPaymentGroup group = group("612.40");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> group.totalling(BigDecimal.ZERO))
                .withMessageContaining("pays nothing");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> group.totalling(new BigDecimal("-1.00")));
        assertThatNullPointerException().isThrownBy(() -> group.totalling(null));
        assertThat(group.total()).isEqualByComparingTo("612.40");
    }

    @Test
    void printsOnlyItsId() {
        CardPaymentGroup group = Ids.withId(group("612.40"), ID);

        assertThat(group).hasToString("CardPaymentGroup[id=" + ID + "]");
        assertThat(group.id()).isEqualTo(ID);
    }

    private static CardPaymentGroup group(String total) {
        return CardPaymentGroup.of(HOUSEHOLD, CURRENT, PAID_ON, Money.of(total, "GBP"));
    }
}
