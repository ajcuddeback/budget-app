package com.budgetowl.planner.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.planner.service.Comparison.Figures;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class ComparisonRunTest {

    private static final Money AMOUNT = Money.of("7391.4400", "GBP");

    @Test
    void a_run_never_prints_a_figure() {
        Figures figures =
                new Figures(AMOUNT, AMOUNT, AMOUNT, AMOUNT, AMOUNT, AMOUNT, AMOUNT, AMOUNT, AMOUNT);
        ComparisonRun.Month month =
                new ComparisonRun.Month(YearMonth.of(2027, 2), figures, figures, figures);
        ComparisonRun run =
                new ComparisonRun(
                        Currency.getInstance("GBP"), List.of(month), YearMonth.of(2028, 2), null);

        assertThat(run.toString()).doesNotContain("7391").isEqualTo("ComparisonRun[months=1]");
        assertThat(month.toString()).doesNotContain("7391").isEqualTo("Month[2027-02]");
    }
}
