package com.budgetowl.bill.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillFixtures;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * {@link SaveUpPlan}: the worked example and every variant in {@code save-up-bills.md} ("How it
 * counts"), to the cent, and the properties the design promises.
 *
 * <p>$600 every 6 months, due 15 June, switched on in January with nothing saved: $100 a month.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SaveUpPlanTest {

    private static final Currency GBP = BillFixtures.GBP;
    private static final YearMonth JAN = YearMonth.of(2027, 1);
    private static final YearMonth MAR = YearMonth.of(2027, 3);
    private static final YearMonth APR = YearMonth.of(2027, 4);
    private static final YearMonth MAY = YearMonth.of(2027, 5);
    private static final YearMonth JUN = YearMonth.of(2027, 6);
    private static final YearMonth JUL = YearMonth.of(2027, 7);
    private static final LocalDate DUE = LocalDate.of(2027, 6, 15);

    private final Bill bill =
            BillFixtures.bill(BillFixtures.household(), "600", Recurrence.everyFewMonths(6, DUE));
    private final BillRow row = BillRow.of(bill);
    private final BillTermRow.History terms =
            new BillTermRow.History(
                    List.of(new BillTermRow(bill.id(), null, new BigDecimal("600"), false, null)));

    private static Money gbp(String amount) {
        return Money.of(amount, "GBP");
    }

    private SaveUpPlan.Fund fund(
            YearMonth from,
            String starting,
            Map<YearMonth, String> setAsides,
            List<BillOccurrence> recorded,
            SaveUpPlan.Step... steps) {
        Map<YearMonth, Money> asides = new HashMap<>();
        setAsides.forEach((month, amount) -> asides.put(month, gbp(amount)));
        return new SaveUpPlan.Fund(
                UUID.randomUUID(),
                UUID.randomUUID(),
                gbp(starting),
                from,
                null,
                List.of(steps),
                asides,
                recorded);
    }

    private static SaveUpPlan.Step step(YearMonth from, String amount) {
        return new SaveUpPlan.Step(from, gbp(amount));
    }

    private static Map<YearMonth, String> hundredEach(YearMonth from, YearMonth to) {
        Map<YearMonth, String> months = new HashMap<>();
        for (YearMonth month = from; !month.isAfter(to); month = month.plusMonths(1)) {
            months.put(month, "100");
        }
        return months;
    }

    private BillOccurrence paid(LocalDate dueDate, String amount, LocalDate on, String covered) {
        BillOccurrence occurrence =
                BillOccurrence.recordedFor(bill, YearMonth.from(dueDate), dueDate, gbp("600"));
        occurrence.markPaid(gbp(amount), on, null, false, StatusSource.MANUAL, GBP);
        if (covered != null) {
            occurrence.fundCovered(new BigDecimal(covered));
        }
        return occurrence;
    }

    private BillOccurrence skipped(LocalDate dueDate) {
        BillOccurrence occurrence =
                BillOccurrence.recordedFor(bill, YearMonth.from(dueDate), dueDate, gbp("600"));
        occurrence.markSkipped();
        return occurrence;
    }

    private Money counts(SaveUpPlan.Fund fund, YearMonth month) {
        return SaveUpPlan.figures(row, terms, GBP, fund, month).counts();
    }

    @Test
    void the_worked_example_counts_100_every_month_june_included() {
        SaveUpPlan.Fund due = fund(JAN, "0", hundredEach(JAN, JUN), List.of(), step(JAN, "100"));
        for (YearMonth month = JAN; !month.isAfter(JUN); month = month.plusMonths(1)) {
            assertThat(counts(due, month).amount())
                    .as(month.toString())
                    .isEqualByComparingTo("100");
        }
        SaveUpPlan.Figures june = SaveUpPlan.figures(row, terms, GBP, due, JUN);
        assertThat(june.covered().amount()).isEqualByComparingTo("600");
        assertThat(june.uncovered().amount()).isEqualByComparingTo("0");
        assertThat(june.saved().amount()).isEqualByComparingTo("600");
        assertThat(june.target().amount()).isEqualByComparingTo("600");
        assertThat(june.dueOn()).isEqualTo(DUE);

        // Paid from Savings on 15 June: covered 600 stored, and June still counts 100.
        SaveUpPlan.Fund paid =
                fund(
                        JAN,
                        "0",
                        hundredEach(JAN, JUN),
                        List.of(paid(DUE, "600", DUE, "600")),
                        step(JAN, "100"));
        assertThat(counts(paid, JUN).amount()).isEqualByComparingTo("100");
        assertThat(SaveUpPlan.figures(row, terms, GBP, paid, JUN).paidThisCycle()).isTrue();
        // July starts the next cycle, with nothing held.
        assertThat(SaveUpPlan.figures(row, terms, GBP, paid, JUL).saved().amount())
                .isEqualByComparingTo("0");
    }

    @Test
    void march_not_set_aside_still_counts_and_june_counts_its_uncovered_part() {
        Map<YearMonth, String> asides = hundredEach(JAN, JUN);
        asides.remove(MAR);
        SaveUpPlan.Fund due = fund(JAN, "0", asides, List.of(), step(JAN, "100"));

        assertThat(counts(due, MAR).amount()).isEqualByComparingTo("100");
        SaveUpPlan.Figures june = SaveUpPlan.figures(row, terms, GBP, due, JUN);
        assertThat(june.covered().amount()).isEqualByComparingTo("500");
        assertThat(june.uncovered().amount()).isEqualByComparingTo("100");
        assertThat(june.counts().amount()).isEqualByComparingTo("200");
        assertThat(SaveUpPlan.figures(row, terms, GBP, due, MAY).behind().amount())
                .isEqualByComparingTo("100");
    }

    @Test
    void june_not_set_aside_before_paying_stores_500_and_a_later_set_aside_counts_on_top() {
        Map<YearMonth, String> asides = hundredEach(JAN, MAY);
        SaveUpPlan.Fund before = fund(JAN, "0", asides, List.of(), step(JAN, "100"));
        Money covered = SaveUpPlan.coveredAtPayment(row, terms, GBP, before, DUE, gbp("600"));
        assertThat(covered.amount()).isEqualByComparingTo("500");

        SaveUpPlan.Fund paid =
                fund(JAN, "0", asides, List.of(paid(DUE, "600", DUE, "500")), step(JAN, "100"));
        assertThat(counts(paid, JUN).amount()).isEqualByComparingTo("100");

        Map<YearMonth, String> after = hundredEach(JAN, JUN);
        SaveUpPlan.Fund corrective =
                fund(JAN, "0", after, List.of(paid(DUE, "600", DUE, "500")), step(JAN, "100"));
        assertThat(counts(corrective, JUN).amount()).isEqualByComparingTo("200");
        // July's cycle starts with the $100 held.
        assertThat(SaveUpPlan.figures(row, terms, GBP, corrective, JUL).saved().amount())
                .isEqualByComparingTo("100");
    }

    @Test
    void paid_660_counts_its_60_uncovered() {
        SaveUpPlan.Fund paid =
                fund(
                        JAN,
                        "0",
                        hundredEach(JAN, JUN),
                        List.of(paid(DUE, "660", DUE, "600")),
                        step(JAN, "100"));
        assertThat(counts(paid, JUN).amount()).isEqualByComparingTo("160");
        SaveUpPlan.Fund paying = fund(JAN, "0", hundredEach(JAN, JUN), List.of(), step(JAN, "100"));
        assertThat(SaveUpPlan.coveredAtPayment(row, terms, GBP, paying, DUE, gbp("660")).amount())
                .isEqualByComparingTo("600");
    }

    @Test
    void more_set_aside_in_may_leaves_june_needing_only_the_rest() {
        Map<YearMonth, String> asides = hundredEach(JAN, APR);
        asides.put(MAY, "150");
        asides.put(JUN, "50");
        SaveUpPlan.Fund due = fund(JAN, "0", asides, List.of(), step(JAN, "100"));
        assertThat(counts(due, MAY).amount()).isEqualByComparingTo("150");
        SaveUpPlan.Figures june = SaveUpPlan.figures(row, terms, GBP, due, JUN);
        assertThat(june.planned().amount()).isEqualByComparingTo("50");
        assertThat(june.counts().amount()).isEqualByComparingTo("50");
    }

    @Test
    void the_steps_spread_what_is_needed_over_the_months_left_then_the_cycle() {
        SaveUpPlan.Fund january = fund(JAN, "0", Map.of(), List.of());
        assertThat(SaveUpPlan.steps(row, terms, GBP, january, JAN))
                .containsExactly(step(JAN, "100.00"), step(JUL, "100.00"));

        SaveUpPlan.Fund april = fund(APR, "0", Map.of(), List.of());
        assertThat(SaveUpPlan.steps(row, terms, GBP, april, APR))
                .containsExactly(step(APR, "200.00"), step(JUL, "100.00"));

        SaveUpPlan.Fund alreadySaved = fund(APR, "300", Map.of(), List.of());
        assertThat(SaveUpPlan.steps(row, terms, GBP, alreadySaved, APR))
                .containsExactly(step(APR, "100.00"), step(JUL, "100.00"));
    }

    @Test
    void the_premium_known_in_april_rewrites_the_steps_from_what_is_held() {
        BillTermRow.History dearer =
                new BillTermRow.History(
                        List.of(
                                new BillTermRow(
                                        bill.id(), null, new BigDecimal("600"), false, null),
                                new BillTermRow(
                                        bill.id(),
                                        APR.atDay(1),
                                        new BigDecimal("660"),
                                        false,
                                        null)));
        SaveUpPlan.Fund held = fund(JAN, "0", hundredEach(JAN, MAR), List.of(), step(JAN, "100"));
        assertThat(SaveUpPlan.steps(row, dearer, GBP, held, APR).getFirst())
                .isEqualTo(step(APR, "120.00"));
    }

    @Test
    void five_hundred_over_six_months_rounds_up_and_the_cap_absorbs_it() {
        BillTermRow.History five =
                new BillTermRow.History(
                        List.of(
                                new BillTermRow(
                                        bill.id(), null, new BigDecimal("500"), false, null)));
        SaveUpPlan.Fund start = fund(JAN, "0", Map.of(), List.of());
        assertThat(SaveUpPlan.steps(row, five, GBP, start, JAN).getFirst())
                .isEqualTo(step(JAN, "83.34"));
        Map<YearMonth, String> asides = new HashMap<>();
        for (YearMonth month = JAN; month.isBefore(JUN); month = month.plusMonths(1)) {
            asides.put(month, "83.34");
        }
        SaveUpPlan.Fund saving = fund(JAN, "0", asides, List.of(), step(JAN, "83.34"));
        assertThat(SaveUpPlan.figures(row, five, GBP, saving, JUN).planned().amount())
                .isEqualByComparingTo("83.30");
    }

    @Test
    void a_skipped_payment_counts_nothing_and_what_is_held_carries_on() {
        SaveUpPlan.Fund skipped =
                fund(JAN, "0", hundredEach(JAN, MAY), List.of(skipped(DUE)), step(JAN, "100"));
        assertThat(counts(skipped, JUN).amount()).isEqualByComparingTo("0");
        assertThat(SaveUpPlan.figures(row, terms, GBP, skipped, JUL).saved().amount())
                .isEqualByComparingTo("500");
    }

    @Test
    void paid_early_in_may_stores_what_was_held_then() {
        LocalDate early = LocalDate.of(2027, 5, 20);
        SaveUpPlan.Fund beforePaying =
                fund(JAN, "0", hundredEach(JAN, MAY), List.of(), step(JAN, "100"));
        assertThat(
                        SaveUpPlan.coveredAtPayment(row, terms, GBP, beforePaying, DUE, gbp("600"))
                                .amount())
                .isEqualByComparingTo("500");
        SaveUpPlan.Fund paid =
                fund(
                        JAN,
                        "0",
                        hundredEach(JAN, MAY),
                        List.of(paid(DUE, "600", early, "500")),
                        step(JAN, "100"));
        assertThat(counts(paid, JUN).amount()).isEqualByComparingTo("100");
    }

    @Test
    void the_figures_hold_their_promises_after_any_sequence() {
        Random random = new Random(212);
        for (int run = 0; run < 400; run++) {
            Map<YearMonth, String> asides = new HashMap<>();
            for (YearMonth month = JAN; !month.isAfter(JUN); month = month.plusMonths(1)) {
                int amount = random.nextInt(4) * 50;
                if (amount > 0) {
                    asides.put(month, Integer.toString(amount));
                }
            }
            String starting = Integer.toString(random.nextInt(4) * 100);
            List<BillOccurrence> recorded = new ArrayList<>();
            String paidAmount = Integer.toString(500 + random.nextInt(5) * 50);
            SaveUpPlan.Fund unpaid = fund(JAN, starting, asides, List.of(), step(JAN, "100"));
            Money covered =
                    SaveUpPlan.coveredAtPayment(row, terms, GBP, unpaid, DUE, gbp(paidAmount));
            if (random.nextBoolean()) {
                recorded.add(paid(DUE, paidAmount, DUE, covered.amount().toPlainString()));
            }
            SaveUpPlan.Fund fund = fund(JAN, starting, asides, recorded, step(JAN, "100"));
            BigDecimal sum = BigDecimal.ZERO;
            for (YearMonth month = JAN; !month.isAfter(JUN); month = month.plusMonths(1)) {
                SaveUpPlan.Figures figures = SaveUpPlan.figures(row, terms, GBP, fund, month);
                assertThat(figures.uncovered().amount().signum()).isNotNegative();
                assertThat(figures.covered().amount().signum()).isNotNegative();
                assertThat(figures.covered().amount())
                        .isLessThanOrEqualTo(figures.target().amount());
                sum = sum.add(figures.counts().amount());
            }
            assertThat(covered.amount()).isLessThanOrEqualTo(new BigDecimal(paidAmount));
            BigDecimal target =
                    recorded.isEmpty() ? new BigDecimal("600") : new BigDecimal(paidAmount);
            assertThat(sum)
                    .as("run %d", run)
                    .isGreaterThanOrEqualTo(target.subtract(new BigDecimal(starting)));
        }
    }
}
