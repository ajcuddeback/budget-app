package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.budgetowl.common.CurrencyMismatchException;
import com.budgetowl.common.Money;
import com.budgetowl.domain.Samples;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The ladder as a unit: an order, an allocation and a roll-down, with no database and no context
 * (docs/features/debt-plan.md, Testing notes).
 *
 * <p>The three debts are the designs' shape — a card, a car loan and a student loan — but every
 * expected figure here is computed from the arithmetic. The canvas's own numbers do not reconcile
 * and are not fixtures.
 */
class PayoffLadderTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);
    private static final Money MONTHLY = money("905.00");
    private static final long SEED = 20261129L;

    private final PayoffLadder ladder = new PayoffLadder(new DebtTermsSolver());

    private final LadderDebt visa = debt(1, "Visa", "6180.00", "22.900", "185.00");
    private final LadderDebt car = debt(2, "Car loan", "10650.00", "6.490", "342.00");
    private final LadderDebt student = debt(3, "Student loan", "9650.00", "4.500", "118.00");

    private List<LadderDebt> threeDebts() {
        return List.of(car, student, visa);
    }

    // ------------------------------------------------------------------------- the order

    @Test
    void avalancheRanksByRateDescending() {
        assertThat(names(PayoffLadder.rank(PayoffStrategy.AVALANCHE, threeDebts())))
                .containsExactly("Visa", "Car loan", "Student loan");
    }

    @Test
    void snowballRanksByBalanceAscending() {
        assertThat(names(PayoffLadder.rank(PayoffStrategy.SNOWBALL, threeDebts())))
                .containsExactly("Visa", "Student loan", "Car loan");
    }

    @Test
    void avalancheBreaksARateTieOnTheSmallerBalance() {
        LadderDebt bigger = debt(4, "Bigger", "9000.00", "19.000", "100.00");
        LadderDebt smaller = debt(5, "Smaller", "3000.00", "19.000", "100.00");

        assertThat(names(PayoffLadder.rank(PayoffStrategy.AVALANCHE, List.of(bigger, smaller))))
                .containsExactly("Smaller", "Bigger");
    }

    @Test
    void snowballBreaksABalanceTieOnTheHigherRate() {
        LadderDebt cheaper = debt(4, "Cheaper", "4000.00", "7.000", "100.00");
        LadderDebt dearer = debt(5, "Dearer", "4000.00", "24.000", "100.00");

        assertThat(names(PayoffLadder.rank(PayoffStrategy.SNOWBALL, List.of(cheaper, dearer))))
                .containsExactly("Dearer", "Cheaper");
    }

    @Test
    void avalancheBreaksARateAndBalanceTieOnTheName() {
        LadderDebt zed = debt(4, "Zed", "4000.00", "19.000", "100.00");
        LadderDebt alpha = debt(5, "Alpha", "4000.00", "19.000", "100.00");

        assertThat(names(PayoffLadder.rank(PayoffStrategy.AVALANCHE, List.of(zed, alpha))))
                .containsExactly("Alpha", "Zed");
    }

    @Test
    void theOrderIsTotalEvenWhenTheRateTheBalanceAndTheNameAllTie() {
        LadderDebt first = debt(1, "Same", "4000.00", "19.000", "100.00");
        LadderDebt second = debt(2, "Same", "4000.00", "19.000", "100.00");

        List<LadderDebt> oneWay =
                PayoffLadder.rank(PayoffStrategy.AVALANCHE, List.of(first, second));
        List<LadderDebt> theOther =
                PayoffLadder.rank(PayoffStrategy.AVALANCHE, List.of(second, first));

        assertThat(oneWay)
                .as("the ladder must not reshuffle between two reads of the same data")
                .isEqualTo(theOther);
    }

    @Test
    void customOrderPlacesTheHouseholdsDebtsFirstAndTheRestByAvalanche() {
        LadderDebt placed =
                new LadderDebt(
                        id(9),
                        "Placed last by the household",
                        money("500.00"),
                        new BigDecimal("29.000"),
                        money("50.00"),
                        1);

        List<LadderDebt> ranked =
                PayoffLadder.rank(PayoffStrategy.CUSTOM, List.of(car, student, visa, placed));

        assertThat(names(ranked))
                .containsExactly(
                        "Placed last by the household", "Visa", "Car loan", "Student loan");
    }

    // -------------------------------------------------------------------- the allocation

    @Test
    void theSurplusGoesToRungOneOnly() {
        PayoffProjection.Ranked plan = avalanche();

        assertThat(plan.rungs().get(0).minimum()).isEqualTo(money("185.00"));
        assertThat(plan.rungs().get(0).extra()).isEqualTo(money("260.00"));
        assertThat(plan.rungs().get(0).monthlyAmount()).isEqualTo(money("445.00"));
        assertThat(plan.rungs().get(1).extra()).isEqualTo(Money.zero(GBP));
        assertThat(plan.rungs().get(2).extra()).isEqualTo(Money.zero(GBP));
    }

    @Test
    void everyRungBelowTheFirstPaysItsMinimumUntilTheRungAboveClears() {
        PayoffProjection.Ranked plan = avalanche();
        int firstWin = plan.rungs().get(0).months().size();

        for (int month = 1; month < firstWin; month++) {
            assertThat(plan.rungs().get(1).months().get(month - 1).amount())
                    .as("month %d", month)
                    .isEqualTo(money("342.00"));
            assertThat(plan.rungs().get(2).months().get(month - 1).amount())
                    .as("month %d", month)
                    .isEqualTo(money("118.00"));
        }
    }

    @Test
    void aClearedRungsMinimumAndTheSurplusRollDownToTheNextRung() {
        PayoffProjection.Ranked plan = avalanche();

        // The Visa clears in month 17, so from month 18 the car loan pays its own 342, the Visa's
        // 185 and the 260 of surplus.
        assertThat(plan.rungs().get(0).months()).hasSize(17);
        assertThat(plan.rungs().get(1).months().get(17).amount()).isEqualTo(money("787.00"));
        assertThat(plan.rungs().get(2).months().get(17).amount())
                .as("rung 3 still waits its turn")
                .isEqualTo(money("118.00"));
    }

    @Test
    void theMonthlyAmountIsSpentExactlyInEveryMonthButTheLast() {
        PayoffProjection.Ranked plan = avalanche();
        int lastMonth =
                plan.rungs().stream().mapToInt(rung -> rung.months().size()).max().orElseThrow();

        for (int month = 1; month < lastMonth; month++) {
            Money spent = Money.zero(GBP);
            for (PayoffProjection.Rung rung : plan.rungs()) {
                if (rung.months().size() >= month) {
                    spent = spent.plus(rung.months().get(month - 1).amount());
                }
            }
            assertThat(spent).as("month %d", month).isEqualTo(MONTHLY);
        }
    }

    @Test
    void noRungIsEverPaidMoreThanItOwes() {
        for (PayoffProjection.Rung rung : avalanche().rungs()) {
            for (ProjectionMonth row : rung.months()) {
                assertThat(row.balanceAfter().isNegative())
                        .as("%s, month %d", rung.debt().name(), row.monthNumber())
                        .isFalse();
            }
        }
    }

    @Test
    void everyRowKeepsInterestPlusPrincipalEqualToTheAmount() {
        for (PayoffProjection.Rung rung : avalanche().rungs()) {
            for (ProjectionMonth row : rung.months()) {
                assertThat(row.interest().plus(row.principal())).isEqualTo(row.amount());
            }
        }
    }

    // ------------------------------------------------------------------------ the output

    @Test
    void projectsAPayoffMonthForEveryRungAndADebtFreeMonthForThePlan() {
        PayoffProjection.Ranked plan = avalanche();

        assertThat(plan.rungs().get(0).payoffMonth()).isEqualTo(YearMonth.of(2028, 4));
        assertThat(plan.rungs().get(1).payoffMonth()).isEqualTo(YearMonth.of(2028, 11));
        assertThat(plan.rungs().get(2).payoffMonth()).isEqualTo(YearMonth.of(2029, 8));
        assertThat(plan.debtFreeMonth())
                .as("the latest of the per-debt payoff months")
                .isEqualTo(YearMonth.of(2029, 8));
        assertThat(plan.clearsEveryDebt()).isTrue();
    }

    @Test
    void theFirstWinIsRungOnesPayoffMonth() {
        PayoffProjection.Ranked plan = avalanche();

        assertThat(plan.firstWinMonth()).isEqualTo(plan.rungs().get(0).payoffMonth());
    }

    @Test
    void thePlansTotalInterestIsTheSumOfTheRungs() {
        PayoffProjection.Ranked plan = avalanche();

        Money summed = Money.zero(GBP);
        for (PayoffProjection.Rung rung : plan.rungs()) {
            summed = summed.plus(rung.totalInterest());
        }
        // Visa 1069.36 (17 months at 445, as in DebtTermsSolverTest) + car loan 877.35 + student
        // loan 914.75, each a sum of interest figures rounded to the penny = 2861.46.
        assertThat(plan.totalInterest()).isEqualTo(summed).isEqualTo(money("2861.46"));
    }

    @Test
    void avalancheAndSnowballDifferOnlyInOrder() {
        PayoffProjection.Ranked snowball =
                (PayoffProjection.Ranked)
                        ladder.project(PayoffStrategy.SNOWBALL, MONTHLY, threeDebts(), DECEMBER);

        // The same debts, in the snowball order, told to the engine as a custom order: if the
        // strategy changed anything but the order, these two could not agree.
        List<LadderDebt> placedBySnowball = new ArrayList<>();
        for (int rung = 0; rung < snowball.rungs().size(); rung++) {
            LadderDebt original = snowball.rungs().get(rung).debt();
            placedBySnowball.add(
                    new LadderDebt(
                            original.id(),
                            original.name(),
                            original.balance(),
                            original.apr(),
                            original.minimumPayment(),
                            rung + 1));
        }
        PayoffProjection.Ranked asCustom =
                (PayoffProjection.Ranked)
                        ladder.project(PayoffStrategy.CUSTOM, MONTHLY, placedBySnowball, DECEMBER);

        assertThat(asCustom.totalInterest()).isEqualTo(snowball.totalInterest());
        assertThat(asCustom.debtFreeMonth()).isEqualTo(snowball.debtFreeMonth());
        assertThat(asCustom.rungs().stream().map(PayoffProjection.Rung::payoffMonth).toList())
                .isEqualTo(
                        snowball.rungs().stream().map(PayoffProjection.Rung::payoffMonth).toList());
    }

    @Test
    void avalancheCostsNoMoreInterestThanSnowballForTheSameMonthlyAmount() {
        PayoffProjection.Ranked snowball =
                (PayoffProjection.Ranked)
                        ladder.project(PayoffStrategy.SNOWBALL, MONTHLY, threeDebts(), DECEMBER);

        // Visa 1069.36 + student loan 803.64 + car loan 1039.62 = 2912.62, against avalanche's
        // 2861.46. The Visa is first in both orders, so its 1069.36 is common to both.
        assertThat(avalanche().totalInterest()).isLessThanOrEqualTo(snowball.totalInterest());
        assertThat(snowball.totalInterest()).isEqualTo(money("2912.62"));
    }

    @Test
    void adr0036sCounterexampleCostsLessUnderAvalancheBecauseTheOvershootFlowsDown() {
        // ADR-0036's worked case, which costs avalanche pounds if a clearing rung keeps its whole
        // allocation. 1196.45 a month, so 856.55 of surplus over two 169.95 minimums:
        //   avalanche, B first: B 1298.52 → 11.33, pays 1026.50, 283.35 left; A 858.46 → 6.90,
        //     pays 169.95, 695.41 left. Month 2: B 283.35 → 2.47, A 695.41 → 5.59; both clear.
        //     11.33 + 2.47 + 6.90 + 5.59 = 26.29
        //   snowball, A first: A → 6.90 and clears on 865.36, the 161.14 it did not need flowing
        //     to B, which pays 331.09 on 1298.52 + 11.33 and has 978.76 left; month 2 → 8.54.
        //     6.90 + 11.33 + 8.54 = 26.77
        LadderDebt a = debt(12, "A", "858.46", "9.645", "169.95");
        LadderDebt b = debt(13, "B", "1298.52", "10.474", "169.95");

        Money avalanche = totalInterest(PayoffStrategy.AVALANCHE, money("1196.45"), List.of(a, b));
        Money snowball = totalInterest(PayoffStrategy.SNOWBALL, money("1196.45"), List.of(a, b));

        assertThat(avalanche).isEqualTo(money("26.29"));
        assertThat(snowball).isEqualTo(money("26.77"));
    }

    @Test
    void penniesOfRoundingCanPutSnowballAheadWhenTheRatesAreAlmostEqual() {
        // Interest is rounded to the penny every month, so "avalanche never costs more" holds to
        // within rounding and no further. A at 110.00 / 20.3% / min 30, B at 100.00 / 20.1% / min
        // 50, 97.00 a month (17 surplus):
        //   avalanche, A first: A 1.86 + 1.10 + 0.32 = 3.28, B 1.68 + 0.87 + 0.04 = 2.59 → 5.87
        //     (110.00×20.3÷1200 = 1.8608 → 1.86; 100.00×20.1÷1200 = 1.675 → 1.68; then on
        //      64.86 → 1.10, 51.68 → 0.87; on 18.96 → 0.32, 2.55 → 0.04; both clear in month 3)
        //   snowball, B first:  B 1.68 + 0.58 = 2.26, A 1.86 + 1.38 + 0.36 = 3.60 → 5.86
        //     (B on 34.68 → 0.58 and clears in month 2; A on 81.86 → 1.38, on 21.50 → 0.36)
        // A penny the other way. At four places the same ladder was 5.8619 against 5.8651.
        LadderDebt a = debt(10, "A", "110.00", "20.300", "30.00");
        LadderDebt b = debt(11, "B", "100.00", "20.100", "50.00");

        Money avalanche = totalInterest(PayoffStrategy.AVALANCHE, money("97.00"), List.of(a, b));
        Money snowball = totalInterest(PayoffStrategy.SNOWBALL, money("97.00"), List.of(a, b));

        assertThat(avalanche).isEqualTo(money("5.87"));
        assertThat(snowball).isEqualTo(money("5.86"));
    }

    /**
     * ADR-0036's property, stated to the precision the arithmetic has.
     *
     * <p>Interest is rounded to the penny once per debt per month, and two orders round different
     * balances, so where two rates are almost equal the rounding can outweigh the rate difference
     * and put snowball a few pennies ahead ({@link
     * #penniesOfRoundingCanPutSnowballAheadWhenTheRatesAreAlmostEqual}).
     *
     * <p>The tolerance is the first-order size of that rounding: each total is a sum of one
     * interest figure per rung per month, each within half a penny of the figure it rounds, so the
     * two totals can be pulled apart by at most half a penny per rung-month of the two plans
     * together. That is an argument, not a proof — a rounded balance compounds — so it was checked
     * against an independent model over about 37,000 ladders weighted towards almost-equal rates,
     * where the largest inversion was 85% of it ($3.78 over 324 months, two debts 0.03 points apart
     * with minimums barely above the interest). It is not a licence for pounds: an overshoot thrown
     * away the month a rung clears, the failure ADR-0036 exists to rule out, still fails.
     */
    static Stream<Arguments> edgeLadders() {
        return Stream.of(
                Arguments.of(
                        "the designs' three debts on their minimums",
                        List.of(
                                debt(1, "Visa", "6180.00", "22.900", "185.00"),
                                debt(2, "Car loan", "10650.00", "6.490", "342.00"),
                                debt(3, "Student loan", "9650.00", "4.500", "118.00")),
                        0),
                Arguments.of(
                        "the designs' three debts with three times the minimums spare",
                        List.of(
                                debt(1, "Visa", "6180.00", "22.900", "185.00"),
                                debt(2, "Car loan", "10650.00", "6.490", "342.00"),
                                debt(3, "Student loan", "9650.00", "4.500", "118.00")),
                        300),
                Arguments.of(
                        "two rates 0.2 points apart",
                        List.of(
                                debt(10, "A", "110.00", "20.300", "30.00"),
                                debt(11, "B", "100.00", "20.100", "50.00")),
                        21),
                Arguments.of(
                        "two rates 0.03 points apart, minimums barely above the interest",
                        List.of(
                                debt(40, "Debt 40", "10000.00", "20.000", "170.00"),
                                debt(41, "Debt 41", "9000.00", "20.030", "152.00")),
                        0),
                Arguments.of(
                        "a zero rate beside the highest",
                        List.of(
                                debt(50, "Debt 50", "40000.00", "0.000", "445.00"),
                                debt(51, "Debt 51", "100.00", "34.999", "5.00")),
                        0),
                Arguments.of(
                        "four debts at one rate",
                        List.of(
                                debt(60, "Debt 60", "100.00", "12.000", "5.00"),
                                debt(61, "Debt 61", "2500.00", "12.000", "125.00"),
                                debt(62, "Debt 62", "18000.00", "12.000", "900.00"),
                                debt(63, "Debt 63", "40000.00", "12.000", "2000.00")),
                        1));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("edgeLadders")
    void avalancheCostsNoMoreInterestThanSnowballBeyondRoundingForAnyLadder(
            String ladderName, List<LadderDebt> debts, int surplusPercent) {
        assertThat(avalancheCostsNoMoreBeyondRounding(debts, surplusPercent, ladderName))
                .as("the edge ladder '%s' must clear under both orders", ladderName)
                .isTrue();
    }

    @Test
    void avalancheCostsNoMoreInterestThanSnowballBeyondRoundingForEverySampledLadder() {
        Random random = new Random(SEED);
        int cleared = 0;
        for (int sample = 0; sample < 150; sample++) {
            List<LadderDebt> debts = sampledLadder(random);
            int surplusPercent = random.nextInt(0, 301);
            if (!distinctNames(debts)) {
                continue;
            }

            if (avalancheCostsNoMoreBeyondRounding(
                    debts, surplusPercent, "seed " + SEED + ", sample " + sample)) {
                cleared++;
            }
        }
        assertThat(cleared).as("seed %d: ladders that cleared", SEED).isGreaterThan(110);
    }

    /** False, asserting nothing, when either order leaves a debt that never clears. */
    private boolean avalancheCostsNoMoreBeyondRounding(
            List<LadderDebt> debts, int surplusPercent, String context) {
        Money minimums = Money.zero(GBP);
        for (LadderDebt debt : debts) {
            minimums = minimums.plus(debt.minimumPayment());
        }
        Money monthly =
                minimums.plus(
                        Money.of(
                                minimums.amount()
                                        .multiply(BigDecimal.valueOf(surplusPercent))
                                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_EVEN),
                                GBP));

        PayoffProjection avalanche =
                ladder.project(PayoffStrategy.AVALANCHE, monthly, debts, DECEMBER);
        PayoffProjection snowball =
                ladder.project(PayoffStrategy.SNOWBALL, monthly, debts, DECEMBER);
        if (!(avalanche instanceof PayoffProjection.Ranked a && a.clearsEveryDebt())
                || !(snowball instanceof PayoffProjection.Ranked b && b.clearsEveryDebt())) {
            return false;
        }

        int rungMonths =
                rungMonths((PayoffProjection.Ranked) avalanche)
                        + rungMonths((PayoffProjection.Ranked) snowball);
        Money rounding = money("0.005").times(rungMonths);
        assertThat(((PayoffProjection.Ranked) avalanche).totalInterest())
                .as(
                        "%s: %s paying %s. Attacking the highest rate first is never the more"
                                + " expensive order",
                        context, debts, monthly)
                .isLessThanOrEqualTo(
                        ((PayoffProjection.Ranked) snowball).totalInterest().plus(rounding));
        return true;
    }

    /** One per row of the plan: every month each rung carried a balance, and so was rounded. */
    private static int rungMonths(PayoffProjection.Ranked plan) {
        return plan.rungs().stream().mapToInt(rung -> rung.months().size()).sum();
    }

    private Money totalInterest(PayoffStrategy strategy, Money monthly, List<LadderDebt> debts) {
        return ((PayoffProjection.Ranked) ladder.project(strategy, monthly, debts, DECEMBER))
                .totalInterest();
    }

    // ------------------------------------------------------------------ the awkward cases

    @Test
    void aMonthlyAmountBelowTheSumOfTheMinimumsIsAProgrammingError() {
        // A plan's total is its minimums plus an extra that is never negative.
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                ladder.project(
                                        PayoffStrategy.AVALANCHE,
                                        money("644.99"),
                                        threeDebts(),
                                        DECEMBER));
    }

    @Test
    void debtsWithNoMinimumAndNoExtraNeverClear() {
        PayoffProjection plan =
                ladder.project(
                        PayoffStrategy.AVALANCHE,
                        money("0.00"),
                        List.of(debt(1, "Family loan", "2000.00", "0", "0.00")),
                        DECEMBER);

        assertThat(plan).isEqualTo(new PayoffProjection.None(Projection.Reason.NEVER_CLEARS));
    }

    @Test
    void anOwnExtraBelowAPennyThatEveryBalancesInterestOutgrowsIsAnsweredWithoutIterating() {
        // The plan pays nothing but a hundredth of a penny of one debt's own extra, and at 1% on
        // £100 a month's interest is £0.08: no balance can ever fall.
        LadderDebt dust =
                new LadderDebt(
                        id(1),
                        "Dust",
                        money("100.00"),
                        new BigDecimal("1.000"),
                        money("0.00"),
                        null,
                        FirstMonth.untouched(GBP),
                        new OwnPayments(money("0.00"), null, null, money("0.0001")));
        LadderDebt other = debt(2, "Other", "100.00", "1.000", "0.00");

        assertThat(
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("0.00"),
                                List.of(dust, other),
                                DECEMBER))
                .isEqualTo(new PayoffProjection.None(Projection.Reason.NEVER_CLEARS));
    }

    @Test
    void anOwnExtraThatCanReduceABalanceIsIteratedEvenWhenItIsBelowAPenny() {
        // At 0% the same hundredth of a penny does reduce the balance, so there is no shortcut:
        // the ladder runs its cap and ranks the debt, with no payoff month.
        LadderDebt interestFree =
                new LadderDebt(
                        id(1),
                        "Interest-free",
                        money("100.00"),
                        BigDecimal.ZERO,
                        money("0.00"),
                        null,
                        FirstMonth.untouched(GBP),
                        new OwnPayments(money("0.00"), null, null, money("0.0001")));

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("0.00"),
                                List.of(interestFree),
                                DECEMBER);

        assertThat(plan.rungs().get(0).payoffMonth()).isNull();
        assertThat(plan.rungs().get(0).months()).hasSize(PayoffLadder.MAX_MONTHS);
    }

    @Test
    void anUnderwaterDebtAtARealMinimumStillGetsItsRung() {
        // Its payment does not cover its interest either, but it is a penny and more: the plan
        // still ranks it, so the household can see what it is paying.
        PayoffProjection plan =
                ladder.project(
                        PayoffStrategy.AVALANCHE,
                        money("100.00"),
                        List.of(debt(1, "Underwater", "6180.00", "22.900", "100.00")),
                        DECEMBER);

        assertThat(plan).isInstanceOf(PayoffProjection.Ranked.class);
    }

    @Test
    void aDebtWithNoMinimumGetsTheExtraWhenItIsItsTurn() {
        LadderDebt card = debt(1, "Card", "250.00", "20", "100.00");
        LadderDebt family = debt(2, "Family loan", "1000.00", "0", "0.00");

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("150.00"),
                                List.of(card, family),
                                DECEMBER);

        assertThat(rungFor(plan, card.id()).payoffMonth()).isEqualTo(DECEMBER.plusMonths(1));
        PayoffProjection.Rung loan = rungFor(plan, family.id());
        assertThat(loan.months().get(0).amount()).isEqualTo(money("0.00"));
        assertThat(loan.months().get(1).amount().isPositive())
                .as("the card's minimum and the extra roll down in the month it clears")
                .isTrue();
        assertThat(loan.payoffMonth()).isNotNull();
    }

    @Test
    void aMonthlyAmountEqualToTheMinimumsIsAPlanWithNoSurplus() {
        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE, money("645.00"), threeDebts(), DECEMBER);

        assertThat(plan.rungs().get(0).extra()).isEqualTo(Money.zero(GBP));
        assertThat(plan.rungs().get(0).monthlyAmount()).isEqualTo(money("185.00"));
    }

    @Test
    void aDebtThatNeverClearsLeavesThePlanWithoutADebtFreeMonthAndTheOthersWithDates() {
        LadderDebt underwater = debt(7, "Payday loan", "1000000.00", "29.990", "1.00");
        LadderDebt small = debt(8, "Store card", "500.00", "0.000", "100.00");

        PayoffProjection.Ranked plan =
                assertTimeoutPreemptively(
                        Duration.ofSeconds(10),
                        () ->
                                (PayoffProjection.Ranked)
                                        ladder.project(
                                                PayoffStrategy.AVALANCHE,
                                                money("101.00"),
                                                List.of(underwater, small),
                                                DECEMBER));

        assertThat(plan.rungs().get(0).debt().name()).isEqualTo("Payday loan");
        assertThat(plan.rungs().get(0).payoffMonth()).isNull();
        assertThat(plan.rungs().get(0).clears()).isFalse();
        assertThat(plan.rungs().get(0).months())
                .as("the simulation stops at the cap rather than running on")
                .hasSize(PayoffLadder.MAX_MONTHS);
        assertThat(plan.rungs().get(1).payoffMonth())
                .as("a plan that refuses to render because one debt is underwater is useless")
                .isEqualTo(YearMonth.of(2027, 4));
        assertThat(plan.debtFreeMonth()).isNull();
        assertThat(plan.clearsEveryDebt()).isFalse();
    }

    @Test
    void refusesALadderWithNoDebts() {
        assertThatThrownBy(
                        () ->
                                ladder.project(
                                        PayoffStrategy.AVALANCHE, MONTHLY, List.of(), DECEMBER))
                .as("a household with no debt gets an empty state, not a plan of nothing")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesALadderThatMixesCurrencies() {
        LadderDebt inEuros =
                new LadderDebt(
                        id(6),
                        "Euro card",
                        Money.of("1000.00", "EUR"),
                        new BigDecimal("12.000"),
                        Money.of("50.00", "EUR"),
                        null);

        assertThatThrownBy(
                        () ->
                                ladder.project(
                                        PayoffStrategy.AVALANCHE,
                                        MONTHLY,
                                        List.of(visa, inEuros),
                                        DECEMBER))
                .as("the plan's totals are per currency; a converted figure is never an input")
                .isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void refusesADebtThatIsAlreadyPaidOff() {
        assertThatThrownBy(() -> debt(9, "Settled", "0.00", "12.000", "50.00"))
                .as("a debt at zero has left the ladder")
                .isInstanceOf(IllegalArgumentException.class);
    }

    // -------------------------------------------------------------------------- fixtures

    /** Two to four debts, each with a minimum of a twentieth to a ninetieth of its balance. */
    private static List<LadderDebt> sampledLadder(Random random) {
        int size = random.nextInt(2, 5);
        List<LadderDebt> debts = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            BigDecimal balance = Samples.decimal(random, "100.00", "40000.00", 2);
            BigDecimal rate = Samples.decimal(random, "0.000", "34.999", 3);
            int fraction = random.nextInt(20, 91);
            int number = random.nextInt(1, 1000);
            debts.add(
                    new LadderDebt(
                            id(number),
                            "Debt " + number,
                            Money.of(balance, GBP),
                            rate,
                            Money.of(
                                    balance.divide(
                                            BigDecimal.valueOf(fraction), 2, RoundingMode.CEILING),
                                    GBP),
                            null));
        }
        return debts;
    }

    private boolean distinctNames(List<LadderDebt> debts) {
        return debts.stream().map(LadderDebt::name).distinct().count() == debts.size();
    }

    private PayoffProjection.Ranked avalanche() {
        return (PayoffProjection.Ranked)
                ladder.project(PayoffStrategy.AVALANCHE, MONTHLY, threeDebts(), DECEMBER);
    }

    // ------------------------------------------- once per debt per month (ADR-0043)

    @Test
    void aDebtWhoseMonthIsAlreadyBookedIsChargedNoInterestInMonthOne() {
        LadderDebt booked = booked(visa, visa.balance());

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, booked),
                                DECEMBER);

        PayoffProjection.Rung rung = rungFor(plan, visa.id());
        assertThat(rung.months().get(0).interest()).isEqualTo(money("0.00"));
        assertThat(rung.months().get(1).interest().isPositive())
                .as("only month 1 is booked; month 2 is charged as ever")
                .isTrue();
        assertThat(rungFor(plan, car.id()).months().get(0).interest().isPositive())
                .as("the other debts' month 1 is untouched")
                .isTrue();
    }

    @Test
    void aSurplusThatIsTheMonthsFirstPaymentNeverMovesThePayoffLaterNorRaisesTheInterest() {
        // The canvas Visa: £6,180.00 at 22.9%, £63 of surplus as the month's first payment. It
        // carries the month's £117.94, so the balance it leaves is £6,234.94 — higher than now —
        // but the month is then booked and the plan charges it no second month of interest.
        Money monthsInterest = money("117.94");
        Money after = visa.balance().plus(monthsInterest).minus(money("63.00"));
        assertThat(after).isEqualTo(money("6234.94"));

        PayoffProjection.Ranked now = avalanche();
        PayoffProjection.Ranked with =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, booked(visa, after)),
                                DECEMBER);

        assertThat(rungFor(with, visa.id()).payoffMonth())
                .isBeforeOrEqualTo(rungFor(now, visa.id()).payoffMonth());
        assertThat(with.debtFreeMonth()).isBeforeOrEqualTo(now.debtFreeMonth());
        assertThat(with.totalInterest().plus(monthsInterest))
                .as("the interest the surplus booked, plus what the plan still projects")
                .isLessThanOrEqualTo(now.totalInterest());
    }

    @ParameterizedTest
    @CsvSource({
        // surplus in pounds, whether the month's interest is already booked
        "1, true",
        "1, false",
        "117, false", // just under the month's £117.94 of interest
        "118, false", // just over it
        "117, true",
        "118, true",
        "445, false", // the Visa's whole allocation
        "905, true", // the whole monthly amount
        "2000, true",
        "2000, false"
    })
    void aOneOffPaymentNeverMovesThePayoffLaterWhicheverWayItsMonthIsBooked(
            int surplusPounds, boolean alreadyBooked) {
        assertOneOffPaymentNeverLater(surplusPounds, alreadyBooked, "edge case");
    }

    @Test
    void aSampledOneOffPaymentNeverMovesThePayoffLaterWhicheverWayItsMonthIsBooked() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < 200; sample++) {
            int surplusPounds = random.nextInt(1, 2_001);
            boolean alreadyBooked = random.nextBoolean();

            assertOneOffPaymentNeverLater(
                    surplusPounds, alreadyBooked, "seed " + SEED + ", sample " + sample);
        }
    }

    private void assertOneOffPaymentNeverLater(
            int surplusPounds, boolean alreadyBooked, String context) {
        Money surplus = money(surplusPounds + ".00");
        Money monthsInterest = new DebtTermsSolver().interestFor(visa.balance(), visa.apr());
        // Already booked: the surplus is all principal. Not yet: it carries the month's interest
        // and books the month. Either way the plan after it charges this month nothing more.
        Money after =
                alreadyBooked
                        ? visa.balance().minus(surplus)
                        : visa.balance().plus(monthsInterest).minus(surplus);
        LadderDebt before = alreadyBooked ? booked(visa, visa.balance()) : visa;

        PayoffProjection.Ranked now =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, before),
                                DECEMBER);
        PayoffProjection.Ranked with =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, booked(visa, after)),
                                DECEMBER);

        String input =
                "%s: £%d surplus, month %s booked"
                        .formatted(context, surplusPounds, alreadyBooked ? "already" : "not yet");
        assertThat(rungFor(with, visa.id()).payoffMonth())
                .as(input)
                .isBeforeOrEqualTo(rungFor(now, visa.id()).payoffMonth());
        Money booked = alreadyBooked ? money("0.00") : monthsInterest;
        assertThat(with.totalInterest().plus(booked))
                .as(input)
                .isLessThanOrEqualTo(now.totalInterest());
    }

    // ------------------------------------ month 1 counts what is already paid (ADR-0043)

    @Test
    void aMonthAlreadyPaidPlansOnlyWhatIsStillToCome() {
        // The Visa's $445 for this month is recorded (it booked the month's interest), so month 1
        // plans only the $460 still to come: the car's and the student loan's minimums.
        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, paid(visa, "445.00")),
                                DECEMBER);

        PayoffProjection.Rung rung = rungFor(plan, visa.id());
        assertThat(rung.months().get(0).amount()).isEqualTo(money("0.00"));
        assertThat(rung.months().get(0).interest()).isEqualTo(money("0.00"));
        assertThat(rung.months().get(1).amount()).isEqualTo(money("445.00"));
        assertThat(rung.extra())
                .as("the standing allocation is still $185 + $260; only this month is netted")
                .isEqualTo(money("260.00"));
        assertThat(monthOneSpend(plan)).isEqualTo(money("460.00"));
    }

    @Test
    void overpayingTheMonthPlansNothingMoreForItAndStillMeetsTheOtherMinimums() {
        // $700 to the Visa this month is more than its $445: month 1 plans it nothing, never a
        // negative payment, and the other debts' minimums are still owed and still planned. Month
        // 2 is the whole $905 again: the overpayment is in the balance already, not carried.
        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, paid(visa, "700.00")),
                                DECEMBER);

        assertThat(rungFor(plan, visa.id()).months().get(0).amount()).isEqualTo(money("0.00"));
        assertThat(rungFor(plan, car.id()).months().get(0).amount()).isEqualTo(money("342.00"));
        assertThat(rungFor(plan, student.id()).months().get(0).amount()).isEqualTo(money("118.00"));
        assertThat(rungFor(plan, visa.id()).months().get(1).amount()).isEqualTo(money("445.00"));
    }

    @Test
    void bothStrategiesPutTheSameCashIntoAPartlyPaidMonth() {
        // $300 already paid to the student loan: rung 3 under avalanche, rung 2 under snowball.
        // Netting each debt's own allocation would make the month's cash depend on where the paid
        // debt sits in each order; netting the month's amount gives both orders the same $605.
        List<LadderDebt> debts = List.of(car, paid(student, "300.00"), visa);
        PayoffProjection.Ranked avalanche =
                (PayoffProjection.Ranked)
                        ladder.project(PayoffStrategy.AVALANCHE, MONTHLY, debts, DECEMBER);
        PayoffProjection.Ranked snowball =
                (PayoffProjection.Ranked)
                        ladder.project(PayoffStrategy.SNOWBALL, MONTHLY, debts, DECEMBER);

        assertThat(monthOneSpend(avalanche)).isEqualTo(money("605.00"));
        assertThat(monthOneSpend(snowball)).isEqualTo(money("605.00"));
        assertThat(avalanche.totalInterest())
                .isLessThanOrEqualTo(snowball.totalInterest().plus(money("1.00")));
    }

    @ParameterizedTest
    @CsvSource({
        // surplus in pounds, already paid this month in pounds
        "1, 0",
        "1, 900",
        "2000, 0",
        "2000, 900",
        "118, 445",
        "445, 444",
        "445, 445",
        "905, 446"
    })
    void countingTheMonthAsPaidNeverMovesTheSurplusPayoffLater(
            int surplusPounds, int alreadyPaidPounds) {
        assertCountingTheMonthAsPaidNeverLater(surplusPounds, alreadyPaidPounds, "edge case");
    }

    @Test
    void countingAnySampledMonthAsPaidNeverMovesTheSurplusPayoffLater() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < 200; sample++) {
            int surplusPounds = random.nextInt(1, 2_001);
            int alreadyPaidPounds = random.nextInt(0, 901);

            assertCountingTheMonthAsPaidNeverLater(
                    surplusPounds, alreadyPaidPounds, "seed " + SEED + ", sample " + sample);
        }
    }

    private void assertCountingTheMonthAsPaidNeverLater(
            int surplusPounds, int alreadyPaidPounds, String context) {
        // Whatever was already paid towards the Visa this month (it booked the interest), a
        // check-in surplus on top of it — principal only — never moves its payoff later and never
        // adds interest.
        Money already = money(alreadyPaidPounds + ".00");
        Money surplus = money(surplusPounds + ".00");
        Money after = visa.balance().minus(surplus);
        LadderDebt before = withFirstMonth(visa, visa.balance(), new FirstMonth(true, already));
        LadderDebt with = withFirstMonth(visa, after, new FirstMonth(true, already));

        PayoffProjection.Ranked now =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, before),
                                DECEMBER);
        PayoffProjection.Ranked then =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, with),
                                DECEMBER);

        String input =
                "%s: £%d surplus, £%d already paid"
                        .formatted(context, surplusPounds, alreadyPaidPounds);
        assertThat(rungFor(then, visa.id()).payoffMonth())
                .as(input)
                .isBeforeOrEqualTo(rungFor(now, visa.id()).payoffMonth());
        assertThat(then.totalInterest()).as(input).isLessThanOrEqualTo(now.totalInterest());
    }

    @ParameterizedTest
    @CsvSource({
        // already paid this month in pounds, extra logged in pounds
        "0, 1",
        "0, 3000",
        "900, 1",
        "900, 3000",
        "444, 1",
        "445, 1",
        "0, 445",
        "460, 445"
    })
    void anExtraLoggedToTheFirstRungNeverMakesThePlanLaterOrDearer(
            int alreadyPaidPounds, int extraPounds) {
        assertExtraOnTheFirstRungNeverLaterOrDearer(alreadyPaidPounds, extraPounds, "edge case");
    }

    @Test
    void anySampledExtraLoggedToTheFirstRungNeverMakesThePlanLaterOrDearer() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < 200; sample++) {
            int alreadyPaidPounds = random.nextInt(0, 901);
            int extraPounds = random.nextInt(1, 3_001);

            assertExtraOnTheFirstRungNeverLaterOrDearer(
                    alreadyPaidPounds, extraPounds, "seed " + SEED + ", sample " + sample);
        }
    }

    private void assertExtraOnTheFirstRungNeverLaterOrDearer(
            int alreadyPaidPounds, int extraPounds, String context) {
        // Logging more against the plan's own rung 1 is the plan's own advice taken early: it is
        // counted as paid (decision 10), and it is principal on the debt the plan attacks first.
        // It can never cost more — unlike an extra on a cheaper debt (debt-plan.md decision 10).
        Money already = money(alreadyPaidPounds + ".00");
        Money extra = money(extraPounds + ".00");
        Money after = visa.balance().minus(extra);
        LadderDebt before = withFirstMonth(visa, visa.balance(), new FirstMonth(true, already));
        LadderDebt logged = withFirstMonth(visa, after, new FirstMonth(true, already.plus(extra)));

        PayoffProjection.Ranked now =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, before),
                                DECEMBER);
        PayoffProjection.Ranked then =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, logged),
                                DECEMBER);

        String input =
                "%s: £%d already paid, £%d extra"
                        .formatted(context, alreadyPaidPounds, extraPounds);
        assertThat(then.rungs().get(0).debt().id()).as(input).isEqualTo(visa.id());
        assertThat(rungFor(then, visa.id()).payoffMonth())
                .as(input)
                .isBeforeOrEqualTo(rungFor(now, visa.id()).payoffMonth());
        assertThat(then.debtFreeMonth()).as(input).isBeforeOrEqualTo(now.debtFreeMonth());
        assertThat(then.totalInterest()).as(input).isLessThanOrEqualTo(now.totalInterest());
    }

    @Test
    void whatWasPaidToADebtThatLeftTheLadderStillCountsAsSpentThisMonth() {
        // A debt this month's payments cleared is no longer a rung, but the $100 paid to it was
        // spent this month all the same: month 1 has $805 left, not the whole $905 — the three
        // minimums and $160 more for rung 1.
        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, visa),
                                DECEMBER,
                                money("100.00"));

        assertThat(monthOneSpend(plan)).isEqualTo(money("805.00"));
        assertThat(rungFor(plan, visa.id()).months().get(0).amount()).isEqualTo(money("345.00"));
        assertThat(rungFor(plan, visa.id()).extra())
                .as("the standing allocation is unchanged")
                .isEqualTo(money("260.00"));
    }

    private static Money monthOneSpend(PayoffProjection.Ranked plan) {
        Money spent = money("0.00");
        for (PayoffProjection.Rung rung : plan.rungs()) {
            spent = spent.plus(rung.months().get(0).amount());
        }
        return spent;
    }

    /** The debt with this month's interest booked and {@code amount} already paid towards it. */
    private static LadderDebt paid(LadderDebt debt, String amount) {
        return withFirstMonth(debt, debt.balance(), new FirstMonth(true, money(amount)));
    }

    private static LadderDebt withFirstMonth(LadderDebt debt, Money balance, FirstMonth first) {
        return new LadderDebt(
                debt.id(),
                debt.name(),
                balance,
                debt.apr(),
                debt.minimumPayment(),
                debt.customOrder(),
                first);
    }

    private static LadderDebt booked(LadderDebt debt, Money balance) {
        return new LadderDebt(
                debt.id(),
                debt.name(),
                balance,
                debt.apr(),
                debt.minimumPayment(),
                debt.customOrder(),
                new FirstMonth(true, money("0.00")));
    }

    private static PayoffProjection.Rung rungFor(PayoffProjection.Ranked plan, UUID id) {
        return plan.rungs().stream()
                .filter(rung -> rung.debt().id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private List<String> names(List<LadderDebt> debts) {
        return debts.stream().map(LadderDebt::name).toList();
    }

    // -------------------------------------------------- what a debt pays of its own (ADR-0047)

    private static LadderDebt withOwn(LadderDebt debt, OwnPayments own) {
        return new LadderDebt(
                debt.id(),
                debt.name(),
                debt.balance(),
                debt.apr(),
                debt.minimumPayment(),
                debt.customOrder(),
                debt.firstMonth(),
                own);
    }

    @Test
    void aDebtsOwnExtraIsItsFloorAndRollsDownWhenItClears() {
        LadderDebt card = debt(1, "Card", "1000.00", "20.000", "50.00");
        LadderDebt loan = debt(2, "Loan", "8000.00", "5.000", "100.00");
        LadderDebt loanWithExtra =
                withOwn(loan, new OwnPayments(money("100.00"), null, null, money("50.00")));

        PayoffProjection.Ranked plain =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("150.00"),
                                List.of(card, loan),
                                DECEMBER);
        PayoffProjection.Ranked extra =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("150.00"),
                                List.of(card, loanWithExtra),
                                DECEMBER);

        PayoffProjection.Rung loanRung = extra.rungs().get(1);
        assertThat(loanRung.months().get(0).amount()).isEqualTo(money("150.00"));
        assertThat(loanRung.extra()).isEqualTo(money("50.00"));
        assertThat(loanRung.planExtra()).isEqualTo(money("0.00"));
        // The card's money still rolls down to the loan once the card clears.
        YearMonth cardClears = extra.rungs().get(0).payoffMonth();
        int after = (int) java.time.temporal.ChronoUnit.MONTHS.between(DECEMBER, cardClears) + 1;
        assertThat(loanRung.months().get(after).amount()).isEqualTo(money("200.00"));
        // The card is untouched; the loan, and the plan, clear sooner and cheaper.
        assertThat(cardClears).isEqualTo(plain.rungs().get(0).payoffMonth());
        assertThat(loanRung.payoffMonth()).isBefore(plain.rungs().get(1).payoffMonth());
        assertThat(extra.totalInterest()).isLessThan(plain.totalInterest());
    }

    @Test
    void aFortnightlyBillPaysItsDebtThreeTimesInAThreeDateMonth() {
        java.time.LocalDate firstFriday = java.time.LocalDate.of(2027, 1, 8);
        com.budgetowl.common.schedule.Recurrence everyOtherFriday =
                com.budgetowl.common.schedule.Recurrence.fortnightly(
                        java.time.DayOfWeek.FRIDAY, firstFriday);
        OwnPayments.BillSplit split =
                new OwnPayments.BillSplit(
                        com.budgetowl.common.schedule.ScheduleKind.FORTNIGHTLY,
                        26,
                        money("325.00"),
                        money("300.00"),
                        money("0"),
                        money("0"),
                        money("0"),
                        true);
        LadderDebt car =
                withOwn(
                        debt(1, "Car", "20000.00", "6.000", "650.00"),
                        new OwnPayments(money("650.00"), everyOtherFriday, split, money("0")));

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("650.00"),
                                List.of(car),
                                YearMonth.of(2027, 1));

        for (ProjectionMonth row : plan.rungs().get(0).months().subList(0, 24)) {
            int dates = everyOtherFriday.datesIn(row.month()).size();
            assertThat(row.amount())
                    .as(row.month().toString())
                    .isEqualTo(money("325.00").times(dates));
        }
        // 26 payments a year clear it sooner than 12 of the same yearly minimum.
        PayoffProjection.Ranked monthly =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("650.00"),
                                List.of(debt(1, "Car", "20000.00", "6.000", "650.00")),
                                YearMonth.of(2027, 1));
        assertThat(plan.debtFreeMonth()).isBefore(monthly.debtFreeMonth());
    }

    @Test
    void aQuarterlyBillPaysItsDebtOnlyOnItsDatesAndClearsItInFourPayments() {
        com.budgetowl.common.schedule.Recurrence quarterly =
                com.budgetowl.common.schedule.Recurrence.everyFewMonths(
                        3, java.time.LocalDate.of(2027, 1, 10));
        OwnPayments.BillSplit split =
                new OwnPayments.BillSplit(
                        com.budgetowl.common.schedule.ScheduleKind.EVERY_N_MONTHS,
                        4,
                        money("300.00"),
                        OwnPayments.BillSplit.minimumPerPayment(money("100.00"), quarterly),
                        money("0"),
                        money("0"),
                        money("0"),
                        true);
        // The minimum a debt made from the bill takes: its share of one month, 300 ÷ 3 (BillDebts).
        LadderDebt loan =
                withOwn(
                        debt(1, "Loan", "1200.00", "0.000", "100.00"),
                        new OwnPayments(money("100.00"), quarterly, split, money("0")));

        PayoffProjection.Ranked plan =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("100.00"),
                                List.of(loan),
                                YearMonth.of(2027, 1));

        // 300 in January, April, July and October, and nothing in the months between (#210):
        // the freed minimum is not rolled onto the same loan, which paid it three times too fast.
        for (ProjectionMonth row : plan.rungs().get(0).months()) {
            boolean due = (row.month().getMonthValue() - 1) % 3 == 0;
            assertThat(row.amount())
                    .as(row.month().toString())
                    .isEqualTo(due ? money("300.00") : money("0"));
        }
        assertThat(plan.debtFreeMonth()).isEqualTo(YearMonth.of(2027, 10));
    }

    private static LadderDebt debt(
            int number, String name, String balance, String rate, String minimum) {
        return new LadderDebt(
                id(number), name, money(balance), new BigDecimal(rate), money(minimum), null);
    }

    private static UUID id(int number) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(number));
    }

    private static Money money(String amount) {
        return Money.of(amount, "GBP");
    }
}
