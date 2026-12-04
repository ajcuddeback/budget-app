package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtTermsRow;
import com.budgetowl.debt.service.PayoffProjection.Ranked;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The ladder reads each month's terms from the row in force in it (ADR-0056): a change scheduled
 * for a later month starts there, and a debt whose terms never changed is projected exactly as it
 * always was.
 */
class PayoffLadderDatedTermsTest {

    private static final YearMonth FIRST = YearMonth.of(2026, 12);
    private static final YearMonth CHANGE = YearMonth.of(2027, 3);
    private static final UUID HOUSEHOLD = UUID.randomUUID();

    private final DebtTermsSolver solver = new DebtTermsSolver();
    private final PayoffLadder ladder = new PayoffLadder(solver);

    @Test
    void terms_that_are_the_same_in_every_month_project_what_a_plain_debt_does() {
        LadderDebt plain = debt(1, "Card", "3000.00", "20.000", "100.00", null);
        LadderDebt constant =
                debt(
                        1,
                        "Card",
                        "3000.00",
                        "20.000",
                        "100.00",
                        MonthlyTerms.constant(new BigDecimal("20.000"), money("100.00")));
        LadderDebt oneRow =
                debt(
                        1,
                        "Card",
                        "3000.00",
                        "20.000",
                        "100.00",
                        dated("20.000", "100.00", null, null));

        Ranked a = ranked(plain);
        Ranked b = ranked(constant);
        Ranked c = ranked(oneRow);

        assertThat(b.rungs().getFirst().months()).isEqualTo(a.rungs().getFirst().months());
        assertThat(c.rungs().getFirst().months()).isEqualTo(a.rungs().getFirst().months());
        assertThat(c.totalInterest()).isEqualTo(a.totalInterest());
    }

    @Test
    void a_rate_scheduled_for_march_is_charged_from_march_and_not_before() {
        LadderDebt plain = debt(1, "Card", "3000.00", "20.000", "100.00", null);
        LadderDebt cheaper =
                debt(
                        1,
                        "Card",
                        "3000.00",
                        "20.000",
                        "100.00",
                        dated("20.000", "100.00", "5.000", "100.00"));

        Ranked before = ranked(plain);
        Ranked after = ranked(cheaper);

        List<ProjectionMonth> was = before.rungs().getFirst().months();
        List<ProjectionMonth> now = after.rungs().getFirst().months();
        for (int index = 0; index < now.size(); index++) {
            ProjectionMonth row = now.get(index);
            if (row.month().isBefore(CHANGE)) {
                assertThat(row)
                        .as("%s is before the change", row.month())
                        .isEqualTo(was.get(index));
            }
        }
        ProjectionMonth march = now.get(CHANGE.getMonthValue() - FIRST.getMonthValue() + 12);
        assertThat(march.month()).isEqualTo(CHANGE);
        assertThat(march.interest())
                .as("charged at the new rate on the opening balance")
                .isEqualTo(solver.interestFor(march.balance(), new BigDecimal("5.000")));
        assertThat(after.totalInterest().compareTo(before.totalInterest())).isNegative();
    }

    @Test
    void a_minimum_scheduled_for_march_is_paid_from_march_and_the_months_budget_moves_with_it() {
        LadderDebt plain = debt(1, "Card", "9000.00", "10.000", "100.00", null);
        LadderDebt other = debt(2, "Loan", "2000.00", "4.000", "50.00", null);
        LadderDebt raised =
                debt(
                        1,
                        "Card",
                        "9000.00",
                        "10.000",
                        "100.00",
                        dated("10.000", "100.00", "10.000", "160.00"));

        Ranked baseline =
                ladder.project(
                                        PayoffStrategy.AVALANCHE,
                                        money("150.00"),
                                        List.of(plain, other),
                                        FIRST)
                                instanceof Ranked r
                        ? r
                        : null;
        Ranked changed =
                ladder.project(
                                        PayoffStrategy.AVALANCHE,
                                        money("150.00"),
                                        List.of(raised, other),
                                        FIRST)
                                instanceof Ranked r
                        ? r
                        : null;

        assertThat(baseline).isNotNull();
        assertThat(changed).isNotNull();
        PayoffProjection.Rung card = rung(changed, "Card");
        PayoffProjection.Rung was = rung(baseline, "Card");
        for (int index = 0; index < 3; index++) {
            assertThat(card.months().get(index)).isEqualTo(was.months().get(index));
        }
        ProjectionMonth march = card.months().get(3);
        assertThat(march.month()).isEqualTo(CHANGE);
        assertThat(march.amount())
                .as("the card's own payment is the new minimum, and the loan is paid what it was")
                .isEqualTo(money("160.00"));
        assertThat(rung(changed, "Loan").months().get(3))
                .isEqualTo(rung(baseline, "Loan").months().get(3));
    }

    @Test
    void a_change_scheduled_for_later_is_never_decided_by_the_early_exit() {
        // Nothing is paid and the rate outgrows it until a payment arrives in March: a ladder that
        // concluded "never clears" from this month's terms would be wrong about March.
        LadderDebt starts =
                debt(
                        1,
                        "Card",
                        "500.00",
                        "20.000",
                        "0.00",
                        dated("20.000", "0.00", "20.000", "200.00"));

        PayoffProjection projection =
                ladder.project(PayoffStrategy.AVALANCHE, money("0.00"), List.of(starts), FIRST);

        assertThat(projection).isInstanceOf(Ranked.class);
        assertThat(((Ranked) projection).rungs().getFirst().payoffMonth()).isNotNull();
    }

