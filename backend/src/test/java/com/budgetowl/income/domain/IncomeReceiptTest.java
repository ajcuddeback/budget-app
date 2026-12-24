package com.budgetowl.income.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IncomeReceiptTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID DEPOSIT = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final LocalDate PAY_DATE = LocalDate.of(2026, 3, 27);

    @Test
    void aReceiptTakesItsHouseholdAndIdentityFromItsSource() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        assertThat(receipt.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(receipt.incomeSourceId()).isEqualTo(SOURCE);
        assertThat(receipt.payDate()).isEqualTo(PAY_DATE);
    }

    @Test
    void aReceiptNeedsASourceAndAPayDate() {
        assertThatNullPointerException().isThrownBy(() -> IncomeReceipt.of(null, PAY_DATE));
        assertThatNullPointerException().isThrownBy(() -> IncomeReceipt.of(source(), null));
    }

    @Test
    void receivingWithADepositItWroteRecordsTheAmountAndTheDeposit() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        receipt.receive(gbp("2400.00"), DEPOSIT, true, GBP);

        assertThat(receipt.receivedAmount()).isEqualByComparingTo("2400.00");
        assertThat(receipt.transactionId()).contains(DEPOSIT);
        assertThat(receipt.recordedTransaction()).isTrue();
        assertThat(receipt.isFill()).isFalse();
    }

    @Test
    void receivingWithALinkedDepositDoesNotClaimToHaveWrittenIt() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        receipt.receive(gbp("2400.00"), DEPOSIT, false, GBP);

        assertThat(receipt.transactionId()).contains(DEPOSIT);
        assertThat(receipt.recordedTransaction()).isFalse();
    }

    @Test
    void receivingWithNoDepositLeavesNothingToUndo() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        receipt.receive(gbp("2400.00"), null, false, GBP);

        assertThat(receipt.transactionId()).isEmpty();
        assertThat(receipt.recordedTransaction()).isFalse();
    }

    @Test
    void aZeroAmountIsAReceivedPaycheck() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        receipt.receive(gbp("0.00"), null, false, GBP);

        assertThat(receipt.receivedAmount()).isEqualByComparingTo("0");
    }

    @Test
    void refusesANegativeAmountAndKeepsWhatWasThere() {
        IncomeReceipt receipt = received("2400.00");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> receipt.receive(gbp("-0.01"), null, false, GBP))
                .withMessageContaining("negative");
        assertThat(receipt.receivedAmount()).isEqualByComparingTo("2400.00");
    }

    @Test
    void refusesAnAmountOutsideTheBaseCurrency() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> receipt.receive(Money.of("10.00", "EUR"), null, false, GBP))
                .withMessageContaining("base currency");
        assertThat(receipt.receivedAmount()).isNull();
    }

    @Test
    void refusesARecordedDepositWithNoTransaction() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> receipt.receive(gbp("10.00"), null, true, GBP))
                .withMessageContaining("names its transaction");
        assertThat(receipt.receivedAmount()).isNull();
    }

    @Test
    void refusesAMissingAmount() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);

        assertThatNullPointerException().isThrownBy(() -> receipt.receive(null, null, false, GBP));
    }

    @Test
    void aDepositThatFilledAReceiptMakesItAFill() {
        IncomeReceipt receipt = received("2400.00");
        receipt.receive(gbp("2450.00"), DEPOSIT, false, GBP);

        receipt.filledFrom(new BigDecimal("2400.00"));

        assertThat(receipt.isFill()).isTrue();
    }

    @Test
    void unfillingPutsBackTheAmountItWasReceivedAtWithNoDeposit() {
        IncomeReceipt receipt = filled("2400.00", "2450.00");

        receipt.unfill();

        assertThat(receipt.receivedAmount()).isEqualByComparingTo("2400.00");
        assertThat(receipt.transactionId()).isEmpty();
        assertThat(receipt.recordedTransaction()).isFalse();
        assertThat(receipt.isFill()).isFalse();
    }

    @Test
    void reStatingAFilledReceiptLeavesNothingToPutBack() {
        IncomeReceipt receipt = filled("2400.00", "2450.00");

        receipt.receive(gbp("2500.00"), DEPOSIT, false, GBP);

        assertThat(receipt.isFill()).isFalse();
        assertThatIllegalStateException().isThrownBy(receipt::unfill);
        assertThat(receipt.receivedAmount()).isEqualByComparingTo("2500.00");
    }

    @Test
    void onlyALinkedDepositFillsAReceipt() {
        IncomeReceipt withNoDeposit = received("2400.00");
        IncomeReceipt withItsOwnDeposit = IncomeReceipt.of(source(), PAY_DATE);
        withItsOwnDeposit.receive(gbp("2400.00"), DEPOSIT, true, GBP);

        assertThatIllegalStateException()
                .isThrownBy(() -> withNoDeposit.filledFrom(BigDecimal.TEN));
        assertThatIllegalStateException()
                .isThrownBy(() -> withItsOwnDeposit.filledFrom(BigDecimal.TEN));
        assertThat(withNoDeposit.isFill()).isFalse();
        assertThat(withItsOwnDeposit.isFill()).isFalse();
    }

    @Test
    void aFillRemembersTheAmountItWasReceivedAt() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);
        receipt.receive(gbp("2450.00"), DEPOSIT, false, GBP);

        assertThatNullPointerException().isThrownBy(() -> receipt.filledFrom(null));
        assertThat(receipt.isFill()).isFalse();
    }

    @Test
    void aReceiptThatWasNeverFilledCannotBePutBack() {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);
        receipt.receive(gbp("2450.00"), DEPOSIT, false, GBP);

        assertThatIllegalStateException().isThrownBy(receipt::unfill);
        assertThat(receipt.transactionId()).contains(DEPOSIT);
    }

    private static IncomeReceipt received(String amount) {
        IncomeReceipt receipt = IncomeReceipt.of(source(), PAY_DATE);
        receipt.receive(gbp(amount), null, false, GBP);
        return receipt;
    }

    private static IncomeReceipt filled(String before, String deposit) {
        IncomeReceipt receipt = received(before);
        receipt.receive(gbp(deposit), DEPOSIT, false, GBP);
        receipt.filledFrom(new BigDecimal(before));
        return receipt;
    }

    private static Money gbp(String amount) {
        return Money.of(amount, "GBP");
    }

    private static IncomeSource source() {
        Household household = Ids.withId(Household.named("Ada and Grace", GBP), HOUSEHOLD);
        return Ids.withId(
                IncomeSource.of(household, "Salary", gbp("2400.00"), Recurrence.monthly(27), GBP),
                SOURCE);
    }
}
