package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CardCashBackTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ROW = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000099");

    @Test
    void cashBackThatWroteItsRowOwnsItAndFiledNoBankRow() {
        CardCashBack cashBack = CardCashBack.recorded(HOUSEHOLD, CARD, ROW);

        assertThat(cashBack.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(cashBack.cardAccountId()).isEqualTo(CARD);
        assertThat(cashBack.transactionId()).isEqualTo(ROW);
        assertThat(cashBack.recordedTransaction()).isTrue();
        assertThat(cashBack.filedBankRow()).isFalse();
    }

    @Test
    void cashBackThatUsedAFiledBankRowDoesNotOwnIt() {
        CardCashBack cashBack = CardCashBack.linked(HOUSEHOLD, CARD, ROW, true);

        assertThat(cashBack.recordedTransaction()).isFalse();
        assertThat(cashBack.filedBankRow()).isTrue();
        assertThat(cashBack.transactionId()).isEqualTo(ROW);
    }

    @Test
    void cashBackThatUsedABankRowAsItWasFiledNothing() {
        CardCashBack cashBack = CardCashBack.linked(HOUSEHOLD, CARD, ROW, false);

        assertThat(cashBack.recordedTransaction()).isFalse();
        assertThat(cashBack.filedBankRow()).isFalse();
    }

    @Test
    void cashBackNeedsAHouseholdACardAndARow() {
        assertThatNullPointerException()
                .isThrownBy(() -> CardCashBack.recorded(null, CARD, ROW))
                .withMessage("householdId");
        assertThatNullPointerException()
                .isThrownBy(() -> CardCashBack.linked(HOUSEHOLD, null, ROW, false))
                .withMessage("cardAccountId");
        assertThatNullPointerException()
                .isThrownBy(() -> CardCashBack.recorded(HOUSEHOLD, CARD, null))
                .withMessage("transactionId");
    }

    @Test
    void twoCashBacksAreEqualWhenTheyShareAnId() {
        CardCashBack one = Ids.withId(CardCashBack.recorded(HOUSEHOLD, CARD, ROW), ID);
        CardCashBack same = Ids.withId(CardCashBack.linked(HOUSEHOLD, CARD, ROW, true), ID);
        CardCashBack other = Ids.withId(CardCashBack.recorded(HOUSEHOLD, CARD, ROW));

        assertThat(one).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(other);
        assertThat(one.id()).isEqualTo(ID);
    }

    @Test
    void unsavedCashBacksAreEqualOnlyToThemselves() {
        CardCashBack unsaved = CardCashBack.recorded(HOUSEHOLD, CARD, ROW);
        CardCashBack another = CardCashBack.recorded(HOUSEHOLD, CARD, ROW);

        assertThat(unsaved).isEqualTo(unsaved).isNotEqualTo(another).isNotEqualTo("cash back");
    }

    @Test
    void printsOnlyItsIdAndCard() {
        CardCashBack cashBack = Ids.withId(CardCashBack.recorded(HOUSEHOLD, CARD, ROW), ID);

        assertThat(cashBack).hasToString("CardCashBack[id=" + ID + ", cardAccountId=" + CARD + "]");
    }
}