    @Test
    void a_row_scheduled_beyond_the_months_a_plan_covers_does_not_switch_off_the_early_exit() {
        // Nothing is ever paid and the interest outgrows it: the answer without iterating. A row in
        // the year 9999 changes nothing the projection computes, so it must not buy 600 months.
        DebtTermsRow first = DebtTermsRow.startingWith(HOUSEHOLD, BigDecimal.ZERO);
        first.enterApr(new BigDecimal("20.000"));
        DebtTermsRow far = DebtTermsRow.copyFrom(first, YearMonth.of(9999, 12));
        far.setMinimumPayment(new BigDecimal("500.00"));
        MonthlyTerms monthly =
                MonthlyTerms.dated(List.of(first, far), PayoffLadderDatedTermsTest::resolve);
        LadderDebt debt =
                new LadderDebt(
                        UUID.randomUUID(),
                        "Card",
                        money("500.00"),
                        new BigDecimal("20.000"),
                        money("0.00"),
                        null,
                        FirstMonth.untouched(money("0").currency()),
                        OwnPayments.minimumOnly(money("0.00")),
                        true,
                        monthly);

        assertThat(monthly.changesAfter(FIRST)).isTrue();
        assertThat(monthly.changesWithin(FIRST, PayoffLadder.MAX_MONTHS)).isFalse();
        assertThat(ladder.project(PayoffStrategy.AVALANCHE, money("0.00"), List.of(debt), FIRST))
                .isInstanceOf(PayoffProjection.None.class);
    }

    @Test
    void six_hundred_rows_over_six_hundred_months_are_looked_up_quickly() {
        DebtTermsRow first = DebtTermsRow.startingWith(HOUSEHOLD, new BigDecimal("100.00"));
        first.enterApr(new BigDecimal("12.000"));
        List<DebtTermsRow> rows = new java.util.ArrayList<>(List.of(first));
        for (int index = 1; index < 600; index++) {
            DebtTermsRow row = DebtTermsRow.copyFrom(first, FIRST.plusMonths(index));
            row.enterApr(new BigDecimal(index % 40 + ".000"));
            rows.add(row);
        }
        MonthlyTerms monthly = MonthlyTerms.dated(rows, PayoffLadderDatedTermsTest::resolve);

        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                java.time.Duration.ofSeconds(2),
                () -> {
                    BigDecimal sum = BigDecimal.ZERO;
                    for (int pass = 0; pass < 1_000; pass++) {
                        for (int month = 0; month < 600; month++) {
                            sum = sum.add(monthly.aprIn(FIRST.plusMonths(month)));
                        }
                    }
                    assertThat(sum.signum()).isPositive();
                });
        assertThat(monthly.aprIn(FIRST.plusMonths(41))).isEqualByComparingTo("1");
        assertThat(monthly.aprIn(FIRST.minusMonths(5))).isEqualByComparingTo("12");
        assertThat(monthly.nextChangeAfter(FIRST)).contains(FIRST.plusMonths(1));
    }

    private static MonthlyTerms.Resolved resolve(DebtTermsRow row) {
        return new MonthlyTerms.Resolved(
                apr(row.apr().orElseThrow().toPlainString()),
                money(row.minimumPayment().toPlainString()),
                OwnPayments.minimumOnly(money(row.minimumPayment().toPlainString())),
                null);
    }

    // ------------------------------------------------------------------------------ helpers

    private Ranked ranked(LadderDebt debt) {
        return (Ranked)
                ladder.project(
                        PayoffStrategy.AVALANCHE, debt.minimumPayment(), List.of(debt), FIRST);
    }

    private static PayoffProjection.Rung rung(Ranked ranked, String name) {
        return ranked.rungs().stream()
                .filter(rung -> rung.debt().name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static LadderDebt debt(
            int number,
            String name,
            String balance,
            String apr,
            String minimum,
            MonthlyTerms monthly) {
        return new LadderDebt(
                UUID.fromString("00000000-0000-0000-0000-%012d".formatted(number)),
                name,
                money(balance),
                new BigDecimal(apr),
                money(minimum),
                null,
                FirstMonth.untouched(money(balance).currency()),
                OwnPayments.minimumOnly(money(minimum)),
                true,
                monthly);
    }

    /** The first row, then one from March 2027 with a new rate and minimum, if any. */
    private static MonthlyTerms dated(
            String apr, String minimum, String laterApr, String laterMinimum) {
        DebtTermsRow first = DebtTermsRow.startingWith(HOUSEHOLD, new BigDecimal(minimum));
        first.enterApr(new BigDecimal(apr));
        java.util.ArrayList<DebtTermsRow> rows = new java.util.ArrayList<>(List.of(first));
        if (laterApr != null) {
            DebtTermsRow later = DebtTermsRow.copyFrom(first, CHANGE);
            later.enterApr(new BigDecimal(laterApr));
            later.setMinimumPayment(new BigDecimal(laterMinimum));
            rows.add(later);
        }
        return MonthlyTerms.dated(
                rows,
                row ->
                        new MonthlyTerms.Resolved(
                                apr(row.apr().orElseThrow().toPlainString()),
                                money(row.minimumPayment().toPlainString()),
                                OwnPayments.minimumOnly(
                                        money(row.minimumPayment().toPlainString())),
                                null));
    }

    private static DebtBalanceService.Rate apr(String apr) {
        return new DebtBalanceService.Rate(new BigDecimal(apr), TermSource.ENTERED, true);
    }

    private static Money money(String amount) {
        return Money.of(amount, "GBP");
    }
}
