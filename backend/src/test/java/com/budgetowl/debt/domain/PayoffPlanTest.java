package com.budgetowl.debt.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The plan and its snapshot: two figures the household chose, and what they projected at the moment
 * they last changed.
 *
 * <p>The plan stores the extra the household chose on top of its minimums; the total is derived on
 * every read and only written alongside for a release that reads it.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PayoffPlanTest {

    private static final Currency GBP = Currency.getInstance("GBP");

    @Test
    void a_new_plan_plans_its_minimums_and_no_extra() {
        Household household = household();

        Instant now = Instant.parse("2026-11-29T09:00:00Z");

        PayoffPlan plan = PayoffPlan.of(household, "AVALANCHE", Money.of("645.00", "GBP"), now);

        assertThat(plan.householdId()).isEqualTo(household.id());
        assertThat(plan.strategy()).isEqualTo("AVALANCHE");
        assertThat(plan.extraAmount(GBP)).isEqualTo(Money.zero(GBP));
        assertThat(plan.freedSince()).as("frees no payoff from before it").isEqualTo(now);
        assertThat(plan.id()).isNull();
        assertThat(plan.version()).isZero();
        assertThat(plan.createdAt()).isNull();
        assertThat(plan.updatedAt()).isNull();
    }

    @Test
    void any_extra_from_zero_up_is_accepted_and_a_negative_one_is_not() {
        PayoffPlan plan = PayoffPlan.of(household(), "AVALANCHE", Money.zero(GBP), Instant.EPOCH);

        assertThatCode(() -> plan.commit(Money.zero(GBP), Money.zero(GBP)))
                .doesNotThrowAnyException();
        plan.commit(Money.of("260.00", "GBP"), Money.of("645.00", "GBP"));
        assertThat(plan.extraAmount(GBP)).isEqualTo(Money.of("260.00", "GBP"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> plan.commit(Money.of("-1.00", "GBP"), Money.zero(GBP)));
        assertThatNullPointerException().isThrownBy(() -> plan.commit(null, Money.zero(GBP)));
    }

    @Test
    void a_plan_always_has_a_strategy() {
        PayoffPlan plan = PayoffPlan.of(household(), "AVALANCHE", Money.zero(GBP), Instant.EPOCH);

        plan.attackIn("  SNOWBALL  ");
        assertThat(plan.strategy()).isEqualTo("SNOWBALL");
        assertThatIllegalArgumentException().isThrownBy(() -> plan.attackIn("   "));
        assertThatNullPointerException().isThrownBy(() -> plan.attackIn(null));
    }

    @Test
    void prints_the_strategy_and_not_the_amount() {
        PayoffPlan plan =
                Ids.withId(
                        PayoffPlan.of(
                                household(),
                                "AVALANCHE",
                                Money.of("905.00", "GBP"),
                                Instant.EPOCH));

        // The monthly amount is a statement of disposable income. The random id is cut out first:
        // a UUID's hex can contain "905" by chance, which made this fail now and then (#117).
        String printed = plan.toString().replace(plan.id().toString(), "");
        assertThat(printed).contains("AVALANCHE").doesNotContain("905");
    }

    @Test
    void a_snapshot_carries_a_projection_or_neither_of_its_halves() {
        Household household = household();
        Instant takenAt = Instant.parse("2026-11-24T09:00:00Z");

        PayoffPlanSnapshot taken =
                PayoffPlanSnapshot.of(
                        household,
                        takenAt,
                        "AVALANCHE",
                        Money.of("905.00", "GBP"),
                        YearMonth.of(2029, 5),
                        Money.of("3456.78", "GBP"));

        assertThat(taken.householdId()).isEqualTo(household.id());
        assertThat(taken.takenAt()).isEqualTo(takenAt);
        assertThat(taken.strategy()).isEqualTo("AVALANCHE");
        assertThat(taken.monthlyAmount()).isEqualByComparingTo("905.0000");
        assertThat(taken.currency()).isEqualTo("GBP");
        assertThat(taken.debtFreeMonth()).contains(YearMonth.of(2029, 5));
        assertThat(taken.totalInterest()).isPresent();
        assertThat(taken.id()).isNull();
        assertThat(taken.createdAt()).isNull();

        PayoffPlanSnapshot nothingToProject =
                PayoffPlanSnapshot.of(
                        household, takenAt, "AVALANCHE", Money.of("10.00", "GBP"), null, null);
        assertThat(nothingToProject.debtFreeMonth()).isEmpty();
        assertThat(nothingToProject.totalInterest()).isEmpty();

        // Half a projection renders as half a comparison: a date the household cannot check, or a
        // cost with no end. ck_payoff_plan_snapshots_projection_is_whole says the same thing.
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                PayoffPlanSnapshot.of(
                                        household,
                                        takenAt,
                                        "AVALANCHE",
                                        Money.of("905.00", "GBP"),
                                        YearMonth.of(2029, 5),
                                        null));
        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                PayoffPlanSnapshot.of(
                                        household,
                                        null,
                                        "AVALANCHE",
                                        Money.of("905.00", "GBP"),
                                        null,
                                        null));
    }

    @Test
    void a_snapshot_prints_when_and_in_what_currency_and_nothing_else() {
        // A fixed id: a random one could itself contain "905" or "3456" and fail the test.
        UUID id = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        PayoffPlanSnapshot taken =
                Ids.withId(
                        PayoffPlanSnapshot.of(
                                household(),
                                Instant.parse("2026-11-24T09:00:00Z"),
                                "AVALANCHE",
                                Money.of("905.00", "GBP"),
                                YearMonth.of(2029, 5),
                                Money.of("3456.78", "GBP")),
                        id);

        assertThat(taken.toString())
                .isEqualTo(
                        "PayoffPlanSnapshot[id="
                                + id
                                + ", takenAt=2026-11-24T09:00:00Z, currency=GBP]")
                .doesNotContain("905")
                .doesNotContain("3456")
                .doesNotContain("2029-05");
    }

    private static Household household() {
        return Ids.withId(Household.named("Home", GBP));
    }
}
