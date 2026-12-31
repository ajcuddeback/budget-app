package com.budgetowl.common.schedule.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import java.time.DayOfWeek;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * The combination rules Bean Validation cannot say: every few months needs its count and first due
 * date and nothing else, and no other kind takes a count (#210).
 */
class ScheduleRequestTest {

    private static final LocalDate MARCH_4 = LocalDate.of(2027, 3, 4);

    @Test
    void everyFewMonthsTakesItsCountAndFirstDueDate() {
        Recurrence quarterly =
                new ScheduleRequest(ScheduleKind.EVERY_N_MONTHS, null, null, null, MARCH_4, 3)
                        .toRecurrence();

        assertThat(quarterly).isEqualTo(Recurrence.everyFewMonths(3, MARCH_4));
        assertThat(ScheduleResponse.of(quarterly).everyMonths()).isEqualTo(3);
        assertThat(ScheduleResponse.of(quarterly).anchorDate()).isEqualTo(MARCH_4);
    }

    @Test
    void everyFewMonthsWithoutItsCountOrDateIsRefusedNamingTheField() {
        refused(
                new ScheduleRequest(ScheduleKind.EVERY_N_MONTHS, null, null, null, MARCH_4, null),
                "everyMonths");
        refused(
                new ScheduleRequest(ScheduleKind.EVERY_N_MONTHS, null, null, null, null, 3),
                "anchorDate");
    }

    @Test
    void everyFewMonthsRefusesAnotherKindsParameters() {
        refused(
                new ScheduleRequest(ScheduleKind.EVERY_N_MONTHS, 4, null, null, MARCH_4, 3),
                "dayOfMonth");
        refused(
                new ScheduleRequest(ScheduleKind.EVERY_N_MONTHS, null, 3, null, MARCH_4, 3),
                "month");
        refused(
                new ScheduleRequest(
                        ScheduleKind.EVERY_N_MONTHS, null, null, DayOfWeek.MONDAY, MARCH_4, 3),
                "dayOfWeek");
    }

    @Test
    void noOtherKindTakesACount() {
        refused(new ScheduleRequest(ScheduleKind.MONTHLY, 4, null, null, null, 3), "everyMonths");
        refused(new ScheduleRequest(ScheduleKind.YEARLY, 4, 3, null, null, 3), "everyMonths");
        refused(
                new ScheduleRequest(ScheduleKind.IRREGULAR, null, null, null, null, 3),
                "everyMonths");
        refused(
                new ScheduleRequest(ScheduleKind.ONE_TIME, null, null, null, MARCH_4, 3),
                "everyMonths");
    }

    @Test
    void aClientBeforeEveryFewMonthsSendsNoCountAndIsReadAsBefore() {
        assertThat(new ScheduleRequest(ScheduleKind.MONTHLY, 4, null, null, null).toRecurrence())
                .isEqualTo(Recurrence.monthly(4));
        assertThat(
                        new ScheduleRequest(ScheduleKind.IRREGULAR, null, null, null, null)
                                .toRecurrence())
                .isEqualTo(Recurrence.irregular());
    }

    private static void refused(ScheduleRequest request, String field) {
        assertThatThrownBy(request::toRecurrence)
                .isInstanceOfSatisfying(
                        InvalidRequestException.class,
                        e -> assertThat(e.params()).containsEntry("field", field));
    }
}
