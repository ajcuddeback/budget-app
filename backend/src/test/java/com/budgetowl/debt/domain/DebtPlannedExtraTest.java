package com.budgetowl.debt.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DebtPlannedExtraTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID VISA = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID LOAN = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000099");
    private static final YearMonth MAY = YearMonth.of(2027, 5);

    @Test
    void aPlannedExtraIsForADebtInAMonth() {
        DebtPlannedExtra extra = DebtPlannedExtra.of(HOUSEHOLD, VISA, MAY, gbp("250.00"), "bonus");

        assertThat(extra.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(extra.debtId()).contains(VISA);
        assertThat(extra.month()).isEqualTo(MAY);
        assertThat(extra.amount()).isEqualByComparingTo("250.00");
        assertThat(extra.note()).contains("bonus");
    }

    @Test
    void anExtraWithNoDebtLetsThePlanDecide() {
        DebtPlannedExtra extra = DebtPlannedExtra.of(HOUSEHOLD, null, MAY, gbp("250.00"), null);

        assertThat(extra.debtId()).isEmpty();
        assertThat(extra.note()).isEmpty();
    }

    @Test
    void anExtraNeedsAHouseholdAMonthAndAnAmount() {
        assertThatNullPointerException()
                .isThrownBy(() -> DebtPlannedExtra.of(null, VISA, MAY, gbp("1.00"), null))
                .withMessage("householdId");
        assertThatNullPointerException()
                .isThrownBy(() -> DebtPlannedExtra.of(HOUSEHOLD, VISA, null, gbp("1.00"), null))
                .withMessage("month");
        assertThatNullPointerException()
                .isThrownBy(() -> DebtPlannedExtra.of(HOUSEHOLD, VISA, MAY, null, null))
                .withMessage("amount");
    }

    @Test
    void anExtraIsAPositiveAmount() {
        DebtPlannedExtra extra = extra();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> extra.changeAmount(gbp("0.00")))
                .withMessageContaining("positive");
        assertThatIllegalArgumentException().isThrownBy(() -> extra.changeAmount(gbp("-1.00")));
        assertThat(extra.amount()).isEqualByComparingTo("250.00");
    }

    @Test
    void oneMinorUnitIsAnExtra() {
        DebtPlannedExtra extra = extra();

        extra.changeAmount(gbp("0.01"));

        assertThat(extra.amount()).isEqualByComparingTo("0.01");
    }

    @Test
    void anExtraMovesToAnotherDebtOrBackToThePlan() {
        DebtPlannedExtra extra = extra();

        extra.retarget(LOAN);
        assertThat(extra.debtId()).contains(LOAN);

        extra.retarget(null);
        assertThat(extra.debtId()).isEmpty();
    }

    @Test
    void reschedulingMovesItToAnotherMonth() {
        DebtPlannedExtra extra = extra();

        extra.reschedule(YearMonth.of(2027, 12));

        assertThat(extra.month()).isEqualTo(YearMonth.of(2027, 12));
    }

    @Test
    void aNoteIsStoredTrimmedAndABlankOneIsCleared() {
        DebtPlannedExtra extra = extra();

        extra.annotate("  tax refund  ");
        assertThat(extra.note()).contains("tax refund");

        extra.annotate("   ");
        assertThat(extra.note()).isEmpty();
    }

    @Test
    void aNoteMayBeFiveHundredCharactersAfterTrimmingButNoMore() {
        DebtPlannedExtra extra = extra();
        String longest = "n".repeat(DebtPlannedExtra.NOTE_MAX_LENGTH);

        extra.annotate(" " + longest + " ");
        assertThat(extra.note()).contains(longest);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> extra.annotate(longest + "n"))
                .withMessageContaining("500");
        assertThat(extra.note()).contains(longest);
    }

    @Test
    void printsIdsAndTheMonthButNeverTheAmountOrNote() {
        DebtPlannedExtra extra = Ids.withId(extra(), ID);

        assertThat(extra)
                .hasToString(
                        "DebtPlannedExtra[id=" + ID + ", debtId=" + VISA + ", month=2027-05-01]");
        assertThat(extra.id()).isEqualTo(ID);
    }

    private static DebtPlannedExtra extra() {
        return DebtPlannedExtra.of(HOUSEHOLD, VISA, MAY, gbp("250.00"), "bonus");
    }

    private static Money gbp(String amount) {
        return Money.of(amount, "GBP");
    }
}
