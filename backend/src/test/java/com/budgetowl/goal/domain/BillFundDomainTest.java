package com.budgetowl.goal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A bill's fund as a goal row (#212, ADR-0093), and the contribution rules its set-asides and moves
 * lean on, with no database: the switch's months, its name and target, and a contribution that
 * follows a bank's leg while keeping the month it counts in.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillFundDomainTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final Household HOUSEHOLD = Household.named("Ada and Grace", GBP);
    private static final UUID BILL = UUID.randomUUID();
    private static final UUID SAVINGS = UUID.randomUUID();
    private static final YearMonth JAN = YearMonth.of(2026, 1);

    private static Goal fund(String name, String target) {
        return Goal.fundFor(HOUSEHOLD, BILL, name, Money.of(target, "GBP"), SAVINGS, JAN);
    }

    // ---------------------------------------------------------------------------------- Goal

    @Test
    void a_fund_is_named_for_its_bill_kept_in_savings_and_counts_from_its_first_month() {
        Goal fund = fund("  Car insurance  ", "600");

        assertThat(fund.isFund()).isTrue();
        assertThat(fund.billId()).contains(BILL);
        assertThat(fund.name()).isEqualTo("Car insurance");
        assertThat(fund.targetAmount().amount()).isEqualByComparingTo("600");
        assertThat(fund.accountId()).contains(SAVINGS);
        assertThat(fund.savingFrom()).contains(JAN);
        assertThat(fund.savingUntil()).isEmpty();
        assertThat(fund.isArchived()).isFalse();
    }

    @Test
    void a_long_bill_name_is_cut_to_a_goal_name_and_a_bill_of_nothing_still_makes_a_fund() {
        Goal fund = fund("x".repeat(Goal.NAME_MAX_LENGTH + 20), "0");

        assertThat(fund.name()).hasSize(Goal.NAME_MAX_LENGTH);
        // A goal's target must be positive; a bill whose amount is nothing yet aims for 1.
        assertThat(fund.targetAmount().amount()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void a_fund_needs_its_bill_its_first_month_and_its_savings_account() {
        Money target = Money.of("600", "GBP");
        assertThatThrownBy(() -> Goal.fundFor(HOUSEHOLD, null, "Car", target, SAVINGS, JAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Goal.fundFor(HOUSEHOLD, BILL, "Car", target, SAVINGS, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Goal.fundFor(HOUSEHOLD, BILL, "Car", target, null, JAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Goal.fundFor(HOUSEHOLD, BILL, null, target, SAVINGS, JAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_plain_goal_is_no_fund_is_active_in_no_month_and_neither_stops_nor_reopens() {
        Goal goal = Goal.of(HOUSEHOLD, "Japan", Money.of("3500", "GBP"));

        assertThat(goal.isFund()).isFalse();
        assertThat(goal.billId()).isEmpty();
        assertThat(goal.savingFrom()).isEmpty();
        assertThat(goal.isActiveIn(JAN)).isFalse();
        assertThatThrownBy(() -> goal.stopSavingFrom(JAN.plusMonths(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(goal::reopen).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_fund_counts_from_its_first_month_until_the_month_it_stops() {
        Goal fund = fund("Car insurance", "600");

        assertThat(fund.isActiveIn(JAN.minusMonths(1))).isFalse();
        assertThat(fund.isActiveIn(JAN)).isTrue();
        assertThat(fund.isActiveIn(JAN.plusYears(3))).isTrue();

        fund.stopSavingFrom(JAN.plusMonths(3));
        assertThat(fund.savingUntil()).contains(JAN.plusMonths(3));
        assertThat(fund.isArchived()).isTrue();
        assertThat(fund.isActiveIn(JAN.plusMonths(2))).isTrue();
        // Off from the month it stops: that month no longer counts a share.
        assertThat(fund.isActiveIn(JAN.plusMonths(3))).isFalse();
        assertThat(fund.isActiveIn(JAN.minusMonths(1))).isFalse();
    }

    @Test
    void a_fund_stops_only_after_the_month_it_started() {
        Goal fund = fund("Car insurance", "600");

        assertThatThrownBy(() -> fund.stopSavingFrom(JAN))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> fund.stopSavingFrom(JAN.minusMonths(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(fund.savingUntil()).isEmpty();
    }

    @Test
    void reopening_a_stopped_fund_counts_it_again_in_every_month_from_its_first() {
        Goal fund = fund("Car insurance", "600");
        fund.stopSavingFrom(JAN.plusMonths(1));

        fund.reopen();

        assertThat(fund.savingUntil()).isEmpty();
        assertThat(fund.isArchived()).isFalse();
        assertThat(fund.isActiveIn(JAN.plusMonths(6))).isTrue();
    }

    @Test
    void a_goal_is_archived_and_unarchived_and_its_plan_change_is_dated() {
        Goal goal = Goal.of(HOUSEHOLD, "Japan", Money.of("3500", "GBP"));
        goal.archive();
        assertThat(goal.isArchived()).isTrue();
        goal.unarchive();
        assertThat(goal.isArchived()).isFalse();
        goal.keptIn(SAVINGS);
        assertThat(goal.accountId()).contains(SAVINGS);
        goal.keptIn(null);
        assertThat(goal.accountId()).isEmpty();
        java.time.Instant at = java.time.Instant.parse("2026-01-02T12:00:00Z");
        goal.planChanged(at);
        assertThat(goal.updatedAt()).isEqualTo(at);
        assertThatThrownBy(() -> goal.planChanged(null)).isInstanceOf(NullPointerException.class);
    }

    // ------------------------------------------------------------------------ GoalContribution

    @Test
    void a_set_aside_labelled_for_a_month_keeps_the_label_when_the_bank_redates_its_leg() {
        Goal fund = fund("Car insurance", "600");
        GoalContribution setAside =
                GoalContribution.to(fund, LocalDate.of(2026, 1, 31), Money.of("100", "GBP"));
        assertThat(setAside.period()).isEqualTo(JAN);

        setAside.labelAs(JAN.plusMonths(1));
        setAside.redateKeepingLabel(LocalDate.of(2026, 1, 28));
        assertThat(setAside.contributedOn()).isEqualTo(LocalDate.of(2026, 1, 28));
        assertThat(setAside.period()).isEqualTo(JAN.plusMonths(1));

        setAside.followKeepingLabel(LocalDate.of(2026, 2, 2), new BigDecimal("90.00"));
        assertThat(setAside.contributedOn()).isEqualTo(LocalDate.of(2026, 2, 2));
        assertThat(setAside.amount()).isEqualByComparingTo("90");
        assertThat(setAside.period()).isEqualTo(JAN.plusMonths(1));
    }

    @Test
    void following_a_leg_while_keeping_the_label_needs_money_that_arrived_on_a_date() {
        GoalContribution setAside =
                GoalContribution.to(fund("Car", "600"), LocalDate.of(2026, 1, 5), money("100"));

        assertThatThrownBy(
                        () ->
                                setAside.followKeepingLabel(
                                        LocalDate.of(2026, 1, 5), new BigDecimal("-1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                setAside.followKeepingLabel(
                                        LocalDate.of(2026, 1, 5), BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> setAside.followKeepingLabel(null, BigDecimal.TEN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> setAside.labelAs(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> setAside.redateKeepingLabel(null))
                .isInstanceOf(NullPointerException.class);
        assertThat(setAside.amount()).isEqualByComparingTo("100");
    }

    @Test
    void a_contribution_follows_its_leg_in_the_right_direction_and_moves_its_month() {
        GoalContribution deposit =
                GoalContribution.to(fund("Car", "600"), LocalDate.of(2026, 1, 5), money("100"));
        deposit.follow(LocalDate.of(2026, 2, 1), new BigDecimal("120"));
        assertThat(deposit.amount()).isEqualByComparingTo("120");
        assertThat(deposit.period()).isEqualTo(JAN.plusMonths(1));
        assertThatThrownBy(() -> deposit.follow(LocalDate.of(2026, 2, 1), new BigDecimal("-5")))
                .isInstanceOf(IllegalArgumentException.class);

        GoalContribution withdrawal =
                GoalContribution.to(fund("Car", "600"), LocalDate.of(2026, 1, 5), money("-50"));
        withdrawal.followWithdrawal(LocalDate.of(2026, 1, 9), new BigDecimal("-60"));
        assertThat(withdrawal.amount()).isEqualByComparingTo("-60");
        assertThatThrownBy(
                        () ->
                                withdrawal.followWithdrawal(
                                        LocalDate.of(2026, 1, 9), new BigDecimal("60")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> withdrawal.followWithdrawal(LocalDate.of(2026, 1, 9), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_recorded_transfer_is_owned_until_it_is_only_linked_and_a_link_never_is() {
        GoalContribution setAside =
                GoalContribution.to(fund("Car", "600"), LocalDate.of(2026, 1, 5), money("100"));
        assertThat(setAside.recordedTransaction()).isFalse();
        assertThat(setAside.transactionId()).isEmpty();

        UUID leg = UUID.randomUUID();
        setAside.recordedWith(leg);
        assertThat(setAside.recordedTransaction()).isTrue();
        assertThat(setAside.transactionId()).contains(leg);
        setAside.onlyLinked();
        assertThat(setAside.recordedTransaction()).isFalse();
        assertThat(setAside.transactionId()).contains(leg);

        setAside.recordedWith(leg);
        setAside.evidencedBy(null);
        // Recorded with nothing behind it reads as not recorded: nothing to delete.
        assertThat(setAside.recordedTransaction()).isFalse();
        assertThatThrownBy(() -> setAside.recordedWith(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_contribution_is_in_its_goals_currency_and_a_check_in_gives_only_a_surplus() {
        Goal fund = fund("Car", "600");
        LocalDate on = LocalDate.of(2026, 1, 5);
        assertThatThrownBy(() -> GoalContribution.to(fund, on, Money.of("10", "EUR")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GoalContribution.fromCheckIn(fund, on, money("0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GoalContribution.fromCheckIn(fund, on, money("-10")))
                .isInstanceOf(IllegalArgumentException.class);
        GoalContribution surplus = GoalContribution.fromCheckIn(fund, on, money("25"));
        assertThat(surplus.provenance()).isEqualTo(ContributionProvenance.CHECK_IN);
        assertThat(GoalContribution.to(fund, on, money("25")).provenance())
                .isEqualTo(ContributionProvenance.USER_LOGGED);
        assertThatThrownBy(() -> surplus.correctAmount(money("5"), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_note_is_trimmed_cleared_when_blank_or_absent_and_refused_when_long() {
        GoalContribution setAside =
                GoalContribution.to(fund("Car", "600"), LocalDate.of(2026, 1, 5), money("100"));
        setAside.annotate("  for June  ");
        assertThat(setAside.note()).contains("for June");
        setAside.annotate(null);
        assertThat(setAside.note()).isEmpty();
        setAside.annotate("for June");
        setAside.annotate("   ");
        assertThat(setAside.note()).isEmpty();
        assertThatThrownBy(
                        () -> setAside.annotate("x".repeat(GoalContribution.NOTE_MAX_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Money money(String amount) {
        return Money.of(amount, "GBP");
    }
}
