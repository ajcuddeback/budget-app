package com.budgetowl.bill.domain;

import static com.budgetowl.bill.domain.BillFixtures.bill;
import static com.budgetowl.bill.domain.BillFixtures.household;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BillOccurrenceTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);
    private static final LocalDate DUE = LocalDate.of(2026, 8, 1);

    @Test
    void anOccurrenceCopiesTheFiguresInRatherThanPointingAtTheBill() {
        Bill rent = bill(household(), "1200.00", Recurrence.monthly(1));

        BillOccurrence occurrence = occurrence(rent, "1200.00");

        assertThat(occurrence.householdId()).isEqualTo(rent.householdId());
        assertThat(occurrence.billId()).isEqualTo(rent.id());
        assertThat(occurrence.period()).isEqualTo(AUGUST);
        assertThat(occurrence.dueDate()).isEqualTo(DUE);
        assertThat(occurrence.status()).isEqualTo(OccurrenceStatus.DUE);
        assertThat(occurrence.statusSource()).isEqualTo(StatusSource.MANUAL);

        // The point of copying: changing the bill does not rewrite a month already answered.
        rent.expect(Money.of("1300.00", "GBP"), GBP);
        assertThat(occurrence.expectedAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    void overdueIsDerivedFromTheDateAndTheStatusAndIsNeverStored() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "50.00", Recurrence.monthly(1)), "50.00");

        assertThat(occurrence.isOverdue(DUE.plusDays(1))).isTrue();
        assertThat(occurrence.isOverdue(DUE)).isFalse();
        assertThat(occurrence.isOverdue(DUE.minusDays(1))).isFalse();

        // Paid is not overdue however long ago it was due — which is why there is no OVERDUE
        // status and nothing has to be swept.
        occurrence.markPaid(Money.of("50.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        assertThat(occurrence.isOverdue(DUE.plusYears(1))).isFalse();
    }

    @Test
    void thePaidFieldsAreClearedWheneverTheStatusStopsBeingPaid() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "50.00", Recurrence.monthly(1)), "50.00");
        occurrence.markPaid(
                Money.of("54.30", "GBP"), DUE, UUID.randomUUID(), true, StatusSource.MANUAL, GBP);

        assertThat(occurrence.actualAmount()).isPresent();
        assertThat(occurrence.transactionId()).isPresent();
        assertThat(occurrence.recordedTransaction()).isTrue();

        occurrence.markSkipped();

        // ck_bill_occurrences_paid_fields says the same thing. A SKIPPED row carrying an actual
        // amount would make "what did we really pay this month" quietly wrong.
        assertThat(occurrence.status()).isEqualTo(OccurrenceStatus.SKIPPED);
        assertThat(occurrence.actualAmount()).isEmpty();
        assertThat(occurrence.paidDate()).isEmpty();
        assertThat(occurrence.transactionId()).isEmpty();
        assertThat(occurrence.recordedTransaction()).isFalse();

        occurrence.markPaid(Money.of("54.30", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        occurrence.markDue();
        assertThat(occurrence.actualAmount()).isEmpty();
    }

    @Test
    void aPaidAmountMayDifferFromTheBudgetedOneButNotInCurrencyAndNotBelowZero() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "120.00", Recurrence.monthly(1)), "120.00");

        occurrence.markPaid(Money.of("134.10", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        // Keeping both is the whole reason the column exists (ADR-0025).
        assertThat(occurrence.expectedAmount()).isEqualByComparingTo("120.00");
        assertThat(occurrence.actualAmount().orElseThrow()).isEqualByComparingTo("134.10");

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                occurrence.markPaid(
                                        Money.of("1.00", "EUR"),
                                        DUE,
                                        null,
                                        false,
                                        StatusSource.MANUAL,
                                        GBP));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                occurrence.markPaid(
                                        Money.of(new java.math.BigDecimal("-1.00"), GBP),
                                        DUE,
                                        null,
                                        false,
                                        StatusSource.MANUAL,
                                        GBP));
    }

    @Test
    void aPaidOccurrenceWithNoTransactionIsFilledInAndStaysPaidAsItWas() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        occurrence.markPaid(Money.of("42.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        UUID transaction = UUID.randomUUID();
        assertThat(occurrence.isPaidWithoutTransaction()).isTrue();

        occurrence.fillTransaction(Money.of("45.00", "GBP"), transaction, GBP);

        assertThat(occurrence.status()).isEqualTo(OccurrenceStatus.PAID);
        assertThat(occurrence.statusSource()).isEqualTo(StatusSource.MANUAL);
        assertThat(occurrence.paidDate()).contains(DUE);
        assertThat(occurrence.actualAmount())
                .hasValueSatisfying(a -> assertThat(a).isEqualByComparingTo("45.00"));
        assertThat(occurrence.transactionId()).contains(transaction);
        assertThat(occurrence.recordedTransaction()).as("linked, never owned").isFalse();
        assertThat(occurrence.isPaidWithoutTransaction()).isFalse();
    }

    @Test
    void onlyAPaidOccurrenceWithNoTransactionCanBeFilled() {
        BillOccurrence due = occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        BillOccurrence linked =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        linked.markPaid(
                Money.of("42.00", "GBP"), DUE, UUID.randomUUID(), false, StatusSource.MANUAL, GBP);
        BillOccurrence byCard =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        byCard.paidByCardPayment(Money.of("42.00", "GBP"), DUE, UUID.randomUUID(), GBP);

        assertThat(due.isPaidWithoutTransaction()).isFalse();
        assertThat(linked.isPaidWithoutTransaction()).isFalse();
        assertThat(byCard.isPaidWithoutTransaction())
                .as("a card payment is the record of a card-paid bill")
                .isFalse();
        Money forty = Money.of("42.00", "GBP");
        UUID id = UUID.randomUUID();
        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(() -> due.fillTransaction(forty, id, GBP));
        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(() -> linked.fillTransaction(forty, id, GBP));
        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(() -> byCard.fillTransaction(forty, id, GBP));
    }

    @Test
    void unfillingPutsItBackPaidWithNoTransactionAtItsOldAmount() {
        // #163: Undo of a statement name's mark removes only what the mark did (ADR-0045).
        BillOccurrence occurrence =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        occurrence.markPaid(Money.of("40.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        occurrence.fillTransaction(Money.of("45.00", "GBP"), UUID.randomUUID(), GBP);

        occurrence.unfill(new java.math.BigDecimal("40.00"));

        assertThat(occurrence.isPaidWithoutTransaction()).isTrue();
        assertThat(occurrence.statusSource()).isEqualTo(StatusSource.MANUAL);
        assertThat(occurrence.paidDate()).contains(DUE);
        assertThat(occurrence.actualAmount())
                .hasValueSatisfying(a -> assertThat(a).isEqualByComparingTo("40.00"));
    }

    @Test
    void onlyAPaidOccurrenceWithALinkedRowIsUnfilledAndNeverToANegativeAmount() {
        BillOccurrence due = occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        BillOccurrence bare =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        bare.markPaid(Money.of("42.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        BillOccurrence recorded =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        recorded.markPaid(
                Money.of("42.00", "GBP"), DUE, UUID.randomUUID(), true, StatusSource.MANUAL, GBP);
        BillOccurrence linked =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        linked.markPaid(
                Money.of("42.00", "GBP"), DUE, UUID.randomUUID(), false, StatusSource.MANUAL, GBP);
        java.math.BigDecimal forty = new java.math.BigDecimal("40.00");

        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(() -> due.unfill(forty));
        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(() -> bare.unfill(forty));
        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(() -> recorded.unfill(forty));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> linked.unfill(new java.math.BigDecimal("-1")));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> linked.unfill(null));
        linked.unfill(java.math.BigDecimal.ZERO);
        assertThat(linked.isPaidWithoutTransaction()).isTrue();
    }

    @Test
    void aFilledOccurrenceKeepsItsPaymentWhenItsTransactionIsDeleted() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        occurrence.markPaid(Money.of("42.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);
        occurrence.fillTransaction(Money.of("42.00", "GBP"), UUID.randomUUID(), GBP);

        occurrence.transactionRemoved();

        assertThat(occurrence.status()).isEqualTo(OccurrenceStatus.PAID);
        assertThat(occurrence.isPaidWithoutTransaction()).isTrue();
    }

    @Test
    void aPaidOccurrenceFollowsItsRowToTheBanksDate() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        occurrence.markPaid(Money.of("42.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);

        occurrence.paidOnBankDate(DUE.plusDays(2));

        assertThat(occurrence.paidDate()).contains(DUE.plusDays(2));
    }

    @Test
    void anUnpaidOccurrenceTakesNoPaidDateFromTheBank() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");

        occurrence.paidOnBankDate(DUE.plusDays(2));

        assertThat(occurrence.paidDate()).isEmpty();
        assertThat(occurrence.status()).isEqualTo(OccurrenceStatus.DUE);
    }

    @Test
    void aPaidOccurrenceRefusesToLoseItsPaidDate() {
        BillOccurrence occurrence =
                occurrence(bill(household(), "42.00", Recurrence.monthly(1)), "42.00");
        occurrence.markPaid(Money.of("42.00", "GBP"), DUE, null, false, StatusSource.MANUAL, GBP);

        assertThatNullPointerException().isThrownBy(() -> occurrence.paidOnBankDate(null));
        assertThat(occurrence.paidDate()).contains(DUE);
    }

    static BillOccurrence occurrence(Bill bill, String expected) {
        return BillOccurrence.recordedFor(bill, AUGUST, DUE, Money.of(expected, "GBP"));
    }
}
