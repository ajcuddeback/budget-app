package com.budgetowl.checkin.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.budgetowl.common.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CheckInRefusalTest {

    @Test
    void anOpenDraftNamesItsWeek() {
        IsoWeek week = IsoWeek.startingOn(LocalDate.of(2026, 3, 2));

        CheckInRefusal refusal = CheckInRefusal.draftOpen(week);

        assertThat(refusal.errorCode()).isEqualTo(ErrorCode.CHECK_IN_DRAFT_OPEN);
        assertThat(refusal.params()).containsExactly(Map.entry("week", week.toString()));
        assertThat(refusal).hasMessage("check-in refused: check-in-draft-open");
    }

    @Test
    void theRefusalsWithNothingToNameCarryNoParameters() {
        assertThat(CheckInRefusal.weekOutOfRange().errorCode())
                .isEqualTo(ErrorCode.CHECK_IN_WEEK_OUT_OF_RANGE);
        assertThat(CheckInRefusal.weekOutOfRange().params()).isEmpty();
        assertThat(CheckInRefusal.completed().errorCode()).isEqualTo(ErrorCode.CHECK_IN_COMPLETED);
        assertThat(CheckInRefusal.completed().params()).isEmpty();
    }

    @Test
    void anIncompleteCheckInPointsAtTheAllocation() {
        CheckInRefusal refusal = CheckInRefusal.incomplete();

        assertThat(refusal.errorCode()).isEqualTo(ErrorCode.CHECK_IN_INCOMPLETE);
        assertThat(refusal.params()).containsExactly(Map.entry("items", List.of("alloc")));
    }

    @Test
    void aStaleRefusalListsEachItemWithItsReasonInOrder() {
        CheckInRefusal refusal =
                CheckInRefusal.stale(
                        List.of(
                                new CheckInRefusal.Stale("cat.1", StaleReason.SUBJECT_GONE),
                                new CheckInRefusal.Stale(null, StaleReason.BASIS_CHANGED)));

        assertThat(refusal.errorCode()).isEqualTo(ErrorCode.CHECK_IN_STALE);
        assertThat(refusal.params())
                .containsExactly(
                        Map.entry(
                                "items",
                                List.of(
                                        Map.of("itemKey", "cat.1", "reason", "subject-gone"),
                                        Map.of("reason", "basis-changed"))));
    }

    @Test
    void aStaleItemNeedsAReason() {
        assertThatNullPointerException().isThrownBy(() -> new CheckInRefusal.Stale("cat.1", null));
    }

    @Test
    void aRefusalCarriesNoStack() {
        assertThat(CheckInRefusal.completed().getStackTrace()).isEmpty();
    }
}
