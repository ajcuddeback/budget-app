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
        assertThat(OwnPayments.BillSplit.paymentsPerYear(ScheduleKind.YEARLY)).isEqualTo(1);
        assertThat(OwnPayments.BillSplit.paymentsPerYear(ScheduleKind.IRREGULAR)).isZero();
        // Every few months knows its count from the recurrence (#210).
        assertThat(
                        OwnPayments.BillSplit.paymentsPerYear(
                                Recurrence.everyFewMonths(3, LocalDate.of(2027, 1, 10))))
                .isEqualTo(4);
        assertThat(
                        OwnPayments.BillSplit.paymentsPerYear(
                                Recurrence.everyFewMonths(5, LocalDate.of(2027, 1, 10))))
                .isEqualTo(2);
        assertThat(
                        OwnPayments.BillSplit.minimumPerPayment(
                                usd("100.00"),
                                Recurrence.everyFewMonths(3, LocalDate.of(2027, 1, 10))))
                .isEqualTo(usd("300.00"));
        assertThat(OwnPayments.BillSplit.minimumPerPayment(usd("100.00"), Recurrence.yearly(6, 15)))
                .isEqualTo(usd("1200.00"));
    }

    @Test
    void a_fortnightly_bill_pays_twenty_six_times_a_year_three_times_in_two_months() {
        Recurrence everyOtherFriday =
                Recurrence.fortnightly(DayOfWeek.FRIDAY, LocalDate.of(2027, 1, 8));
        OwnPayments carLoan =
                new OwnPayments(
                        usd("650.00"),
                        everyOtherFriday,
                        split(ScheduleKind.FORTNIGHTLY, "325.00", "650.00", "0", true),
                        Money.zero(USD));

        Money year = Money.zero(USD);
        int threePaymentMonths = 0;
        for (int month = 1; month <= 12; month++) {
            Money paid = carLoan.paymentIn(YearMonth.of(2027, month));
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
        OwnPayments carLoan =
                new OwnPayments(
                        usd("650.00"),
                        everyOtherFriday,
                        split(ScheduleKind.FORTNIGHTLY, "325.00", "650.00", "0", false),
                        Money.zero(USD));

        Money year = Money.zero(USD);
        for (int month = 1; month <= 12; month++) {
            year = year.plus(carLoan.paymentIn(YearMonth.of(2027, month)));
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

    @Test
    void after_its_bill_ends_a_debt_pays_its_minimum_and_the_last_month_pays_the_bills_dates() {
        OwnPayments.BillSplit weekly = split(ScheduleKind.WEEKLY, "100.00", "300.00", "0", true);
        OwnPayments ending =
                new OwnPayments(
                        usd("300.00"),
                        Recurrence.weekly(DayOfWeek.FRIDAY),
                        weekly,
                        Money.zero(USD),
                        null,
                        null,
                        LocalDate.of(2099, 3, 15));

        // Fridays in February 2099: four, all before the end.
        assertThat(ending.paymentIn(YearMonth.of(2099, 2))).isEqualTo(usd("400.00"));
        // March: the 6th and the 13th fall on or before the 15th; the 20th and 27th do not.
        assertThat(ending.paymentIn(YearMonth.of(2099, 3))).isEqualTo(usd("200.00"));
        assertThat(ending.paymentIn(YearMonth.of(2099, 4))).isEqualTo(usd("300.00"));
        assertThat(ending.mostInAMonth()).isEqualTo(usd("500.00"));
    }

    @Test
    void a_month_the_ended_bill_never_falls_in_pays_the_minimum_and_the_bound_covers_it() {
        OwnPayments.BillSplit monthly = split(ScheduleKind.MONTHLY, "200.00", "300.00", "0", true);
        OwnPayments ending =
                new OwnPayments(
                        usd("300.00"),
                        Recurrence.monthly(20),
                        monthly,
                        Money.zero(USD),
                        null,
                        null,
                        LocalDate.of(2099, 3, 10));

        assertThat(ending.paymentIn(YearMonth.of(2099, 2))).isEqualTo(usd("200.00"));
        // The 20th is after the end: the month is the minimum's, as the bills term leaves it.
        assertThat(ending.paymentIn(YearMonth.of(2099, 3))).isEqualTo(usd("300.00"));
        assertThat(ending.mostInAMonth())
                .as("a bound on every month, the minimum's included")
                .isEqualTo(usd("300.00"));
    }

    // ------------------------------------------------------- yearly and every few months (#210)

    private static OwnPayments sparse(Recurrence cadence, String bill, String minimum) {
        OwnPayments.BillSplit split =
                new OwnPayments.BillSplit(
                        cadence.kind(),
                        OwnPayments.BillSplit.paymentsPerYear(cadence),
                        usd(bill),
                        OwnPayments.BillSplit.minimumPerPayment(usd(minimum), cadence),
                        Money.zero(USD),
                        Money.zero(USD),
                        Money.zero(USD),
                        true);
        return new OwnPayments(usd(minimum), cadence, split, Money.zero(USD));
    }

    @Test
    void a_quarterly_bill_pays_the_loan_on_its_dates_and_nothing_in_the_months_between() {
        OwnPayments loan =
                sparse(Recurrence.everyFewMonths(3, LocalDate.of(2027, 1, 10)), "300.00", "100.00");

        Money year = Money.zero(USD);
        for (int month = 1; month <= 12; month++) {
            YearMonth ym = YearMonth.of(2027, month);
            boolean due = (month - 1) % 3 == 0;
            assertThat(loan.skips(ym)).as("month %d", month).isEqualTo(!due);
            assertThat(loan.paymentIn(ym))
                    .as("month %d", month)
                    .isEqualTo(due ? usd("300.00") : usd("0"));
            year = year.plus(loan.paymentIn(ym));
        }
        assertThat(year).isEqualTo(usd("1200.00"));
        // Before its first due date the debt pays its own minimum, as with no bill.
        assertThat(loan.skips(YearMonth.of(2026, 12))).isFalse();
        assertThat(loan.paymentIn(YearMonth.of(2026, 12))).isEqualTo(usd("100.00"));
        assertThat(loan.mostInAMonth()).isEqualTo(usd("300.00"));
    }

    @Test
    void a_typed_minimum_paid_by_a_quarterly_bill_pays_the_bill_on_its_dates() {
        // A 100 monthly minimum is 300 a quarter; the 330 bill puts all of it toward the loan.
        OwnPayments loan =
                sparse(Recurrence.everyFewMonths(3, LocalDate.of(2027, 1, 10)), "330.00", "100.00");

        assertThat(loan.paymentIn(YearMonth.of(2027, 1))).isEqualTo(usd("330.00"));
        assertThat(loan.paymentIn(YearMonth.of(2027, 2))).isEqualTo(usd("0"));
        assertThat(loan.paymentIn(YearMonth.of(2027, 4))).isEqualTo(usd("330.00"));
    }

    @Test
    void a_yearly_bill_pays_once_a_year_and_after_it_ends_the_minimum_comes_back() {
        // 28.50 a month is 342 a year: the 342 bill covers it.
        OwnPayments loan =
                new OwnPayments(
                        usd("28.50"),
                        Recurrence.yearly(6, 15),
                        new OwnPayments.BillSplit(
                                ScheduleKind.YEARLY,
                                1,
                                usd("342.00"),
                                OwnPayments.BillSplit.minimumPerPayment(
                                        usd("28.50"), Recurrence.yearly(6, 15)),
                                Money.zero(USD),
                                Money.zero(USD),
                                Money.zero(USD),
                                true),
                        Money.zero(USD),
                        null,
                        null,
                        LocalDate.of(2028, 3, 31));

        assertThat(loan.split().coversItsMonths()).isTrue();
        assertThat(loan.paymentIn(YearMonth.of(2027, 6))).isEqualTo(usd("342.00"));
        assertThat(loan.paymentIn(YearMonth.of(2027, 7))).isEqualTo(usd("0"));
        assertThat(loan.skips(YearMonth.of(2028, 2))).isTrue();
        // From the month the bill ends, the debt pays its own minimum (#85).
        assertThat(loan.skips(YearMonth.of(2028, 3))).isFalse();
        assertThat(loan.paymentIn(YearMonth.of(2028, 4))).isEqualTo(usd("28.50"));
    }

    @Test
    void a_bill_covers_its_months_only_when_one_payment_is_n_months_of_minimum() {
        Recurrence yearly = Recurrence.yearly(6, 15);
        Recurrence quarterly = Recurrence.everyFewMonths(3, LocalDate.of(2027, 1, 10));

        // A 342 yearly bill on a 342 a month debt (a card's annual fee): far short.
        assertThat(sparse(yearly, "342.00", "342.00").split().coversItsMonths()).isFalse();
        assertThat(sparse(quarterly, "300.00", "100.00").split().coversItsMonths()).isTrue();
        assertThat(sparse(quarterly, "299.99", "100.00").split().coversItsMonths()).isFalse();
    }

    @Test
    void no_month_before_the_bill_starts_is_skipped_or_paid_by_the_bill() {
        Recurrence quarterly = Recurrence.everyFewMonths(3, LocalDate.of(2027, 1, 10));
        OwnPayments.BillSplit split =
                new OwnPayments.BillSplit(
                        ScheduleKind.EVERY_N_MONTHS,
                        4,
                        usd("300.00"),
                        OwnPayments.BillSplit.minimumPerPayment(usd("100.00"), quarterly),
                        Money.zero(USD),
                        Money.zero(USD),
                        Money.zero(USD),
                        true);
        OwnPayments loan =
                new OwnPayments(
                        usd("100.00"),
                        quarterly,
                        split,
                        Money.zero(USD),
                        null,
                        null,
                        null,
                        LocalDate.of(2027, 4, 1));

        // January's date is before the start: the minimum, not the bill; February and March too.
        assertThat(loan.skips(YearMonth.of(2027, 1))).isFalse();
        assertThat(loan.paymentIn(YearMonth.of(2027, 1))).isEqualTo(usd("100.00"));
        assertThat(loan.paymentIn(YearMonth.of(2027, 3))).isEqualTo(usd("100.00"));
        assertThat(loan.paymentIn(YearMonth.of(2027, 4))).isEqualTo(usd("300.00"));
        assertThat(loan.skips(YearMonth.of(2027, 5))).isTrue();
    }
}
