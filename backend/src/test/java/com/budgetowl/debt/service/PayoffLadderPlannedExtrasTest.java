package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Samples;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The ladder with planned extras (ADR-0057, docs/features/debt-plan.md): what a month's planned
 * money adds, where it goes, and that a ladder given none computes what it always did.
 */
class PayoffLadderPlannedExtrasTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final YearMonth FIRST = YearMonth.of(2026, 12);
    private static final YearMonth MARCH = FIRST.plusMonths(3);
    private static final Money MONTHLY = money("905.00");
    private static final long SEED = 20261203L;

    private final PayoffLadder ladder = new PayoffLadder(new DebtTermsSolver());

    private final LadderDebt visa = debt(1, "Visa", "6180.00", "22.900", "185.00");
    private final LadderDebt car = debt(2, "Car loan", "10650.00", "6.490", "342.00");
    private final LadderDebt student = debt(3, "Student loan", "9650.00", "4.500", "118.00");

    private List<LadderDebt> debts() {
        return List.of(car, student, visa);
    }

    // ------------------------------------------------------- with none, nothing moves

    @Test
    void aLadderGivenNoPlannedExtrasComputesExactlyWhatItDidBefore() {
        Random random = new Random(SEED);
        for (int round = 0; round < 200; round++) {
            List<LadderDebt> sampled = sampledLadder(random);
            Money monthly = monthlyFor(sampled, random);
            for (PayoffStrategy strategy :
                    List.of(PayoffStrategy.AVALANCHE, PayoffStrategy.SNOWBALL)) {
                PayoffProjection before =
                        ladder.project(strategy, monthly, sampled, FIRST, Money.zero(GBP));
                PayoffProjection none =
                        ladder.project(
                                strategy,
                                monthly,
                                sampled,
                                FIRST,
                                Money.zero(GBP),
                                PlannedExtras.NONE);
                PayoffProjection empty =
                        ladder.project(
                                strategy,
                                monthly,
                                sampled,
                                FIRST,
                                Money.zero(GBP),
                                PlannedExtras.in(GBP).build());

                assertThat(none).as("seed %d round %d %s", SEED, round, strategy).isEqualTo(before);
                assertThat(empty)
                        .as("seed %d round %d %s", SEED, round, strategy)
                        .isEqualTo(before);
                if (before instanceof PayoffProjection.Ranked ranked) {
                    for (PayoffProjection.Rung rung : ranked.rungs()) {
                        for (ProjectionMonth row : rung.months()) {
                            assertThat(row.plannedExtra().isZero())
                                    .as("seed %d round %d: no planned extra", SEED, round)
                                    .isTrue();
                        }
                    }
                }
            }
        }
    }

    @Test
    void rowsThatFallAfterEverythingHasClearedChangeNothing() {
        PayoffProjection.Ranked plain = project(PlannedExtras.NONE);
        YearMonth late = plain.debtFreeMonth().plusMonths(6);

        PayoffProjection.Ranked planned =
                project(PlannedExtras.in(GBP).add(late, null, money("2000.00")).build());

        assertThat(planned).isEqualTo(plain);
    }

    // ------------------------------------------------------------ the December example

    @Test
    void aPoolRowAddsToTheTopRungInItsMonthAndNothingBeforeIt() {
        PayoffProjection.Ranked plain = project(PlannedExtras.NONE);

        PayoffProjection.Ranked planned =
                project(PlannedExtras.in(GBP).add(MARCH, null, money("2000.00")).build());

        PayoffProjection.Rung top = rungNamed(planned, "Visa");
        PayoffProjection.Rung topBefore = rungNamed(plain, "Visa");
        for (int month = 0; month < 3; month++) {
            assertThat(top.months().get(month))
                    .as("month %d is before the planned month", month + 1)
                    .isEqualTo(topBefore.months().get(month));
        }
        ProjectionMonth march = top.months().get(3);
        assertThat(march.plannedExtra()).isEqualTo(money("2000.00"));
        assertThat(march.amount())
                .isEqualTo(topBefore.months().get(3).amount().plus(money("2000.00")));
        assertThat(planned.debtFreeMonth()).isBefore(plain.debtFreeMonth());
        assertThat(planned.totalInterest()).isLessThan(plain.totalInterest());
        assertThat(total(planned, MARCH).minus(total(plain, MARCH))).isEqualTo(money("2000.00"));
    }

    @Test
    void aDebtsRowIsAddedToThatDebtAndNotToTheTopRung() {
        PayoffProjection.Ranked plain = project(PlannedExtras.NONE);

        PayoffProjection.Ranked planned =
                project(PlannedExtras.in(GBP).add(MARCH, car.id(), money("1500.00")).build());

        ProjectionMonth march = rungNamed(planned, "Car loan").months().get(3);
        assertThat(march.plannedExtra()).isEqualTo(money("1500.00"));
        assertThat(march.amount())
                .isEqualTo(
                        rungNamed(plain, "Car loan")
                                .months()
                                .get(3)
                                .amount()
                                .plus(money("1500.00")));
        assertThat(rungNamed(planned, "Visa").months().get(3))
                .isEqualTo(rungNamed(plain, "Visa").months().get(3));
    }

    @Test
    void severalRowsInOneMonthAddUp() {
        PayoffProjection.Ranked planned =
                project(
                        PlannedExtras.in(GBP)
                                .add(MARCH, null, money("300.00"))
                                .add(MARCH, null, money("200.00"))
                                .add(MARCH, car.id(), money("100.00"))
                                .build());

        assertThat(rungNamed(planned, "Visa").months().get(3).plannedExtra())
                .isEqualTo(money("500.00"));
        assertThat(rungNamed(planned, "Car loan").months().get(3).plannedExtra())
                .isEqualTo(money("100.00"));
    }

    // ------------------------------------------------------------------------- overflow

    @Test
    void moreThanADebtOwesRollsOnToTheNextRungInTheSameMonth() {
        PayoffProjection.Ranked plain = project(PlannedExtras.NONE);

        PayoffProjection.Ranked planned =
                project(PlannedExtras.in(GBP).add(MARCH, visa.id(), money("20000.00")).build());

        PayoffProjection.Rung first = rungNamed(planned, "Visa");
        ProjectionMonth march = first.months().get(3);
        assertThat(march.balanceAfter().isPositive()).as("the Visa is cleared").isFalse();
        assertThat(march.amount())
                .as("a plan never pays a debt more than it owes")
                .isEqualTo(march.balance().plus(march.interest()));
        ProjectionMonth carMarch = rungNamed(planned, "Car loan").months().get(3);
        assertThat(carMarch.plannedExtra().isPositive())
                .as("what the Visa could not take went to the next rung")
                .isTrue();
        assertThat(total(planned, MARCH).minus(total(plain, MARCH)))
                .as("the whole $20,000 was spent: Visa's remainder and the rest")
                .isEqualTo(money("20000.00"));
    }

    @Test
    void aDebtsRowForAMonthAfterItClearedRollsOnWhole() {
        PayoffProjection.Ranked plain = project(PlannedExtras.NONE);
        YearMonth after = rungNamed(plain, "Visa").payoffMonth().plusMonths(2);

        PayoffProjection.Ranked planned =
                project(PlannedExtras.in(GBP).add(after, visa.id(), money("400.00")).build());

        assertThat(total(planned, after).minus(total(plain, after))).isEqualTo(money("400.00"));
        assertThat(rungNamed(planned, "Visa").months())
                .as("the cleared Visa has no row that month")
                .noneMatch(row -> row.month().equals(after));
    }

    @Test
    void aRowNoRungCanTakeIsNotSpent() {
        LadderDebt firm = noRollOver(visa);
        List<LadderDebt> only = List.of(firm);
        PayoffProjection.Ranked plain =
                (PayoffProjection.Ranked)
                        ladder.project(PayoffStrategy.AVALANCHE, money("185.00"), only, FIRST);

        PayoffProjection.Ranked planned =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                money("185.00"),
                                only,
                                FIRST,
                                Money.zero(GBP),
                                PlannedExtras.in(GBP).add(MARCH, null, money("500.00")).build());

        assertThat(planned)
                .as("the plan says not needed: nothing moves, and nothing is handed back")
                .isEqualTo(plain);
    }

    // ---------------------------------------------------------- Let the plan decide

    @Test
    void thePoolFollowsAvalancheToTheDearestDebtAndSnowballToTheSmallest() {
        PlannedExtras planned = PlannedExtras.in(GBP).add(MARCH, null, money("1000.00")).build();

        PayoffProjection.Ranked avalanche =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                debts(),
                                FIRST,
                                Money.zero(GBP),
                                planned);
        List<LadderDebt> bigVisa =
                List.of(car, student, debt(1, "Visa", "20000.00", "22.900", "185.00"));
        PayoffProjection.Ranked snowball =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.SNOWBALL,
                                MONTHLY,
                                bigVisa,
                                FIRST,
                                Money.zero(GBP),
                                planned);

        assertThat(rungNamed(avalanche, "Visa").months().get(3).plannedExtra())
                .isEqualTo(money("1000.00"));
        assertThat(rungNamed(snowball, "Student loan").months().get(3).plannedExtra())
                .as("snowball's top rung is the smallest balance, not the dearest rate")
                .isEqualTo(money("1000.00"));
        assertThat(rungNamed(snowball, "Visa").months().get(3).plannedExtra().isZero()).isTrue();
    }

    // ------------------------------------------------------------- the current month

    @Test
    void theFirstMonthTakesTheRowsAsGivenAndTheRegularMonthLessWhatWasPaid() {
        // The caller gives the current month's row already reduced to what is left of it, and the
        // payments that fulfil it no longer count as spent from the regular month (the service
        // does both). The ladder then adds the row to whatever the month still has to spend.
        LadderDebt paidOnVisa = paid(visa, "100.00");
        PayoffProjection.Ranked without =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, paidOnVisa),
                                FIRST);
        PayoffProjection.Ranked with =
                (PayoffProjection.Ranked)
                        ladder.project(
                                PayoffStrategy.AVALANCHE,
                                MONTHLY,
                                List.of(car, student, paidOnVisa),
                                FIRST,
                                Money.zero(GBP),
                                PlannedExtras.in(GBP).add(FIRST, null, money("500.00")).build());

        assertThat(total(with, FIRST).minus(total(without, FIRST))).isEqualTo(money("500.00"));
        assertThat(rungNamed(with, "Visa").months().get(0).plannedExtra())
                .isEqualTo(money("500.00"));
    }

    // -------------------------------------------------------------------------- the guard

    @Test
    void aRowInsideTheWindowKeepsTheEarlyExitABoundAndNotSwitchedOff() {
        LadderDebt family = debt(1, "Family loan", "2000.00", "0", "0.00");

        PayoffProjection withRow =
                ladder.project(
                        PayoffStrategy.AVALANCHE,
                        money("0.00"),
                        List.of(family),
                        FIRST,
                        Money.zero(GBP),
                        PlannedExtras.in(GBP).add(MARCH, null, money("500.00")).build());
        PayoffProjection beyondTheWindow =
                ladder.project(
                        PayoffStrategy.AVALANCHE,
                        money("0.00"),
                        List.of(family),
                        FIRST,
                        Money.zero(GBP),
                        PlannedExtras.in(GBP)
                                .add(
                                        FIRST.plusMonths(PayoffLadder.MAX_MONTHS + 5),
                                        null,
                                        money("500.00"))
                                .build());

        assertThat(withRow).isInstanceOf(PayoffProjection.Ranked.class);
        assertThat(
                        ((PayoffProjection.Ranked) withRow)
                                .rungs()
                                .getFirst()
                                .months()
                                .get(3)
                                .plannedExtra())
                .isEqualTo(money("500.00"));
        assertThat(beyondTheWindow)
                .as("a row past the months a projection covers cannot make it unbounded")
                .isEqualTo(new PayoffProjection.None(Projection.Reason.NEVER_CLEARS));
    }

    // ----------------------------------------------------------------------- the rows

    @Test
    void theBuilderAddsRowsUpAndIgnoresNothingPositive() {
        PlannedExtras planned =
                PlannedExtras.in(GBP)
                        .add(MARCH, null, money("100.00"))
                        .add(MARCH, null, money("50.00"))
                        .add(MARCH, visa.id(), money("25.00"))
                        .add(MARCH, null, money("0.00"))
                        .build();

        PlannedExtras.Month month = planned.in(MARCH);

        assertThat(month.pool()).isEqualTo(money("150.00"));
        assertThat(month.byDebt()).containsEntry(visa.id(), money("25.00"));
        assertThat(month.total()).isEqualTo(money("175.00"));
        assertThat(planned.in(MARCH.plusMonths(1))).isNull();
    }

    // -------------------------------------------------------------------------- helpers

    private PayoffProjection.Ranked project(PlannedExtras planned) {
        return (PayoffProjection.Ranked)
                ladder.project(
                        PayoffStrategy.AVALANCHE,
                        MONTHLY,
                        debts(),
                        FIRST,
                        Money.zero(GBP),
                        planned);
    }

    private static PayoffProjection.Rung rungNamed(PayoffProjection.Ranked plan, String name) {
        return plan.rungs().stream()
                .filter(rung -> rung.debt().name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    /** What the whole ladder paid in {@code month}. */
    private static Money total(PayoffProjection.Ranked plan, YearMonth month) {
        Money total = Money.zero(GBP);
        for (PayoffProjection.Rung rung : plan.rungs()) {
            for (ProjectionMonth row : rung.months()) {
                if (row.month().equals(month)) {
                    total = total.plus(row.amount());
                }
            }
        }
        return total;
    }

    private static LadderDebt paid(LadderDebt debt, String amount) {
        return new LadderDebt(
                debt.id(),
                debt.name(),
                debt.balance(),
                debt.apr(),
                debt.minimumPayment(),
                null,
                new FirstMonth(false, money(amount)));
    }

    private static LadderDebt noRollOver(LadderDebt debt) {
        return new LadderDebt(
                debt.id(),
                debt.name(),
                debt.balance(),
                debt.apr(),
                debt.minimumPayment(),
                null,
                FirstMonth.untouched(GBP),
                OwnPayments.minimumOnly(debt.minimumPayment()),
                false);
    }

    private static Money monthlyFor(List<LadderDebt> sampled, Random random) {
        Money minimums = Money.zero(GBP);
        for (LadderDebt debt : sampled) {
            minimums = minimums.plus(debt.minimumPayment());
        }
        return minimums.plus(Money.of(Samples.decimal(random, "0.00", "500.00", 2), GBP));
    }

    private static List<LadderDebt> sampledLadder(Random random) {
        int size = random.nextInt(2, 5);
        List<LadderDebt> sampled = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            BigDecimal balance = Samples.decimal(random, "100.00", "40000.00", 2);
            BigDecimal rate = Samples.decimal(random, "0.000", "34.999", 3);
            int fraction = random.nextInt(20, 91);
            sampled.add(
                    new LadderDebt(
                            id(index + 1),
                            "Debt " + (index + 1),
                            Money.of(balance, GBP),
                            rate,
                            Money.of(
                                    balance.divide(
                                            BigDecimal.valueOf(fraction), 2, RoundingMode.CEILING),
                                    GBP),
                            null));
        }
        return sampled;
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
