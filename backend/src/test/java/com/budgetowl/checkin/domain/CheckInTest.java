package com.budgetowl.checkin.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CheckInTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID ADA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID GRACE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000099");
    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 2);
    private static final IsoWeek WEEK = IsoWeek.startingOn(MONDAY);
    private static final Instant NOW = Instant.parse("2026-03-08T18:00:00Z");
    private static final Instant FINISHED = Instant.parse("2026-03-08T18:30:00Z");

    @Test
    void aNewCheckInIsADraftForItsHouseholdsWeek() {
        CheckIn checkIn = CheckIn.start(household(), WEEK, MONDAY.minusDays(7), ADA, NOW);

        assertThat(checkIn.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(checkIn.week()).isEqualTo(WEEK);
        assertThat(checkIn.windowStart()).isEqualTo(MONDAY.minusDays(7));
        assertThat(checkIn.startedBy()).contains(ADA);
        assertThat(checkIn.status()).isEqualTo(CheckInStatus.DRAFT);
        assertThat(checkIn.isCompleted()).isFalse();
        assertThat(checkIn.updatedAt()).isEqualTo(NOW);
        assertThat(checkIn.completedBy()).isEmpty();
        assertThat(checkIn.completedAt()).isEmpty();
        assertThat(checkIn.currency()).isEmpty();
        assertThat(checkIn.weekSpending()).isEmpty();
        assertThat(checkIn.nextWeekTarget()).isEmpty();
    }

    @Test
    void aCheckInMayLookBackFromItsMondayUpToTwentyOneDaysBefore() {
        CheckIn fromMonday = CheckIn.start(household(), WEEK, MONDAY, ADA, NOW);
        CheckIn longest = CheckIn.start(household(), WEEK, MONDAY.minusDays(21), ADA, NOW);

        assertThat(fromMonday.windowStart()).isEqualTo(MONDAY);
        assertThat(longest.windowStart()).isEqualTo(MONDAY.minusDays(21));
    }

    @Test
    void aWindowStartingAfterTheMondayIsRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CheckIn.start(household(), WEEK, MONDAY.plusDays(1), ADA, NOW))
                .withMessageContaining("28 days");
    }

    @Test
    void aWindowReachingMoreThanTwentyOneDaysBackIsRefused() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CheckIn.start(household(), WEEK, MONDAY.minusDays(22), ADA, NOW));
    }

    @Test
    void aCheckInNeedsAHouseholdAWeekAWindowAndATime() {
        assertThatNullPointerException()
                .isThrownBy(() -> CheckIn.start(null, WEEK, MONDAY, ADA, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> CheckIn.start(household(), null, MONDAY, ADA, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> CheckIn.start(household(), WEEK, null, ADA, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> CheckIn.start(household(), WEEK, MONDAY, ADA, null));
    }

    @Test
    void touchingADraftMovesItToALaterTime() {
        CheckIn checkIn = draft();

        checkIn.touch(NOW.plusSeconds(5));

        assertThat(checkIn.updatedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void touchingInTheSameInstantStillMovesItByAMicrosecond() {
        CheckIn checkIn = draft();

        checkIn.touch(NOW);

        assertThat(checkIn.updatedAt()).isEqualTo(NOW.plus(1, ChronoUnit.MICROS));
    }

    @Test
    void touchingWithAnEarlierClockNeverMovesItBackwards() {
        CheckIn checkIn = draft();

        checkIn.touch(NOW.minusSeconds(60));

        assertThat(checkIn.updatedAt()).isEqualTo(NOW.plus(1, ChronoUnit.MICROS));
    }

    @Test
    void touchingNeedsATime() {
        CheckIn checkIn = draft();

        assertThatNullPointerException().isThrownBy(() -> checkIn.touch(null));
    }

    @Test
    void completingWritesTheSnapshotAndClosesTheCheckIn() {
        CheckIn checkIn = draft();

        checkIn.complete(
                GRACE,
                FINISHED,
                gbp("300.00"),
                gbp("240.00"),
                gbp("60.00"),
                gbp("360.00"),
                YearMonth.of(2028, 5));

        assertThat(checkIn.status()).isEqualTo(CheckInStatus.COMPLETED);
        assertThat(checkIn.isCompleted()).isTrue();
        assertThat(checkIn.completedBy()).contains(GRACE);
        assertThat(checkIn.completedAt()).contains(FINISHED);
        assertThat(checkIn.updatedAt()).isEqualTo(FINISHED);
        assertThat(checkIn.currency()).contains(GBP);
        assertThat(checkIn.weekTarget())
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("300.00"));
        assertThat(checkIn.weekSpending())
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("240.00"));
        assertThat(checkIn.rolledOver())
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("60.00"));
        assertThat(checkIn.nextWeekTarget())
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("360.00"));
        assertThat(checkIn.debtFreeMonth()).contains(YearMonth.of(2028, 5));
    }

    @Test
    void aSnapshotWithNoTargetNoRollOverAndNoDebtFreeMonthStoresNone() {
        CheckIn checkIn = draft();

        checkIn.complete(GRACE, FINISHED, null, gbp("240.00"), null, gbp("300.00"), null);

        assertThat(checkIn.weekTarget()).isEmpty();
        assertThat(checkIn.rolledOver()).isEmpty();
        assertThat(checkIn.debtFreeMonth()).isEmpty();
        assertThat(checkIn.isCompleted()).isTrue();
    }

    @Test
    void aSnapshotIsInOneCurrency() {
        Money euros = Money.of("10.00", "EUR");

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                euros,
                                                gbp("1.00"),
                                                null,
                                                gbp("1.00"),
                                                null))
                .withMessageContaining("one currency");
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                null,
                                                gbp("1.00"),
                                                euros,
                                                gbp("1.00"),
                                                null));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                null,
                                                gbp("1.00"),
                                                null,
                                                euros,
                                                null));
    }

    @Test
    void aFailedCompletionLeavesTheDraftOpen() {
        CheckIn checkIn = draft();

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                checkIn.complete(
                                        GRACE,
                                        FINISHED,
                                        null,
                                        gbp("1.00"),
                                        Money.of("1.00", "EUR"),
                                        gbp("1.00"),
                                        null));
        assertThat(checkIn.isCompleted()).isFalse();
        assertThat(checkIn.currency()).isEmpty();
    }

    @Test
    void onlyAPositiveSurplusIsRolledOver() {
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                null,
                                                gbp("1.00"),
                                                gbp("0.00"),
                                                gbp("1.00"),
                                                null))
                .withMessageContaining("positive surplus");
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                null,
                                                gbp("1.00"),
                                                gbp("-5.00"),
                                                gbp("1.00"),
                                                null));
    }

    @Test
    void aSurplusOfOneMinorUnitIsRolledOver() {
        CheckIn checkIn = draft();

        checkIn.complete(GRACE, FINISHED, null, gbp("1.00"), gbp("0.01"), gbp("1.00"), null);

        assertThat(checkIn.rolledOver())
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("0.01"));
    }

    @Test
    void completingNeedsTheSpendingTheNextTargetAndATime() {
        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                null,
                                                null,
                                                null,
                                                gbp("1.00"),
                                                null));
        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                FINISHED,
                                                null,
                                                gbp("1.00"),
                                                null,
                                                null,
                                                null));
        assertThatNullPointerException()
                .isThrownBy(
                        () ->
                                draft().complete(
                                                GRACE,
                                                null,
                                                null,
                                                gbp("1.00"),
                                                null,
                                                gbp("1.00"),
                                                null));
    }

    @Test
    void aCompletedCheckInIsReadOnly() {
        CheckIn checkIn = completed();

        assertThatIllegalStateException()
                .isThrownBy(() -> checkIn.touch(FINISHED.plusSeconds(1)))
                .withMessageContaining("read-only");
        assertThatIllegalStateException()
                .isThrownBy(
                        () ->
                                checkIn.complete(
                                        ADA,
                                        FINISHED.plusSeconds(1),
                                        null,
                                        gbp("9.00"),
                                        null,
                                        gbp("9.00"),
                                        null));
        assertThat(checkIn.updatedAt()).isEqualTo(FINISHED);
        assertThat(checkIn.completedBy()).contains(GRACE);
    }

    @Test
    void printsIdsAndTheWeekButNoFigures() {
        CheckIn checkIn = Ids.withId(completed(), ID);

        assertThat(checkIn)
                .hasToString("CheckIn[id=" + ID + ", weekStart=2026-03-02, status=COMPLETED]");
        assertThat(checkIn.id()).isEqualTo(ID);
    }

    private static CheckIn draft() {
        return CheckIn.start(household(), WEEK, MONDAY, ADA, NOW);
    }

    private static CheckIn completed() {
        CheckIn checkIn = draft();
        checkIn.complete(GRACE, FINISHED, null, gbp("240.00"), null, gbp("300.00"), null);
        return checkIn;
    }

    private static Money gbp(String amount) {
        return Money.of(amount, "GBP");
    }

    private static Household household() {
        return Ids.withId(Household.named("Ada and Grace", GBP), HOUSEHOLD);
    }
}
