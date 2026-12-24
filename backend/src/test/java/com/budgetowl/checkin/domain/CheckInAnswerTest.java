package com.budgetowl.checkin.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CheckInAnswerTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID CHECK_IN = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ROW = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID BILL = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final UUID CATEGORY = UUID.fromString("00000000-0000-0000-0000-00000000000e");
    private static final UUID GOAL = UUID.fromString("00000000-0000-0000-0000-00000000000f");
    private static final UUID DEBT = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID ADA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000099");
    private static final LocalDate DUE = LocalDate.of(2026, 2, 27);
    private static final BigDecimal SURPLUS = new BigDecimal("63.00");

    @Test
    void anAnswerAboutATransactionBelongsToItsCheckInAndNamesTheRow() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW);

        assertThat(answer.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(answer.checkInId()).isEqualTo(CHECK_IN);
        assertThat(answer.itemKind()).isEqualTo(ItemKind.CATEGORIZE);
        assertThat(answer.transactionId()).contains(ROW);
        assertThat(answer.billId()).isEmpty();
        assertThat(answer.choice()).isNull();
        assertThat(answer.isByRule()).isFalse();
    }

    @Test
    void eachTransactionKindIssuesItsOwnKey() {
        assertThat(
                        CheckInAnswer.aboutTransaction(checkIn(), ItemKind.UNUSUAL_CHARGE, ROW)
                                .itemKey())
                .isEqualTo("odd." + ROW);
        assertThat(CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW).itemKey())
                .isEqualTo("cat." + ROW);
        assertThat(CheckInAnswer.aboutTransaction(checkIn(), ItemKind.BILL_CHARGE, ROW).itemKey())
                .isEqualTo("chg." + ROW);
    }

    @Test
    void anOverdueBillOrTheAllocationIsNotAboutATransaction() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                CheckInAnswer.aboutTransaction(
                                        checkIn(), ItemKind.OVERDUE_BILL, ROW));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> CheckInAnswer.aboutTransaction(checkIn(), ItemKind.ALLOCATION, ROW));
    }

    @Test
    void anAnswerNeedsACheckInAndItsSubject() {
        assertThatNullPointerException()
                .isThrownBy(() -> CheckInAnswer.aboutTransaction(null, ItemKind.CATEGORIZE, ROW));
        assertThatNullPointerException()
                .isThrownBy(
                        () -> CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, null));
        assertThatNullPointerException()
                .isThrownBy(() -> CheckInAnswer.aboutTransaction(checkIn(), null, ROW));
        assertThatNullPointerException()
                .isThrownBy(() -> CheckInAnswer.aboutOccurrence(checkIn(), null, DUE));
        assertThatNullPointerException()
                .isThrownBy(() -> CheckInAnswer.aboutOccurrence(checkIn(), BILL, null));
    }

    @Test
    void anAnswerAboutAnOverdueOccurrenceNamesTheBillAndTheDate() {
        CheckInAnswer answer = CheckInAnswer.aboutOccurrence(checkIn(), BILL, DUE);

        assertThat(answer.itemKind()).isEqualTo(ItemKind.OVERDUE_BILL);
        assertThat(answer.billId()).contains(BILL);
        assertThat(answer.dueDate()).contains(DUE);
        assertThat(answer.transactionId()).isEmpty();
        assertThat(answer.itemKey()).isEqualTo("bill." + BILL + ".2026-02-27");
    }

    @Test
    void theAllocationAnswerHasTheOneFixedKey() {
        CheckInAnswer answer = CheckInAnswer.aboutAllocation(checkIn());

        assertThat(answer.itemKind()).isEqualTo(ItemKind.ALLOCATION);
        assertThat(answer.itemKey()).isEqualTo("alloc");
        assertThat(answer.checkInId()).isEqualTo(CHECK_IN);
    }

    @Test
    void recordingACategoryKeepsTheChoiceTheCategoryAndWhoAnsweredAgainstWhichVersion() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW);

        answer.record(AnswerChoice.CATEGORY, AnswerShape.category(CATEGORY, true), 3L, ADA);

        assertThat(answer.choice()).isEqualTo(AnswerChoice.CATEGORY);
        assertThat(answer.categoryId()).contains(CATEGORY);
        assertThat(answer.remember()).isTrue();
        assertThat(answer.subjectVersion()).contains(3L);
        assertThat(answer.answeredBy()).contains(ADA);
    }

    @Test
    void aChoiceTheKindDoesNotTakeIsRefusedAndNothingIsRecorded() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW);

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> answer.record(AnswerChoice.MARK_PAID, AnswerShape.none(), 1L, ADA))
                .withMessageContaining("does not answer");
        assertThat(answer.choice()).isNull();
        assertThat(answer.answeredBy()).isEmpty();
    }

    @Test
    void aShapeTheChoiceCannotCarryIsRefusedAndNothingIsRecorded() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW);

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> answer.record(AnswerChoice.CATEGORY, AnswerShape.none(), 1L, ADA));
        assertThat(answer.choice()).isNull();
    }

    @Test
    void recordingNeedsAChoiceAndAShape() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW);

        assertThatNullPointerException()
                .isThrownBy(() -> answer.record(null, AnswerShape.none(), 1L, ADA));
        assertThatNullPointerException()
                .isThrownBy(() -> answer.record(AnswerChoice.LEAVE, null, 1L, ADA));
    }

    @Test
    void markingAnOverdueBillPaidKeepsItsBillAndDateAndRecordsHowItWasPaid() {
        CheckInAnswer answer = CheckInAnswer.aboutOccurrence(checkIn(), BILL, DUE);

        answer.record(AnswerChoice.MARK_PAID, AnswerShape.markPaid(true, ACCOUNT, null), 7L, ADA);

        assertThat(answer.billId()).contains(BILL);
        assertThat(answer.dueDate()).contains(DUE);
        assertThat(answer.paidFromAccountId()).contains(ACCOUNT);
        assertThat(answer.linkedTransactionId()).isEmpty();
        assertThat(answer.recordDebtPayment()).isTrue();
    }

    @Test
    void markingAnOverdueBillPaidByAnExistingRowLinksIt() {
        CheckInAnswer answer = CheckInAnswer.aboutOccurrence(checkIn(), BILL, DUE);

        answer.record(AnswerChoice.MARK_PAID, AnswerShape.markPaid(false, null, ROW), 7L, ADA);

        assertThat(answer.linkedTransactionId()).contains(ROW);
        assertThat(answer.paidFromAccountId()).isEmpty();
        assertThat(answer.recordDebtPayment()).isFalse();
    }

    @Test
    void attachingAChargeTargetsTheBillAndDateItPays() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.BILL_CHARGE, ROW);

        answer.record(AnswerChoice.ATTACH, AnswerShape.target(BILL, DUE, true, true), 2L, ADA);

        assertThat(answer.billId()).contains(BILL);
        assertThat(answer.dueDate()).contains(DUE);
        assertThat(answer.remember()).isTrue();
        assertThat(answer.recordDebtPayment()).isTrue();
    }

    @Test
    void aNewAnswerReplacesWhatTheRowSaidBefore() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.BILL_CHARGE, ROW);
        answer.record(AnswerChoice.ATTACH, AnswerShape.target(BILL, DUE, true, true), 2L, ADA);

        answer.record(AnswerChoice.LEAVE, AnswerShape.none(), null, null);

        assertThat(answer.choice()).isEqualTo(AnswerChoice.LEAVE);
        assertThat(answer.billId()).isEmpty();
        assertThat(answer.dueDate()).isEmpty();
        assertThat(answer.remember()).isFalse();
        assertThat(answer.recordDebtPayment()).isFalse();
        assertThat(answer.subjectVersion()).isEmpty();
        assertThat(answer.answeredBy()).isEmpty();
        assertThat(answer.transactionId()).contains(ROW);
    }

    @Test
    void aSurplusToAGoalNamesTheGoalTheAmountAndTheAccountItComesFrom() {
        CheckInAnswer answer = CheckInAnswer.aboutAllocation(checkIn());

        answer.record(
                AnswerChoice.GOAL, AnswerShape.allocation(GOAL, null, SURPLUS, ACCOUNT), 1L, ADA);

        assertThat(answer.goalId()).contains(GOAL);
        assertThat(answer.debtId()).isEmpty();
        assertThat(answer.amount())
                .hasValueSatisfying(a -> assertThat(a).isEqualByComparingTo("63.00"));
        assertThat(answer.accountId()).contains(ACCOUNT);
    }

    @Test
    void aSurplusToADebtNamesTheDebt() {
        CheckInAnswer answer = CheckInAnswer.aboutAllocation(checkIn());

        answer.record(AnswerChoice.DEBT, AnswerShape.allocation(null, DEBT, SURPLUS), 1L, ADA);

        assertThat(answer.debtId()).contains(DEBT);
        assertThat(answer.goalId()).isEmpty();
        assertThat(answer.accountId()).isEmpty();
    }

    @Test
    void aRulesPreAnswerIsMarkedAsOne() {
        CheckInAnswer answer = CheckInAnswer.aboutTransaction(checkIn(), ItemKind.CATEGORIZE, ROW);

        answer.suppliedByRule();

        assertThat(answer.isByRule()).isTrue();
    }

    @Test
    void printsIdsAndKindsButNoAmountOrCategory() {
        CheckInAnswer answer = Ids.withId(CheckInAnswer.aboutAllocation(checkIn()), ID);
        answer.record(AnswerChoice.DEBT, AnswerShape.allocation(null, DEBT, SURPLUS), 1L, ADA);

        assertThat(answer)
                .hasToString("CheckInAnswer[id=" + ID + ", kind=ALLOCATION, choice=DEBT]");
        assertThat(answer.id()).isEqualTo(ID);
    }

    private static CheckIn checkIn() {
        Household household =
                Ids.withId(
                        Household.named("Ada and Grace", Currency.getInstance("GBP")), HOUSEHOLD);
        LocalDate monday = LocalDate.of(2026, 3, 2);
        return Ids.withId(
                CheckIn.start(
                        household,
                        IsoWeek.startingOn(monday),
                        monday,
                        ADA,
                        Instant.parse("2026-03-08T18:00:00Z")),
                CHECK_IN);
    }
}
