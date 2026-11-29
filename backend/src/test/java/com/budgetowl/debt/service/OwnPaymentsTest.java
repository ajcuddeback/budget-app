package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import org.junit.jupiter.api.Test;

/** What a debt pays on its own each month (debt-plan.md, What a debt pays each month; ADR-0047). */
class OwnPaymentsTest {

    private static final Currency USD = Currency.getInstance("USD");

    private static Money usd(String amount) {
        return Money.of(amount, "USD");
    }

    private static OwnPayments.BillSplit split(
            ScheduleKind kind, String bill, String minimum, String escrow, boolean confirmed) {
        int perYear = OwnPayments.BillSplit.paymentsPerYear(kind);
        return new OwnPayments.BillSplit(
                kind,
                perYear,
                usd(bill),
                OwnPayments.BillSplit.minimumPerPayment(usd(minimum), perYear),
                usd(escrow),
                Money.zero(USD),
                Money.zero(USD),
                confirmed);
    }

    @Test
    void the_owners_mortgage_counts_nothing_above_the_minimum_until_the_split_is_confirmed() {
        OwnPayments.BillSplit unanswered =
                split(ScheduleKind.MONTHLY, "2100.00", "1346.68", "0", false);

        assertThat(unanswered.needsConfirming()).isTrue();
        assertThat(unanswered.unexplained()).isEqualTo(usd("753.32"));
        assertThat(unanswered.towardTheLoan()).isEqualTo(usd("1346.68"));
        assertThat(unanswered.extraPerPayment()).isEqualTo(usd("0"));
    }

    @Test
    void once_six_hundred_of_escrow_is_confirmed_the_extra_is_exactly_153_32() {
        OwnPayments.BillSplit answered =
                split(ScheduleKind.MONTHLY, "2100.00", "1346.68", "600.00", true);

        assertThat(answered.needsConfirming()).isFalse();
        assertThat(answered.towardTheLoan()).isEqualTo(usd("1500.00"));
        assertThat(answered.extraPerPayment()).isEqualTo(usd("153.32"));
        assertThat(answered.unexplained()).isEqualTo(usd("0"));
    }

    @Test
    void a_bill_at_the_minimum_needs_no_answer() {
        OwnPayments.BillSplit car = split(ScheduleKind.MONTHLY, "342.00", "342.00", "0", false);

        assertThat(car.needsConfirming()).isFalse();
        assertThat(car.towardTheLoan()).isEqualTo(usd("342.00"));
    }

    @Test
    void parts_above_the_bill_put_nothing_toward_the_loan_and_say_so() {
        OwnPayments.BillSplit odd = split(ScheduleKind.MONTHLY, "500.00", "400.00", "600.00", true);

        assertThat(odd.partsExceedBill()).isTrue();
        assertThat(odd.towardTheLoan()).isEqualTo(usd("0"));
    }

    @Test
    void the_minimum_per_payment_follows_the_cadence() {
        assertThat(OwnPayments.BillSplit.minimumPerPayment(usd("650.00"), 26))
                .isEqualTo(usd("300.00"));
        assertThat(OwnPayments.BillSplit.minimumPerPayment(usd("1000.00"), 52))
                .isEqualTo(usd("230.77"));
        assertThat(OwnPayments.BillSplit.minimumPerPayment(usd("1346.68"), 12))
                .isEqualTo(usd("1346.68"));
        assertThat(OwnPayments.BillSplit.paymentsPerYear(ScheduleKind.YEARLY)).isZero();
        assertThat(OwnPayments.BillSplit.paymentsPerYear(ScheduleKind.IRREGULAR)).isZero();
    }

    @Test
    void a_fortnightly_bill_pays_twenty_six_times_a_year_three_times_in_two_months() {
        Recurrence everyOtherFriday =
                Recurrence.fortnightly(DayOfWeek.FRIDAY, LocalDate.of(2027, 1, 8));
        OwnPayments tesla =
                new OwnPayments(
                        usd("650.00"),
                        everyOtherFriday,
                        split(ScheduleKind.FORTNIGHTLY, "325.00", "650.00", "0", true),
                        Money.zero(USD));

        Money year = Money.zero(USD);
        int threePaymentMonths = 0;
        for (int month = 1; month <= 12; month++) {
            Money paid = tesla.paymentIn(YearMonth.of(2027, month));
            year = year.plus(paid);
            if (paid.equals(usd("975.00"))) {
                threePaymentMonths++;
            }
        }
        assertThat(year).isEqualTo(usd("325.00").times(26));
        assertThat(threePaymentMonths).isEqualTo(2);
    }

    @Test
    void an_unconfirmed_fortnightly_bill_pays_the_minimum_a_year_on_its_dates() {
        Recurrence everyOtherFriday =
                Recurrence.fortnightly(DayOfWeek.FRIDAY, LocalDate.of(2027, 1, 8));
        OwnPayments tesla =
                new OwnPayments(
                        usd("650.00"),
                        everyOtherFriday,
                        split(ScheduleKind.FORTNIGHTLY, "325.00", "650.00", "0", false),
                        Money.zero(USD));

        Money year = Money.zero(USD);
        for (int month = 1; month <= 12; month++) {
            year = year.plus(tesla.paymentIn(YearMonth.of(2027, month)));
        }
        assertThat(year).isEqualTo(usd("650.00").times(12));
    }

    @Test
    void a_debts_own_extra_is_on_top_every_month_and_the_minimum_only_case_is_the_minimum() {
        OwnPayments mortgage = new OwnPayments(usd("1346.68"), null, null, usd("100.00"));

        assertThat(mortgage.paymentIn(YearMonth.of(2027, 3))).isEqualTo(usd("1446.68"));
        assertThat(mortgage.isMinimumOnly()).isFalse();
        assertThat(OwnPayments.minimumOnly(usd("185.00")).paymentIn(YearMonth.of(2027, 3)))
                .isEqualTo(usd("185.00"));
        assertThat(OwnPayments.minimumOnly(usd("185.00")).isMinimumOnly()).isTrue();
    }

    @Test
    void a_recorded_bill_payment_records_what_went_to_the_loan() {
        OwnPayments.BillSplit answered =
                split(ScheduleKind.MONTHLY, "2100.00", "1346.68", "600.00", true);
        OwnPayments.BillSplit unanswered =
                split(ScheduleKind.MONTHLY, "2100.00", "1346.68", "0", false);

        assertThat(answered.towardTheLoanOf(usd("2100.00"))).isEqualTo(usd("1500.00"));
        assertThat(answered.towardTheLoanOf(usd("500.00"))).isEqualTo(usd("0"));
        assertThat(unanswered.towardTheLoanOf(usd("2100.00"))).isEqualTo(usd("1346.68"));
        assertThat(unanswered.towardTheLoanOf(usd("1000.00"))).isEqualTo(usd("1000.00"));
    }
}
