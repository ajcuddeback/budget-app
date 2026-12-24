package com.budgetowl.advice.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.advice.domain.CashRunway.Kind;
import com.budgetowl.advice.domain.CashRunway.Movement;
import com.budgetowl.advice.domain.CashRunway.Result;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Whether a checking account can pay a card and still meet the bills before its due date
 * (docs/features/money-flow.md, "Tips"). The cautious readings are the point: a payment made today
 * gets no help from pay that arrives later, and a same-day paycheck never covers a same-day bill.
 */
class CashRunwayTest {

    private static Movement bill(String date, String amount) {
        return new Movement(LocalDate.parse(date), Kind.BILL, new BigDecimal(amount));
    }

    private static Movement pay(String date, String amount) {
        return new Movement(LocalDate.parse(date), Kind.INCOME, new BigDecimal(amount));
    }

    @Test
    void paying_today_must_leave_enough_for_every_bill_before_pay_arrives() {
        Result run =
                CashRunway.payingToday(
                        new BigDecimal("2400"),
                        new BigDecimal("1240"),
                        List.of(
                                pay("2026-12-31", "1900"),
                                bill("2026-12-28", "850"),
                                bill("2027-01-05", "900")));

        assertThat(run.lowest()).isEqualByComparingTo("310");
        assertThat(run.bills()).isEqualByComparingTo("1750");
        assertThat(run.income()).isEqualByComparingTo("1900");
        assertThat(run.end()).isEqualByComparingTo("1310");
        assertThat(run.covers()).isTrue();
    }

    @Test
    void a_bill_that_would_overdraw_before_payday_refuses_it() {
        Result run =
                CashRunway.payingToday(
                        new BigDecimal("2000"),
                        new BigDecimal("1240"),
                        List.of(bill("2026-12-28", "850"), pay("2026-12-31", "5000")));

        assertThat(run.lowest()).isEqualByComparingTo("-90");
        assertThat(run.covers()).isFalse();
    }

    @Test
    void on_one_day_the_bill_leaves_before_the_pay_arrives() {
        Result run =
                CashRunway.payingToday(
                        new BigDecimal("100"),
                        new BigDecimal("100"),
                        List.of(pay("2026-12-28", "500"), bill("2026-12-28", "50")));

        assertThat(run.lowest()).isEqualByComparingTo("-50");
        assertThat(run.covers()).isFalse();
    }

    @Test
    void paying_on_the_due_date_has_the_pay_that_came_first() {
        Result run =
                CashRunway.payingOnTheDueDate(
                        new BigDecimal("300"),
                        new BigDecimal("1240"),
                        List.of(pay("2026-12-31", "1900"), bill("2027-01-05", "900")));

        assertThat(run.end()).isEqualByComparingTo("60");
        assertThat(run.covers()).isTrue();
    }

    @Test
    void income_before_the_due_date_that_falls_short_is_the_flag() {
        Result run =
                CashRunway.payingOnTheDueDate(
                        new BigDecimal("300"),
                        new BigDecimal("1240"),
                        List.of(pay("2026-12-31", "800")));

        assertThat(run.end()).isEqualByComparingTo("-140");
        assertThat(run.covers()).isFalse();
    }
}
