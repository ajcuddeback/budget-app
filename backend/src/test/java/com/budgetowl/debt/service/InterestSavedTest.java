package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A debt with no rate in a total (docs/features/debt-plan.md, Interest saved, and the two
 * baselines): left out, counted, and never a confident $0.
 */
class InterestSavedTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final YearMonth JANUARY = YearMonth.of(2027, 1);
    private final DebtTermsSolver solver = new DebtTermsSolver();

    @Test
    void a_total_leaves_out_a_debt_with_no_rate_and_counts_it() {
        InterestSaved loan = saving("1000.00", "12.000", "500.00", "14.10", JANUARY.plusMonths(1));

        InterestSaved total = InterestSaved.total(List.of(loan, InterestSaved.rateUnknown()), USD);

        assertThat(total.reason()).isNull();
        assertThat(total.excludedNoRate()).isEqualTo(1);
        assertThat(total.baselineInterest()).isEqualTo(loan.baselineInterest());
        assertThat(total.saved()).isEqualTo(loan.saved());
        assertThat(total.baselinePayoffMonth()).isEqualTo(loan.baselinePayoffMonth());
    }

    @Test
    void a_total_of_debts_with_no_rate_has_no_saving_and_says_why() {
        InterestSaved total =
                InterestSaved.total(
                        List.of(InterestSaved.rateUnknown(), InterestSaved.rateUnknown()), USD);

        assertThat(total.reason()).isEqualTo(InterestSaved.RATE_UNKNOWN);
        assertThat(total.excludedNoRate()).isEqualTo(2);
        assertThat(total.saved()).isNull();
    }

    @Test
    void another_reason_still_wins_and_still_counts_what_was_left_out() {
        Projection never =
                solver.project(usd("6180.00"), new BigDecimal("22.900"), usd("100.00"), JANUARY);
        InterestSaved underwater = InterestSaved.of(never, usd("0"), null);

        InterestSaved total =
                InterestSaved.total(List.of(InterestSaved.rateUnknown(), underwater), USD);

        assertThat(total.reason()).isEqualTo(InterestSaved.BASELINE_NEVER_CLEARS);
        assertThat(total.excludedNoRate()).isEqualTo(1);
    }

    @Test
    void lines_that_start_in_different_months_are_summed_by_calendar_month() {
        Projection.Cleared plan =
                (Projection.Cleared)
                        solver.project(usd("300.00"), BigDecimal.ZERO, usd("100.00"), JANUARY);
        Projection.Cleared later =
                (Projection.Cleared)
                        solver.project(
                                usd("200.00"),
                                BigDecimal.ZERO,
                                usd("100.00"),
                                JANUARY.plusMonths(1));

        List<Money> owed =
                InterestSaved.openings(JANUARY, List.of(plan.months(), later.months()), USD);

        // January: 300 + the 200 not yet started; February 200 + 200; March 100 + 100; then 0.
        assertThat(owed).containsExactly(usd("500.00"), usd("400.00"), usd("200.00"), usd("0.00"));
    }

    private InterestSaved saving(
            String balance, String rate, String minimum, String planInterest, YearMonth planMonth) {
        Projection baseline =
                solver.project(usd(balance), new BigDecimal(rate), usd(minimum), JANUARY);
        return InterestSaved.of(baseline, usd(planInterest), planMonth);
    }

    private static Money usd(String amount) {
        return Money.of(amount, "USD");
    }
}
