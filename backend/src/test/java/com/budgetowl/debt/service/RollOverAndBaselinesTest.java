package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The roll-over in words, a debt that takes none, and the two baselines, each named exactly (#56;
 * docs/features/debt-plan.md, Rolling over, and Interest saved, and the two baselines).
 */
class RollOverAndBaselinesTest {

    private static final YearMonth JANUARY = YearMonth.of(2027, 1);

    private final DebtTermsSolver solver = new DebtTermsSolver();
    private final PayoffLadder ladder = new PayoffLadder(solver);

    /**
     * The owner's shape: a $218,454.93 mortgage at 5.625% with a $1,346.68 minimum below smaller,
     * dearer debts, and $500 extra. Every rung that takes roll-over starts receiving it in the
     * month the rung above clears, and from the month after it is paid the whole total less the
     * floors of the rungs still below it.
     */
    @Test
    void the_owners_mortgage_gets_4279_20_a_month_from_the_month_the_last_rung_above_clears() {
        LadderDebt card = debt(1, "Card", "3000.00", "24.000", "90.00");
        LadderDebt car = debt(2, "Car", "8000.00", "18.000", "240.00");
        LadderDebt suncoast = debt(3, "Suncoast", "60000.00", "12.000", "2102.52");
        LadderDebt mortgage = debt(4, "Mortgage", "218454.93", "5.625", "1346.68");
        // 90 + 240 + 2,102.52 + 1,346.68 = 3,779.20 of minimums, and $500 extra.
        Money total = usd("4279.20");

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                total,
                                List.of(mortgage, suncoast, car, card),
                                JANUARY);
        List<PayoffProjection.Rung> rungs = plan.rungs();
        assertThat(rungs)
                .extracting(rung -> rung.debt().name())
                .containsExactly("Card", "Car", "Suncoast", "Mortgage");

