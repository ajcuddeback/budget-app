package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Samples;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.YearMonth;
import java.util.Currency;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The terms solver as a unit: no Spring, no database, no clock (docs/features/debt-plan.md, Testing
 * notes).
 *
 * <p>This is the part of the slice that will be wrong silently, so most of the testing is here. The
 * fixtures are computed from the arithmetic rather than copied from the designs, whose figures are
 * an invented persona and do not reconcile (docs/features/debt-plan.md, <i>Where the designs and
 * the docs disagree</i>).
 */
class DebtTermsSolverTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);
    private static final long SEED = 20261129L;

    /** Month 1's interest already carried by a recorded payment, and nothing counted as paid. */
    private static final FirstMonth BOOKED = new FirstMonth(true, money("0.00"));

    private final DebtTermsSolver solver = new DebtTermsSolver();

    // ------------------------------------------------------------------ the recurrence

    @Test
    void clearsAtTheFirstMonthTheBalanceReachesZero() {
        Projection projection =
                solver.project(money("6180.00"), apr("22.900"), money("445.00"), DECEMBER);

        // Month 1: 6180.00 × 22.9 ÷ 1200 = 117.935 → 117.94, closing 5852.94. Month 2: 5852.94 ×
        // 22.9 ÷ 1200 = 111.6936… → 111.69, closing 5519.63. … Month 16 closes at 126.94; month
        // 17 takes 2.42 of interest and closes at −315.64, the first close at or below zero. Every
        // interest figure is a cent, so the total is the payments less the fall in the balance:
        // 17 × 445.00 − (6180.00 − (−315.64)) = 7565.00 − 6495.64 = 1069.36.
        assertThat(projection).isInstanceOf(Projection.Cleared.class);
        Projection.Cleared cleared = (Projection.Cleared) projection;
        assertThat(cleared.monthsLeft()).isEqualTo(17);
        assertThat(cleared.payoffMonth()).isEqualTo(YearMonth.of(2028, 4));
        assertThat(cleared.totalInterest()).isEqualTo(money("1069.36"));
        assertThat(cleared.months().getLast().clearsTheDebt()).isTrue();
    }

    @Test
    void interestIsTheNominalMonthlyRateAndNotTheEffectiveOne() {
        // 6180 × 22.9 ÷ 100 ÷ 12 = 117.935, which is 117.94 to the penny. The effective rate,
        // (1 + 0.229)^(1/12) − 1, would give about 107.05 — not what a card issuer quotes and not
        // what the product promises.
        assertThat(solver.interestFor(money("6180.00"), apr("22.900"))).isEqualTo(money("117.94"));
    }

    @Test
    void interestIsRoundedHalfEvenToTheMinorUnit() {
        // Both are exact ties at the penny, so only the rounding mode decides them.
        //   2412.00 × 12.5 ÷ 1200 = 25.125   → 25.12, down to the even penny (HALF_UP: 25.13)
        //   6180.00 × 22.9 ÷ 1200 = 117.935  → 117.94, up to the even penny (HALF_DOWN: 117.93)
        // Together they tell HALF_EVEN apart from every other mode that rounds to the nearest.
        assertThat(solver.interestFor(money("2412.00"), apr("12.500"))).isEqualTo(money("25.12"));
        assertThat(solver.interestFor(money("6180.00"), apr("22.900"))).isEqualTo(money("117.94"));
    }

    @Test
    void interestOnAYenBalanceIsRoundedToTheWholeYen() {
        // JPY has no minor unit: 618000 × 22.9 ÷ 1200 = 11793.5, a tie at the yen, which HALF_EVEN
        // takes to the even yen, 11794. Rounded at scale 2 it would have been 11793.50.
        Currency yen = Currency.getInstance("JPY");

        Money interest = solver.interestFor(Money.of(new BigDecimal("618000"), yen), apr("22.900"));

        assertThat(interest).isEqualTo(Money.of(new BigDecimal("11794"), yen));
    }

    @Test
    void aCurrencyWithNoDefinedMinorUnitKeepsTheStorageScale() {
        // XAU (gold) reports getDefaultFractionDigits() == -1. Rounding it to a whole unit on the
        // strength of a missing lookup would be worse than carrying four places, so it keeps the
        // storage scale: 190.845 × 12 ÷ 1200 = 1.90845, a tie at the fourth place, → 1.9084.
        Currency gold = Currency.getInstance("XAU");

        Money interest =
                solver.interestFor(Money.of(new BigDecimal("190.8450"), gold), apr("12.000"));

        assertThat(gold.getDefaultFractionDigits()).isNegative();
        assertThat(interest).isEqualTo(Money.of(new BigDecimal("1.9084"), gold));
    }

    @ParameterizedTest
    @CsvSource({
        // balance, apr, payment
        "50.00, 0.000, 50.00",
        "50.00, 39.999, 0.01",
        "120.00, 0.050, 0.01", // interest is exactly half a penny, rounds down to even
        "360.00, 0.050, 50000.00", // interest is exactly one and a half pennies, rounds up
        "6180.00, 22.900, 185.00",
        "500000.00, 39.999, 0.01", // the payment is far below the interest: principal negative
        "500000.00, 0.001, 50000.00"
    })
    void aPaymentInPenniesSplitsIntoPenniesThatAddUpExactly(
            BigDecimal balance, BigDecimal rate, BigDecimal paid) {
        // The property interest is rounded to the minor unit for: a payment in pennies against a
        // balance in pennies splits into an interest and a principal that are each whole pennies,
        // sum to the payment exactly, and leave a balance in whole pennies — so both halves can be
        // shown to the penny and still add up, and the next month starts on the grid too.
        assertSplitsIntoPennies(balance, rate, paid, "edge case");
    }

    @Test
    void everySampledPaymentInPenniesSplitsIntoPenniesThatAddUpExactly() {
        Random random = new Random(SEED);
        for (int sample = 0; sample < 500; sample++) {
            BigDecimal balance = balance(random);
            BigDecimal rate = rate(random);
            BigDecimal paid = Samples.decimal(random, "0.01", "50000.00", 2);

            assertSplitsIntoPennies(balance, rate, paid, "seed " + SEED + ", sample " + sample);
        }
    }

    private void assertSplitsIntoPennies(
            BigDecimal balance, BigDecimal rate, BigDecimal paid, String context) {
        Money owed = Money.of(balance, GBP);
        Money amount = Money.of(paid, GBP);

        ProjectionMonth row =
                ProjectionMonth.of(1, DECEMBER, owed, amount, solver.interestFor(owed, rate));

        String input = "%s: %s at %s%% paying %s".formatted(context, balance, rate, paid);
        assertThat(row.interest().plus(row.principal())).as(input).isEqualTo(amount);
        assertThat(pennies(row.interest())).as("%s, interest %s", input, row.interest()).isTrue();
        assertThat(pennies(row.principal()))
                .as("%s, principal %s", input, row.principal())
                .isTrue();
        assertThat(pennies(row.balanceAfter()))
                .as("%s, balance %s", input, row.balanceAfter())
                .isTrue();
    }

    @Test
    void dividesByTwelveHundredInOneStepRatherThanRoundingTwice() {
        // The formula is one expression with one rounding. Rounding at ÷100 and again at ÷12 is a
        // different number, even on the penny grid: 6180.00 at 3.032% is
        //   once:  18737.76 ÷ 1200 = 15.6148           → 15.61
        //   twice: 18737.76 ÷ 100 = 187.3776 → 187.38; 187.38 ÷ 12 = 15.615 → 15.62 (half-even)
        // A penny, every month, in a chain of balances that has to reconcile exactly.
        Money balance = money("6180.00");
        BigDecimal roundedTwice =
                balance.amount()
                        .multiply(apr("3.032"))
                        .divide(new BigDecimal("100"), 2, RoundingMode.HALF_EVEN)
                        .divide(new BigDecimal("12"), 2, RoundingMode.HALF_EVEN);

        assertThat(solver.interestFor(balance, apr("3.032"))).isEqualTo(money("15.61"));
        assertThat(roundedTwice).isEqualByComparingTo(new BigDecimal("15.62"));
    }

    @Test
    void aPaymentThatDoesNotCoverTheFirstMonthsInterestNeverClears() {
        // The normal case for a card minimum read off last month's statement: 118.00 a month
        // against 6205.60 × 22.9 ÷ 1200 = 118.4235… → 118.42 of interest. An answer, not an
        // exception.
        Projection projection =
                solver.project(money("6205.60"), apr("22.900"), money("118.00"), DECEMBER);

        assertThat(projection).isEqualTo(new Projection.None(Projection.Reason.NEVER_CLEARS));
    }

    @Test
    void zeroAprClearsInTheCeilingOfTheBalanceOverThePaymentWithNoInterest() {
        Projection.Cleared cleared =
                (Projection.Cleared)
                        solver.project(money("1000.00"), apr("0.000"), money("300.00"), DECEMBER);

        assertThat(cleared.monthsLeft()).isEqualTo(4);
        assertThat(cleared.totalInterest()).isEqualTo(Money.zero(GBP));
    }

    @Test
    void interestPlusPrincipalEqualsTheAmountOnEveryRow() {
        Projection.Cleared cleared = longProjection();

        assertThat(cleared.monthsLeft()).isGreaterThan(100);
        for (ProjectionMonth row : cleared.months()) {
            assertThat(row.interest().plus(row.principal()))
                    .as("month %d", row.monthNumber())
                    .isEqualTo(row.amount());
        }
    }

    @Test
    void theChainOfBalancesEqualsTheAnchorMinusTheSumOfThePrincipals() {
        Projection.Cleared cleared = longProjection();

        Money principals = Money.zero(GBP);
        Money previousClose = null;
        for (ProjectionMonth row : cleared.months()) {
            if (previousClose != null) {
                assertThat(row.balance())
                        .as(
                                "month %d opens where month %d closed",
                                row.monthNumber(), row.monthNumber() - 1)
                        .isEqualTo(previousClose);
            }
            principals = principals.plus(row.principal());
            previousClose = row.balanceAfter();
        }

        assertThat(previousClose).isEqualTo(money("10000.00").minus(principals));
    }

    @ParameterizedTest
    @CsvSource({
        // balance, apr, fraction of the balance paid each month
        "50.00, 0.000, 2",
        "50.00, 39.999, 2",
        "500000.00, 39.999, 2",
        "500000.00, 0.000, 180",
        "6180.00, 22.900, 36",
        "10000.00, 15.000, 60",
        "120.00, 0.050, 180"
    })
    void theIterationAndTheLedgerAgree(BigDecimal balance, BigDecimal rate, int fraction) {
        assertThat(iterationAgreesWithLedger(balance, rate, fraction, "edge case"))
                .as("the edge case %s at %s%% over %d must clear", balance, rate, fraction)
                .isTrue();
    }

    @Test
    void theIterationAndTheLedgerAgreeForEverySampledDebtThatClears() {
        Random random = new Random(SEED);
        int cleared = 0;
        for (int sample = 0; sample < 200; sample++) {
            BigDecimal balance = balance(random);
            BigDecimal rate = rate(random);
            int fraction = random.nextInt(2, 181);

            if (iterationAgreesWithLedger(
                    balance, rate, fraction, "seed " + SEED + ", sample " + sample)) {
                cleared++;
            }
        }
        assertThat(cleared).as("seed %d: samples that cleared", SEED).isGreaterThan(90);
    }

    /**
     * False, asserting nothing, when the payment never clears: there is no ledger to agree with.
     */
    private boolean iterationAgreesWithLedger(
            BigDecimal balance, BigDecimal rate, int fraction, String context) {
        Money owed = Money.of(balance, GBP);
        Money payment =
                Money.of(
                        balance.divide(BigDecimal.valueOf(fraction), 2, RoundingMode.CEILING), GBP);
        Projection projection = solver.project(owed, rate, payment, DECEMBER);
        if (!projection.clears()) {
            return false;
        }

        int rowsInALedger = rowsALoggedHistoryWouldProduce(balance, rate, payment.amount());

        assertThat(((Projection.Cleared) projection).monthsLeft())
                .as("%s: %s at %s%% paying %s", context, balance, rate, payment)
                .isEqualTo(rowsInALedger);
        return true;
    }

    // ------------------------------------------------- month 1 already booked (ADR-0043)

    @Test
    void aFirstMonthWhoseInterestIsBookedIsChargedNoneAndTheRestAsEver() {
        Projection.Cleared plain =
                (Projection.Cleared)
                        solver.project(money("6180.00"), apr("22.900"), money("445.00"), DECEMBER);
        Projection.Cleared booked =
                (Projection.Cleared)
                        solver.project(
                                money("6180.00"), apr("22.900"), money("445.00"), DECEMBER, BOOKED);

        assertThat(booked.months().get(0).interest()).isEqualTo(money("0.00"));
        assertThat(booked.months().get(0).balanceAfter()).isEqualTo(money("5735.00"));
        // Month 2: 5735.00 × 22.9 ÷ 1200 = 109.444… → 109.44, the ordinary recurrence.
        assertThat(booked.months().get(1).interest()).isEqualTo(money("109.44"));
        assertThat(booked.totalInterest()).isLessThan(plain.totalInterest());
        assertThat(booked.payoffMonth()).isBeforeOrEqualTo(plain.payoffMonth());
    }

    @Test
    void aMonthAlreadyPaidInFullIsTheOrdinaryProjectionOneMonthLater() {
        // This month's $445 is recorded and carried the month's interest, so December plans
        // nothing more: January onwards is exactly the untouched recurrence, a month later.
        Projection.Cleared plain =
                (Projection.Cleared)
                        solver.project(money("6180.00"), apr("22.900"), money("445.00"), DECEMBER);
        Projection.Cleared paid =
                (Projection.Cleared)
                        solver.project(
                                money("6180.00"),
                                apr("22.900"),
                                money("445.00"),
                                DECEMBER,
                                new FirstMonth(true, money("445.00")));

        assertThat(paid.months().get(0).amount()).isEqualTo(money("0.00"));
        assertThat(paid.months().get(0).balanceAfter()).isEqualTo(money("6180.00"));
        assertThat(paid.monthsLeft()).isEqualTo(plain.monthsLeft() + 1);
        assertThat(paid.payoffMonth()).isEqualTo(plain.payoffMonth().plusMonths(1));
        assertThat(paid.totalInterest()).isEqualTo(plain.totalInterest());
    }

    @Test
    void aMonthPartlyPaidPlansTheRestAndAnOverpaidOneNothingAndNeverLess() {
        FirstMonth partly = new FirstMonth(true, money("100.00"));
        FirstMonth overpaid = new FirstMonth(true, money("600.00"));

        Projection.Cleared rest =
                (Projection.Cleared)
                        solver.project(
                                money("6180.00"), apr("22.900"), money("445.00"), DECEMBER, partly);
        Projection.Cleared none =
                (Projection.Cleared)
                        solver.project(
                                money("6180.00"),
                                apr("22.900"),
                                money("445.00"),
                                DECEMBER,
                                overpaid);

        assertThat(rest.months().get(0).amount()).isEqualTo(money("345.00"));
        assertThat(none.months().get(0).amount()).isEqualTo(money("0.00"));
        assertThat(none.months().get(1).amount())
                .as("the overpayment is in the balance already; month 2 is the whole payment")
                .isEqualTo(money("445.00"));
    }

    @Test
    void solvingAPaymentWithTheMonthAlreadyPaidStillReachesTheHorizon() {
        FirstMonth paid = new FirstMonth(true, money("445.00"));
        TermsSolution.Solved solved =
                (TermsSolution.Solved)
                        solver.solve(
                                DebtTerms.solvingPayment(
                                                money("6180.00"),
                                                apr("22.900"),
                                                Horizon.ofMonths(12),
                                                DECEMBER)
                                        .withFirstMonth(paid));

        Projection.Cleared projection = (Projection.Cleared) solved.projection();
        assertThat(projection.monthsLeft()).isLessThanOrEqualTo(12);
        Projection oneCentLess =
                solver.project(
                        money("6180.00"),
                        apr("22.900"),
                        solved.terms().payment().minus(money("0.01")),
                        DECEMBER,
                        paid);
        assertThat(oneCentLess instanceof Projection.Cleared cleared && cleared.monthsLeft() <= 12)
                .as("the smallest such payment, to the penny")
                .isFalse();
    }

    @Test
    void aBookedFirstMonthAsksWhetherThePaymentCoversMonthTwosInterest() {
        // £50 against £6,180 at 22.9% never clears either way: month 2's interest on £6,130 is
        // £116.98. Booking month 1 must not make a payment that never clears look as if it did.
        Projection projection =
                solver.project(money("6180.00"), apr("22.900"), money("50.00"), DECEMBER, BOOKED);

        assertThat(projection).isInstanceOf(Projection.None.class);
        assertThat(((Projection.None) projection).reason())
                .isEqualTo(Projection.Reason.NEVER_CLEARS);
    }

    @Test
    void aBookedFirstMonthNeedsNoLargerAPaymentToReachTheSameHorizon() {
        Horizon twelve = Horizon.ofMonths(12);
        Money plain =
                ((TermsSolution.Solved)
                                solver.solve(
                                        DebtTerms.solvingPayment(
                                                money("6180.00"), apr("22.900"), twelve, DECEMBER)))
                        .terms()
                        .payment();
        Money booked =
                ((TermsSolution.Solved)
                                solver.solve(
                                        DebtTerms.solvingPayment(
                                                        money("6180.00"),
                                                        apr("22.900"),
                                                        twelve,
                                                        DECEMBER)
                                                .withFirstMonth(BOOKED)))
                        .terms()
                        .payment();

        assertThat(booked).isLessThan(plain);
    }

    // ----------------------------------------------------------------- solving the horizon

    @Test
    void solvesTheHorizonFromAPaymentAndARate() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingHorizon(
                                money("6180.00"), apr("22.900"), money("445.00"), DECEMBER));

        TermsSolution.Solved solved = (TermsSolution.Solved) solution;
        assertThat(solved.solvedField()).isEqualTo(TermField.HORIZON);
        assertThat(solved.terms().horizon()).isEqualTo(Horizon.ofMonths(17));
        assertThat(solved.terms().payoffMonth()).isEqualTo(YearMonth.of(2028, 4));
        assertThat(solved.bisectionSteps()).as("a horizon is one run, not a search").isZero();
    }

    @Test
    void acceptsTermsWhosePaymentNeverClearsAndLeavesTheHorizonAbsent() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingHorizon(
                                money("6205.60"), apr("22.900"), money("118.00"), DECEMBER));

        TermsSolution.Solved solved = (TermsSolution.Solved) solution;
        assertThat(solved.terms().horizon()).as("there is no horizon to report").isNull();
        assertThat(solved.terms().payoffMonth()).isNull();
        assertThat(solved.projection())
                .isEqualTo(new Projection.None(Projection.Reason.NEVER_CLEARS));
    }

    @Test
    void theHorizonsTwoFacesAreTheSameQuantity() {
        Horizon seventeenMonths = Horizon.ofMonths(17);

        assertThat(seventeenMonths.payoffMonth(DECEMBER)).isEqualTo(YearMonth.of(2028, 4));
        assertThat(Horizon.endingIn(YearMonth.of(2028, 4), DECEMBER)).isEqualTo(seventeenMonths);
        assertThat(Horizon.endingIn(DECEMBER, DECEMBER))
                .as("the first payment month is a one-month horizon, not a zero-month one")
                .isEqualTo(Horizon.ofMonths(1));
    }

    @Test
    void refusesAPayoffMonthBeforeTheFirstPayment() {
        assertThatThrownBy(() -> Horizon.endingIn(YearMonth.of(2026, 11), DECEMBER))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ----------------------------------------------------------------- solving the payment

    @Test
    void solvesThePaymentFromARateAndAHorizon() {
        TermsSolution.Solved solved = solvePaymentFor(31);

        assertThat(solved.solvedField()).isEqualTo(TermField.PAYMENT);
        assertThat(solved.terms().payment()).isEqualTo(money("265.95"));
        assertThat(((Projection.Cleared) solved.projection()).monthsLeft()).isEqualTo(31);
    }

    @Test
    void aSolvedPaymentIsTheSmallestOneThatReachesTheHorizon() {
        Money solved = solvePaymentFor(31).terms().payment();

        Money aPennyLess = solved.minus(money("0.01"));
        Projection.Cleared slower =
                (Projection.Cleared)
                        solver.project(money("6180.00"), apr("22.900"), aPennyLess, DECEMBER);
        assertThat(slower.monthsLeft())
                .as("one penny below the answer must miss the horizon, which is the tolerance")
                .isGreaterThan(31);
    }

    @Test
    void anEnteredPaymentRoundTripsToTheSmallestPaymentForTheSameNumberOfMonths() {
        // The feature doc asks for "the same payment back". What comes back is the *smallest*
        // payment that clears in those months, which is the entered one only when the household
        // happened to enter the minimum for its own horizon — 445.00 a month clears this balance in
        // 17 months with room to spare, and so does 429.11. What is required of the solver, and
        // asserted here, is that the round trip lands on the same horizon and never asks for more
        // than the household already pays. See the report accompanying this change.
        Money entered = money("445.00");
        Horizon horizon =
                ((Projection.Cleared)
                                solver.project(money("6180.00"), apr("22.900"), entered, DECEMBER))
                        .horizon();

        TermsSolution.Solved solved =
                (TermsSolution.Solved)
                        solver.solve(
                                DebtTerms.solvingPayment(
                                        money("6180.00"), apr("22.900"), horizon, DECEMBER));

        assertThat(solved.terms().payment()).isLessThanOrEqualTo(entered);
        assertThat(((Projection.Cleared) solved.projection()).horizon()).isEqualTo(horizon);
    }

    @ParameterizedTest
    @CsvSource({
        // balance, apr, months
        "50.00, 0.000, 2",
        "50.00, 39.999, 240",
        "500000.00, 0.000, 240",
        "500000.00, 39.999, 2",
        "500000.00, 39.999, 240",
        "6180.00, 22.900, 36",
        "10000.00, 15.000, 107"
    })
    void aSolvedPaymentIsAFixedPointOfTheRoundTrip(
            BigDecimal balance, BigDecimal rate, int months) {
        assertThat(paymentIsAFixedPoint(balance, rate, months, "edge case"))
                .as("the edge case %s at %s%% over %d months must solve", balance, rate, months)
                .isTrue();
    }

    @Test
    void everySampledSolvedPaymentIsAFixedPointOfTheRoundTrip() {
        Random random = new Random(SEED);
        int solved = 0;
        for (int sample = 0; sample < 100; sample++) {
            BigDecimal balance = balance(random);
            BigDecimal rate = rate(random);
            int months = random.nextInt(2, 241);

            if (paymentIsAFixedPoint(
                    balance, rate, months, "seed " + SEED + ", sample " + sample)) {
                solved++;
            }
        }
        assertThat(solved).as("seed %d: samples that solved", SEED).isGreaterThan(80);
    }

    /** False, asserting nothing, when the terms have no solution to round-trip. */
    private boolean paymentIsAFixedPoint(
            BigDecimal balance, BigDecimal rate, int months, String context) {
        Money owed = Money.of(balance, GBP);
        TermsSolution first =
                solver.solve(
                        DebtTerms.solvingPayment(owed, rate, Horizon.ofMonths(months), DECEMBER));
        if (!(first instanceof TermsSolution.Solved solvedFirst)) {
            return false;
        }
        Money payment = solvedFirst.terms().payment();

        Horizon reached =
                ((Projection.Cleared) solver.project(owed, rate, payment, DECEMBER)).horizon();
        TermsSolution again = solver.solve(DebtTerms.solvingPayment(owed, rate, reached, DECEMBER));

        assertThat(((TermsSolution.Solved) again).terms().payment())
                .as(
                        "%s: %s at %s%% over %d months. A solver that is not self-consistent"
                                + " produces a plan that changes on every read",
                        context, balance, rate, months)
                .isEqualTo(payment);
        return true;
    }

    // --------------------------------------------------------------------- solving the apr

    @Test
    void solvesTheAprFromAPaymentAndATerm() {
        // The installment-loan case: a statement gives 20,000 over 60 months at 404.58 and never
        // names the rate. 7.9% is the rate that payment was computed from.
        TermsSolution.Solved solved = solveAprFor(money("20000.00"), money("404.58"), 60);

        assertThat(solved.solvedField()).isEqualTo(TermField.APR);
        assertThat(solved.terms().apr()).isEqualByComparingTo(apr("7.900"));
    }

    @Test
    void aSolvedAprIsTheHighestOneThatReachesTheHorizonToATenthOfABasisPoint() {
        BigDecimal solved = solveAprFor(money("20000.00"), money("404.58"), 60).terms().apr();

        assertThat(solved.scale()).isLessThanOrEqualTo(3);
        Projection.Cleared atTheAnswer =
                (Projection.Cleared)
                        solver.project(money("20000.00"), solved, money("404.58"), DECEMBER);
        assertThat(atTheAnswer.monthsLeft()).isLessThanOrEqualTo(60);
        Projection oneStepHigher =
                solver.project(
                        money("20000.00"),
                        solved.add(DebtTermsSolver.APR_TOLERANCE),
                        money("404.58"),
                        DECEMBER);
        assertThat(monthsOrNever(oneStepHigher))
                .as("0.001 of a percentage point higher must miss the horizon")
                .isGreaterThan(60);
    }

    @ParameterizedTest
    @CsvSource({
        // balance, months, fraction of the balance paid each month
        "50.00, 240, 120",
        "6180.00, 36, 30",
        "6180.00, 240, 120",
        "500000.00, 8, 7",
        "500000.00, 240, 120",
        "10000.00, 8, 7"
    })
    void aSolvedAprIsAFixedPointOfTheRoundTrip(BigDecimal balance, int months, int fraction) {
        assertThat(aprIsAFixedPoint(balance, months, fraction, "edge case"))
                .as("the edge case %s over %d months at 1/%d must solve", balance, months, fraction)
                .isTrue();
    }

    @Test
    void everySampledSolvedAprIsAFixedPointOfTheRoundTrip() {
        Random random = new Random(SEED);
        int solved = 0;
        for (int sample = 0; sample < 60; sample++) {
            BigDecimal balance = balance(random);
            int months = random.nextInt(6, 241);
            int fraction = random.nextInt(7, 121);

            if (aprIsAFixedPoint(
                    balance, months, fraction, "seed " + SEED + ", sample " + sample)) {
                solved++;
            }
        }
        assertThat(solved).as("seed %d: samples that solved", SEED).isGreaterThan(30);
    }

    /** False, asserting nothing, when the terms have no solution to round-trip. */
    private boolean aprIsAFixedPoint(BigDecimal balance, int months, int fraction, String context) {
        Money owed = Money.of(balance, GBP);
        Money payment =
                Money.of(
                        balance.divide(BigDecimal.valueOf(fraction), 2, RoundingMode.CEILING), GBP);
        TermsSolution first =
                solver.solve(
                        DebtTerms.solvingApr(owed, payment, Horizon.ofMonths(months), DECEMBER));
        if (!(first instanceof TermsSolution.Solved solvedFirst)) {
            return false;
        }
        BigDecimal rate = solvedFirst.terms().apr();

        Horizon reached =
                ((Projection.Cleared) solver.project(owed, rate, payment, DECEMBER)).horizon();
        TermsSolution again = solver.solve(DebtTerms.solvingApr(owed, payment, reached, DECEMBER));

        assertThat(((TermsSolution.Solved) again).terms().apr())
                .as("%s: %s paying %s over %d months", context, balance, payment, months)
                .isEqualByComparingTo(rate);
        return true;
    }

    @Test
    void aPaymentThatCannotReachTheHorizonAtAnyRateIsUnsolvable() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingApr(
                                money("20000.00"),
                                money("100.00"),
                                Horizon.ofMonths(12),
                                DECEMBER));

        assertThat(solution)
                .isInstanceOf(TermsSolution.Unsolvable.class)
                .extracting(it -> ((TermsSolution.Unsolvable) it).field())
                .isEqualTo(TermField.HORIZON);
    }

    @Test
    void aPaymentThatClearsBeforeTheHorizonAtEveryRateIsUnsolvable() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingApr(
                                money("1000.00"),
                                money("2000.00"),
                                Horizon.ofMonths(12),
                                DECEMBER));

        assertThat(((TermsSolution.Unsolvable) solution).field()).isEqualTo(TermField.PAYMENT);
    }

    // ------------------------------------------------------------- what the solver refuses

    @Test
    void refusesAnOverDeterminedTermSet() {
        DebtTerms allThree =
                new DebtTerms(
                        money("6180.00"),
                        apr("22.900"),
                        money("445.00"),
                        Horizon.ofMonths(17),
                        DECEMBER);

        assertThat(allThree.isOverDetermined()).isTrue();
        assertThatThrownBy(() -> solver.solve(allThree))
                .as("a number the household typed must never be quietly replaced by a computed one")
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesAnUnderDeterminedTermSet() {
        DebtTerms onlyARate = new DebtTerms(money("6180.00"), apr("22.900"), null, null, DECEMBER);

        assertThat(onlyARate.isUnderDetermined()).isTrue();
        assertThatThrownBy(() -> solver.solve(onlyARate)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aNegativePaymentIsUnsolvable() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingApr(
                                money("6180.00"),
                                money("-445.00"),
                                Horizon.ofMonths(17),
                                DECEMBER));

        assertThat(((TermsSolution.Unsolvable) solution).field()).isEqualTo(TermField.PAYMENT);
    }

    @Test
    void aNegativeRateIsUnsolvable() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingHorizon(
                                money("6180.00"), apr("-1.000"), money("445.00"), DECEMBER));

        assertThat(((TermsSolution.Unsolvable) solution).field()).isEqualTo(TermField.APR);
    }

    @Test
    void aBalanceThatIsNotPositiveIsUnsolvable() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingHorizon(
                                Money.zero(GBP), apr("22.900"), money("445.00"), DECEMBER));

        assertThat(((TermsSolution.Unsolvable) solution).field()).isEqualTo(TermField.BALANCE);
    }

    @Test
    void aHorizonBeyondTheMonthCapIsUnsolvable() {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingPayment(
                                money("6180.00"),
                                apr("22.900"),
                                Horizon.ofMonths(DebtTermsSolver.MAX_MONTHS + 1),
                                DECEMBER));

        assertThat(((TermsSolution.Unsolvable) solution).field()).isEqualTo(TermField.HORIZON);
    }

    // -------------------------------------------------------------------------- the caps

    @Test
    void theCapsAreSixHundredMonthsAndSixtyFourSteps() {
        // Asserted rather than assumed: these two numbers are the threat model's bound on one
        // request's cost (docs/features/debt-plan.md, Security considerations), so changing either
        // is a decision somebody has to take deliberately.
        assertThat(DebtTermsSolver.MAX_MONTHS).isEqualTo(600);
        assertThat(DebtTermsSolver.MAX_BISECTION_STEPS).isEqualTo(64);
    }

    @Test
    void theProjectionStopsAtTheMonthCapRatherThanRunningOn() {
        // A trillion-pound balance paid off at a pound a month is about 10^12 months. With the cap
        // this answers immediately; without it the call never returns, which is why the assertion
        // is preemptively timed — a control that fails open must fail a test rather than merely
        // get slower.
        TermsSolution solution =
                assertTimeoutPreemptively(
                        Duration.ofSeconds(5),
                        () ->
                                solver.solve(
                                        DebtTerms.solvingHorizon(
                                                money("1000000000000.00"),
                                                apr("0.000"),
                                                money("1.00"),
                                                DECEMBER)));

        assertThat(((TermsSolution.Unsolvable) solution).field()).isEqualTo(TermField.HORIZON);
    }

    @Test
    void thePaymentSearchStopsAtTheStepCapRatherThanRunningOn() {
        // A balance this size needs about eighty halvings to pin a payment to the penny, so the
        // search hits the step cap. Far beyond NUMERIC(19,4) on purpose: the control has to hold
        // for numbers the column could never hold, because the solve endpoint is arithmetic over a
        // request body and reads nothing (docs/features/debt-plan.md).
        TermsSolution solution =
                assertTimeoutPreemptively(
                        Duration.ofSeconds(5),
                        () ->
                                solver.solve(
                                        DebtTerms.solvingPayment(
                                                money("1000000000000000000000000.00"),
                                                apr("0.000"),
                                                Horizon.ofMonths(600),
                                                DECEMBER)));

        TermsSolution.Unsolvable unsolvable = (TermsSolution.Unsolvable) solution;
        assertThat(unsolvable.field()).isEqualTo(TermField.PAYMENT);
        assertThat(unsolvable.detail())
                .contains(String.valueOf(DebtTermsSolver.MAX_BISECTION_STEPS));
    }

    @ParameterizedTest
    @CsvSource({
        // balance, apr, months
        "50.00, 0.000, 1",
        "50.00, 39.999, 600",
        "500000.00, 0.000, 1",
        "500000.00, 39.999, 600",
        "500000.00, 0.001, 600",
        "6180.00, 22.900, 36"
    })
    void noSolveEverExceedsTheBisectionCap(BigDecimal balance, BigDecimal rate, int months) {
        assertThat(staysWithinTheBisectionCap(balance, rate, months, "edge case"))
                .as("the edge case %s at %s%% over %d months must solve", balance, rate, months)
                .isTrue();
    }

    @Test
    void noSampledSolveEverExceedsTheBisectionCap() {
        Random random = new Random(SEED);
        int solved = 0;
        for (int sample = 0; sample < 100; sample++) {
            BigDecimal balance = balance(random);
            BigDecimal rate = rate(random);
            int months = random.nextInt(1, 601);

            if (staysWithinTheBisectionCap(
                    balance, rate, months, "seed " + SEED + ", sample " + sample)) {
                solved++;
            }
        }
        assertThat(solved).as("seed %d: samples that solved", SEED).isGreaterThan(80);
    }

    /** False, asserting nothing, when the terms have no solution whose steps could be counted. */
    private boolean staysWithinTheBisectionCap(
            BigDecimal balance, BigDecimal rate, int months, String context) {
        TermsSolution solution =
                solver.solve(
                        DebtTerms.solvingPayment(
                                Money.of(balance, GBP), rate, Horizon.ofMonths(months), DECEMBER));
        if (!(solution instanceof TermsSolution.Solved solved)) {
            return false;
        }

        assertThat(solved.bisectionSteps())
                .as("%s: %s at %s%% over %d months", context, balance, rate, months)
                .isLessThanOrEqualTo(DebtTermsSolver.MAX_BISECTION_STEPS);
        return true;
    }

    // -------------------------------------------------------------------------- fixtures

    private static BigDecimal balance(Random random) {
        return Samples.decimal(random, "50.00", "500000.00", 2);
    }

    private static BigDecimal rate(Random random) {
        return Samples.decimal(random, "0.000", "39.999", 3);
    }

    /** No digit below the penny: what a lender's statement, and the screen, can show exactly. */
    private static boolean pennies(Money money) {
        return money.amount().stripTrailingZeros().scale() <= GBP.getDefaultFractionDigits();
    }

    private Projection.Cleared longProjection() {
        // 107 months, which is the "over a hundred months" the testing notes ask for.
        return (Projection.Cleared)
                solver.project(money("10000.00"), apr("15.000"), money("170.00"), DECEMBER);
    }

    private TermsSolution.Solved solvePaymentFor(int months) {
        return (TermsSolution.Solved)
                solver.solve(
                        DebtTerms.solvingPayment(
                                money("6180.00"),
                                apr("22.900"),
                                Horizon.ofMonths(months),
                                DECEMBER));
    }

    private TermsSolution.Solved solveAprFor(Money balance, Money payment, int months) {
        return (TermsSolution.Solved)
                solver.solve(
                        DebtTerms.solvingApr(balance, payment, Horizon.ofMonths(months), DECEMBER));
    }

    /**
     * The months a recorded payment history would have rows for, computed the way a logged
     * payment's split is: interest on the balance, principal the remainder, balance after the
     * difference. Deliberately a second implementation, in plain {@link BigDecimal} and without the
     * solver's never-clears short cut, because a test that calls the code under test to work out
     * what to expect proves nothing.
     */
    private int rowsALoggedHistoryWouldProduce(
            BigDecimal balance, BigDecimal rate, BigDecimal payment) {
        BigDecimal owed = balance.setScale(Money.SCALE, RoundingMode.UNNECESSARY);
        int pennies = GBP.getDefaultFractionDigits();
        int rows = 0;
        while (owed.signum() > 0 && rows <= DebtTermsSolver.MAX_MONTHS) {
            BigDecimal interest =
                    owed.multiply(rate)
                            .divide(new BigDecimal("1200"), pennies, RoundingMode.HALF_EVEN);
            owed = owed.subtract(payment.subtract(interest));
            rows++;
        }
        return rows;
    }

    private int monthsOrNever(Projection projection) {
        return projection instanceof Projection.Cleared cleared
                ? cleared.monthsLeft()
                : Integer.MAX_VALUE;
    }

    private static Money money(String amount) {
        return Money.of(amount, "GBP");
    }

    private static BigDecimal apr(String percentage) {
        return new BigDecimal(percentage);
    }
}
