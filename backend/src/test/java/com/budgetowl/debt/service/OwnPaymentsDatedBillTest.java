package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** A linked bill whose amount changes from a date pays each date at its own amount (ADR-0056). */
class OwnPaymentsDatedBillTest {

    private static final Recurrence MONDAYS = Recurrence.weekly(DayOfWeek.MONDAY);

    @Test
    void a_month_whose_dates_straddle_a_change_pays_each_date_at_its_own_amount() {
        OwnPayments own =
                payments(date -> date.isBefore(LocalDate.of(2026, 9, 15)) ? "100.00" : "120.00");

        // Mondays: 7th and 14th at $100.00, 21st and 28th at $120.00, each less $10.00 of escrow.
        assertThat(own.paymentIn(YearMonth.of(2026, 9))).isEqualTo(usd("400.00"));
        assertThat(own.paymentIn(YearMonth.of(2026, 8)))
                .as("August's five Mondays are all before the change")
                .isEqualTo(usd("360.00").plus(usd("90.00")));
        assertThat(own.paymentIn(YearMonth.of(2026, 10)))
                .as("October's four Mondays are all after it")
                .isEqualTo(usd("440.00"));
    }

    @Test
    void with_no_change_it_is_the_one_amount_times_the_dates_as_it_always_was() {
        OwnPayments one = payments(null);

        assertThat(one.billAmountOn()).isNull();
        assertThat(one.paymentIn(YearMonth.of(2026, 9)))
                .isEqualTo(one.split().towardTheLoan().times(4));
    }

    @Test
    void a_date_whose_amount_leaves_nothing_above_the_minimum_needs_confirming_again() {
        OwnPayments.BillSplit unconfirmed =
                new OwnPayments.BillSplit(
                                ScheduleKind.WEEKLY,
                                52,
                                usd("100.00"),
                                usd("60.00"),
                                usd("0"),
                                usd("0"),
                                usd("0"),
                                false)
                        .withBillAmount(usd("100.00"));

        assertThat(unconfirmed.needsConfirming()).isTrue();
        assertThat(unconfirmed.withBillAmount(usd("60.00")).needsConfirming()).isFalse();
        assertThat(unconfirmed.withBillAmount(usd("80.00")).towardTheLoan())
                .as("only the minimum counts while the split is unanswered")
                .isEqualTo(usd("60.00"));
    }

    private static OwnPayments payments(java.util.function.Function<LocalDate, String> amountOn) {
        OwnPayments.BillSplit split =
                new OwnPayments.BillSplit(
                        ScheduleKind.WEEKLY,
                        52,
                        usd("100.00"),
                        usd("50.00"),
                        usd("10.00"),
                        usd("0"),
                        usd("0"),
                        true);
        return new OwnPayments(
                usd("216.67"),
                MONDAYS,
                split,
                usd("0"),
                amountOn == null ? null : date -> usd(amountOn.apply(date)));
    }

    private static Money usd(String amount) {
        return Money.of(amount, "USD");
    }
}