        assertThat(rungs.get(0).rollOver()).as("the top rung has the extra from month 1").isNull();
        assertRollOver(rungs.get(1), rungs.get(0), "830.00", "240.00", "590.00");
        assertRollOver(rungs.get(2), rungs.get(1), "2932.52", "2102.52", "830.00");
        assertRollOver(rungs.get(3), rungs.get(2), "4279.20", "1346.68", "2932.52");
        // The plan's debt-free month is the mortgage's, decades before its own minimum's.
        assertThat(plan.debtFreeMonth()).isEqualTo(rungs.get(3).payoffMonth());
        Projection alone =
                solver.project(
                        mortgage.balance(), mortgage.apr(), mortgage.minimumPayment(), JANUARY);
        assertThat(((Projection.Cleared) alone).payoffMonth())
                .isAfter(rungs.get(3).payoffMonth().plusYears(10));
    }

    private static void assertRollOver(
            PayoffProjection.Rung rung,
            PayoffProjection.Rung above,
            String amount,
            String own,
            String rolledIn) {
        PayoffProjection.RollOver rollOver = rung.rollOver();
        assertThat(rollOver).as(rung.debt().name()).isNotNull();
        assertThat(rollOver.from()).isEqualTo(above.payoffMonth());
        assertThat(rollOver.afterName()).isEqualTo(above.debt().name());
        assertThat(rollOver.amount()).isEqualTo(usd(amount));
        assertThat(rollOver.ownPayment()).isEqualTo(usd(own));
        assertThat(rollOver.rolledIn()).isEqualTo(usd(rolledIn));
        ProjectionMonth monthAfter =
                rung.months().get(rung.months().indexOf(rowIn(rung, rollOver.from())) + 1);
        assertThat(monthAfter.amount()).isEqualTo(usd(amount));
    }

    private static ProjectionMonth rowIn(PayoffProjection.Rung rung, YearMonth month) {
        return rung.months().stream()
                .filter(row -> row.month().equals(month))
                .findFirst()
                .orElseThrow();
    }

    /**
     * "No extra": the order at its minimums, freed minimums still rolling. By hand, $300 a month:
     *
     * <pre>
     *            A $300 @12% min 200          B $1,000 @12% min 100
     *   Jan   3.00 → 303.00, pays 200 → 103.00 | 10.00 → 1,010.00, pays 100   → 910.00
     *   Feb   1.03 → 104.03, pays 104.03 → 0    |  9.10 →   919.10, pays 195.97 → 723.13
     *   Mar                                     |  7.23 →   730.36, pays 300    → 430.36
     *   Apr                                     |  4.30 →   434.66, pays 300    → 134.66
     *   May                                     |  1.35 →   136.01, pays 136.01 → 0
     * </pre>
     */
    @Test
    void the_no_extra_baseline_rolls_freed_minimums_by_hand() {
        LadderDebt a = debt(1, "A", "300.00", "12.000", "200.00");
        LadderDebt b = debt(2, "B", "1000.00", "12.000", "100.00");

        PayoffProjection.Ranked noExtra =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE, usd("300.00"), List.of(b, a), JANUARY);

        assertThat(noExtra.rungs().get(0).payoffMonth()).isEqualTo(YearMonth.of(2027, 2));
        assertThat(noExtra.rungs().get(0).totalInterest()).isEqualTo(usd("4.03"));
        assertThat(noExtra.rungs().get(1).months())
                .extracting(ProjectionMonth::amount)
                .containsExactly(
                        usd("100.00"), usd("195.97"), usd("300.00"), usd("300.00"), usd("136.01"));
        assertThat(noExtra.rungs().get(1).totalInterest()).isEqualTo(usd("31.98"));
        assertThat(noExtra.debtFreeMonth()).isEqualTo(YearMonth.of(2027, 5));
        assertThat(noExtra.totalInterest()).isEqualTo(usd("36.01"));
    }

    /**
     * "Each debt at its own minimum": nothing rolls. By hand, $1,000 at 12% paid $500:
     *
     * <pre>
     *   Jan  10.00 → 1,010.00, pays 500 → 510.00
     *   Feb   5.10 →   515.10, pays 500 →  15.10
     *   Mar   0.15 →    15.25, pays 500 → cleared
     * </pre>
     *
     * Against a plan paying it $600 (Jan 10.00 → 410.00; Feb 4.10 → cleared), it saves $15.25 −
     * $14.10 = $1.15 and one month.
     */
    @Test
    void each_debt_at_its_own_minimum_is_its_own_projection_and_the_saving_is_a_subtraction() {
        LadderDebt debt = debt(1, "Loan", "1000.00", "12.000", "500.00");

        Projection baseline =
                solver.project(debt.balance(), debt.apr(), debt.minimumPayment(), JANUARY);
        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE, usd("600.00"), List.of(debt), JANUARY);
        InterestSaved saved =
                InterestSaved.of(
                        baseline,
                        plan.rungs().get(0).totalInterest(),
                        plan.rungs().get(0).payoffMonth());

        assertThat(((Projection.Cleared) baseline).totalInterest()).isEqualTo(usd("15.25"));
        assertThat(((Projection.Cleared) baseline).payoffMonth()).isEqualTo(YearMonth.of(2027, 3));
        assertThat(saved.planInterest()).isEqualTo(usd("14.10"));
        assertThat(saved.saved()).isEqualTo(usd("1.15"));
        assertThat(saved.monthsSooner()).isEqualTo(1);
    }

    @Test
    void freed_money_skips_a_debt_that_takes_no_roll_over_and_returns_when_none_is_left() {
        LadderDebt card = debt(1, "Card", "1000.00", "20.000", "100.00");
        LadderDebt mortgage =
                new LadderDebt(
                        id(2),
                        "Mortgage",
                        usd("50000.00"),
                        new BigDecimal("5.000"),
                        usd("400.00"),
                        null,
                        FirstMonth.untouched(usd("0").currency()),
                        OwnPayments.minimumOnly(usd("400.00")),
                        false);

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                usd("700.00"),
                                List.of(card, mortgage),
                                JANUARY);

        PayoffProjection.Rung mortgageRung = plan.rungs().get(1);
        YearMonth cardClears = plan.rungs().get(0).payoffMonth();
        assertThat(mortgageRung.rollOver()).isNull();
        for (ProjectionMonth row : mortgageRung.months().subList(0, 24)) {
            assertThat(row.amount()).as(row.month().toString()).isEqualTo(usd("400.00"));
        }
        assertThat(plan.returned()).isNotNull();
        assertThat(plan.returned().from()).isEqualTo(cardClears);
        assertThat(plan.returned().amount()).isEqualTo(usd("300.00"));
    }

    private static LadderDebt debt(
            int number, String name, String balance, String rate, String minimum) {
        return new LadderDebt(
                id(number), name, usd(balance), new BigDecimal(rate), usd(minimum), null);
    }

    private static UUID id(int number) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(number));
    }

    private static Money usd(String amount) {
        return Money.of(amount, "USD");
    }
}
