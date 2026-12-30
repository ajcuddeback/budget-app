package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.notify.domain.NotificationEvent;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class NotificationContentTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static Alert rent(int daysAhead) {
        return Alert.bill(
                NotificationEvent.BILL_DUE,
                "BILL:rent:" + daysAhead,
                TODAY.plusDays(daysAhead),
                "Rent",
                Money.of("1200.0000", "GBP"));
    }

    @Test
    void saysABillIsDueWithoutItsNameOrAmountByDefault() {
        NotificationMessage message = NotificationContent.of(List.of(rent(1)), false, TODAY);

        assertThat(message.text()).isEqualTo("A bill is due tomorrow. Open Nightjar to see it.");
        assertThat(message.text())
                .doesNotContain("Rent")
                .doesNotContain("1200")
                .doesNotContain("GBP");
    }

    @Test
    void namesTheBillAndItsAmountWhenTheMemberAsks() {
        NotificationMessage message = NotificationContent.of(List.of(rent(1)), true, TODAY);

        assertThat(message.text()).isEqualTo("Rent is due tomorrow: 1200.00 GBP.");
    }

    @Test
    void saysTodayAndInSoManyDays() {
        assertThat(NotificationContent.of(List.of(rent(0)), false, TODAY).text())
                .startsWith("A bill is due today.");
        assertThat(NotificationContent.of(List.of(rent(3)), false, TODAY).text())
                .startsWith("A bill is due in 3 days.");
    }

    @Test
    void countsSeveralBillsInOneMessageWithoutNamingThem() {
        Alert phone =
                Alert.bill(
                        NotificationEvent.BILL_DUE,
                        "BILL:phone",
                        TODAY.plusDays(3),
                        "Phone",
                        Money.of("30", "GBP"));

        NotificationMessage message = NotificationContent.of(List.of(phone, rent(1)), false, TODAY);

        assertThat(message.count()).isEqualTo(2);
        assertThat(message.text())
                .isEqualTo("2 bills are due in the next 3 days. Open Nightjar to see them.");
    }

    @Test
    void namesAtMostFiveAndCountsTheRest() {
        List<Alert> many =
                IntStream.range(0, 7)
                        .mapToObj(
                                i ->
                                        Alert.bill(
                                                NotificationEvent.BILL_DUE,
                                                "BILL:" + i,
                                                TODAY.plusDays(1),
                                                "Bill " + i,
                                                Money.of("1", "USD")))
                        .toList();

        String text = NotificationContent.of(many, true, TODAY).text();

        assertThat(text).contains("Bill 4").doesNotContain("Bill 5").endsWith(", and 2 more.");
    }

    @Test
    void saysADebtPaymentRatherThanABill() {
        Alert visa =
                Alert.bill(
                        NotificationEvent.DEBT_PAYMENT_DUE,
                        "BILL:visa",
                        TODAY.plusDays(1),
                        "Visa",
                        Money.of("45", "USD"));

        assertThat(NotificationContent.of(List.of(visa), false, TODAY).text())
                .isEqualTo("A debt payment is due tomorrow. Open Nightjar to see it.");
        assertThat(NotificationContent.of(List.of(visa), true, TODAY).text())
                .isEqualTo("Visa is due tomorrow: 45.00 USD.");
    }

    @Test
    void aBankAlertNamesNoAccountUnlessAsked() {
        Alert bank =
                Alert.bank(
                        "BANK:1",
                        List.of("Joint checking", "Savings"),
                        Alert.BankTrouble.NEEDS_RELINKING);

        assertThat(NotificationContent.of(List.of(bank), false, TODAY).text())
                .isEqualTo("A bank connection needs attention. Open Nightjar to see it.");
        assertThat(NotificationContent.of(List.of(bank), true, TODAY).text())
                .isEqualTo("The bank connection for Joint checking, Savings needs re-linking.");
    }

    @Test
    void aSystemHealthAlertNamesTheJobOnlyWhenAsked() {
        Alert job = Alert.job("HEALTH:BANK_SYNC", NotificationContent.jobLabel("BANK_SYNC"));

        assertThat(NotificationContent.of(List.of(job), false, TODAY).text())
                .doesNotContain("bank");
        assertThat(NotificationContent.of(List.of(job), true, TODAY).text())
                .isEqualTo("The bank sync job on your Nightjar Budget server failed.");
    }

    @Test
    void cleansControlCharactersAndCutsLongNames() {
        assertThat(NotificationContent.clean("Rent\n\tand\u0000 more")).isEqualTo("Rent and more");
        assertThat(NotificationContent.clean("x".repeat(100))).hasSize(61).endsWith("…");
    }

    @Test
    void anAmountUsesTheCurrencysOwnMinorUnit() {
        assertThat(NotificationContent.amount(Money.of("1500.5000", "JPY"))).isEqualTo("1500 JPY");
        assertThat(NotificationContent.amount(Money.of("12.3450", "USD"))).isEqualTo("12.34 USD");
    }

    @Test
    void theTestMessageSaysNothingAboutTheHousehold() {
        assertThat(NotificationContent.test().text())
                .isEqualTo("This is a test from Nightjar Budget. Notifications are working.");
    }
}
