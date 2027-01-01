package com.budgetowl.report.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.service.SaveUpSpread;
import com.budgetowl.common.Money;
import com.budgetowl.report.persistence.MonthTotals;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Reports spread a bill saving up by what was set aside (ADR-0093, D11), and both checks hold:
 * {@code kept = income − spending + in − out} on the spread figures, and {@code kept + spread = the
 * ledger's net}. $600 every 6 months, $100 set aside each month January to June, paid in June.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SaveUpSpreadTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final UUID BILL = UUID.randomUUID();
    private static final UUID INSURANCE = UUID.randomUUID();
    private static final YearMonth MARCH = YearMonth.of(2027, 3);
    private static final YearMonth JUNE = YearMonth.of(2027, 6);

    private static SaveUpSpread line(YearMonth month, SaveUpSpread.Kind kind, String amount) {
        return new SaveUpSpread(
                month, BILL, "Car insurance", INSURANCE, kind, Money.of(amount, "GBP"));
    }

    private static MonthTotals ledger(YearMonth month, String income, String expense) {
        BigDecimal net = new BigDecimal(income).add(new BigDecimal(expense));
        return new MonthTotals(
                month.getYear(),
                month.getMonthValue(),
                "GBP",
                new BigDecimal(income),
                new BigDecimal(expense),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                net,
                0L,
                3L);
    }

    @Test
    void the_payment_month_counts_its_share_and_a_saving_month_counts_its_set_aside() {
        ReportRange range = new ReportRange(MARCH, JUNE);
        Map<YearMonth, ReportService.MonthSpread> spread =
                ReportService.byMonth(
                        List.of(
                                line(MARCH, SaveUpSpread.Kind.SET_ASIDE, "100"),
                                line(JUNE, SaveUpSpread.Kind.SET_ASIDE, "100"),
                                line(JUNE, SaveUpSpread.Kind.COVERED, "-600")));
        // June's ledger: 1,500 of other spending and the 600 payment.
        Map<YearMonth, MonthTotals> rows =
                Map.of(
                        MARCH, ledger(MARCH, "4000", "-1500"),
                        JUNE, ledger(JUNE, "4000", "-2100"));

        IncomeAndSpendingReport.CurrencyFigures figures =
                ReportService.figuresFor(GBP, range, rows, JUNE.plusMonths(1), spread);

        IncomeAndSpendingReport.MonthFigures march = figures.months().getFirst();
        IncomeAndSpendingReport.MonthFigures june = figures.months().getLast();
        assertThat(march.spending().amount()).isEqualByComparingTo("1600");
        assertThat(june.spending().amount()).isEqualByComparingTo("1600");
        assertThat(june.kept().amount()).isEqualByComparingTo("2400");
        assertThat(june.savingFor()).containsExactly("Car insurance");
        // April and May have no ledger rows here and nothing spread: unchanged, and unmarked.
        assertThat(figures.months().get(1).savingFor()).isEmpty();
    }

    @Test
    void a_missed_month_shows_nothing_and_the_payment_month_the_rest() {
        ReportRange range = new ReportRange(MARCH, JUNE);
        Map<YearMonth, ReportService.MonthSpread> spread =
                ReportService.byMonth(
                        List.of(
                                line(JUNE, SaveUpSpread.Kind.SET_ASIDE, "100"),
                                line(JUNE, SaveUpSpread.Kind.COVERED, "-500")));
        Map<YearMonth, MonthTotals> rows =
                Map.of(MARCH, ledger(MARCH, "4000", "-1500"), JUNE, ledger(JUNE, "4000", "-2100"));

        IncomeAndSpendingReport.CurrencyFigures figures =
                ReportService.figuresFor(GBP, range, rows, JUNE.plusMonths(1), spread);

        assertThat(figures.months().getFirst().spending().amount()).isEqualByComparingTo("1500");
        assertThat(figures.months().getLast().spending().amount()).isEqualByComparingTo("1700");
    }

    @Test
    void uncategorised_spread_moves_the_uncategorised_outflow() {
        Map<YearMonth, ReportService.MonthSpread> spread =
                ReportService.byMonth(
                        List.of(
                                new SaveUpSpread(
                                        MARCH,
                                        BILL,
                                        "Car insurance",
                                        null,
                                        SaveUpSpread.Kind.SET_ASIDE,
                                        Money.of("100", "GBP"))));
        IncomeAndSpendingReport.CurrencyFigures figures =
                ReportService.figuresFor(
                        GBP,
                        new ReportRange(MARCH, MARCH),
                        Map.of(MARCH, ledger(MARCH, "4000", "-1500")),
                        JUNE,
                        spread);
        IncomeAndSpendingReport.MonthFigures march = figures.months().getFirst();
        assertThat(march.uncategorisedOut().amount()).isEqualByComparingTo("100");
        assertThat(march.kept().amount()).isEqualByComparingTo("2400");
    }
}
