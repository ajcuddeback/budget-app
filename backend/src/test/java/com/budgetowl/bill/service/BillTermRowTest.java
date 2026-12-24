package com.budgetowl.bill.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The change-from-a-date rule as values: what the planner applies to a bill (#85, ADR-0056). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillTermRowTest {

    private static final UUID RENT = UUID.randomUUID();
    private static final LocalDate MARCH = LocalDate.of(2027, 3, 1);
    private static final LocalDate MAY = LocalDate.of(2027, 5, 1);

    private static BillTermRow row(LocalDate from, String amount) {
        return new BillTermRow(RENT, from, new BigDecimal(amount), false, null);
    }

    @Test
    void a_change_from_a_date_replaces_the_rows_from_it_and_keeps_the_ones_before() {
        List<BillTermRow> rows =
                List.of(row(null, "900.00"), row(MARCH, "950.00"), row(MAY, "975.00"));

        List<BillTermRow> changed =
                BillTermRow.changedFrom(
                        rows, LocalDate.of(2027, 4, 1), new BigDecimal("1000.00"), null, null);

        assertThat(changed).hasSize(3);
        assertThat(BillTermRow.inEffectOn(changed, LocalDate.of(2027, 2, 28)).expectedAmount())
                .isEqualByComparingTo("900.00");
        assertThat(BillTermRow.inEffectOn(changed, LocalDate.of(2027, 3, 31)).expectedAmount())
                .isEqualByComparingTo("950.00");
        assertThat(BillTermRow.inEffectOn(changed, LocalDate.of(2027, 6, 1)).expectedAmount())
                .as("May's row went with the change from April")
                .isEqualByComparingTo("1000.00");
    }

    @Test
    void a_change_to_the_figures_already_in_force_changes_nothing() {
        List<BillTermRow> rows = List.of(row(null, "900.00"), row(MAY, "975.00"));

        assertThat(BillTermRow.changedFrom(rows, MARCH, new BigDecimal("900.0000"), null, null))
                .containsExactlyElementsOf(rows);
    }

    @Test
    void the_first_row_is_never_replaced_by_a_dated_change() {
        assertThat(BillTermRow.replacedBy(null, MARCH)).isFalse();
        assertThat(BillTermRow.replacedBy(MARCH, MARCH)).isTrue();
        assertThat(BillTermRow.replacedBy(MAY, MARCH)).isTrue();
        assertThat(BillTermRow.replacedBy(LocalDate.of(2027, 2, 28), MARCH)).isFalse();
    }
}
