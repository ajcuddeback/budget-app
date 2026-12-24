package com.budgetowl.bill.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.schedule.Recurrence;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** {@link BillInputs#endingOn}: the bills that stop with the debt the plan clears (ADR-0081). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillInputsTest {

    private static final LocalDate LEAP_END = YearMonth.of(2028, 2).atEndOfMonth();

    @Test
    void a_bill_ends_on_the_day_given_and_has_no_date_after_it() {
        BillRow car = row(Recurrence.monthly(31), null);
        BillInputs ended = inputs(car).endingOn(Map.of(car.id(), LEAP_END));

        BillRow row = ended.bills().getFirst();
        assertThat(row.endDate()).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThat(row.datesIn(YearMonth.of(2028, 2))).containsExactly(LEAP_END);
        assertThat(row.datesIn(YearMonth.of(2028, 3))).isEmpty();
    }

    @Test
    void an_end_that_comes_sooner_is_kept() {
        LocalDate sooner = LocalDate.of(2028, 1, 31);
        BillRow gym = row(Recurrence.monthly(1), sooner);

        assertThat(inputs(gym).endingOn(Map.of(gym.id(), LEAP_END)).bills().getFirst().endDate())
                .isEqualTo(sooner);
    }

    @Test
    void the_other_bills_and_an_empty_map_change_nothing() {
        BillRow rent = row(Recurrence.monthly(1), null);
        BillInputs inputs = inputs(rent);

        assertThat(inputs.endingOn(Map.of())).isSameAs(inputs);
        assertThat(inputs.endingOn(Map.of(UUID.randomUUID(), LEAP_END)).bills())
                .containsExactly(rent);
    }

    private static BillRow row(Recurrence schedule, LocalDate end) {
        return new BillRow(
                UUID.randomUUID(),
                "Car payment",
                null,
                schedule,
                true,
                null,
                end,
                null,
                null,
                Instant.EPOCH,
                Instant.EPOCH,
                0);
    }

    private static BillInputs inputs(BillRow row) {
        return new BillInputs(
                Currency.getInstance("USD"),
                LocalDate.of(2027, 12, 1),
                YearMonth.of(2028, 2),
                List.of(row),
                Map.of(),
                Map.of(),
                new BillTermRow.History(List.of()),
                Map.of(),
                Map.of(),
                Map.of());
    }
}
