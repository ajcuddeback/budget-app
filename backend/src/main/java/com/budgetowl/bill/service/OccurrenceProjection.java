package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.common.schedule.Projection;
import java.time.LocalDate;
import java.util.List;

/**
 * Merges a bill's projected dates for a period with whatever was recorded against it, by {@link
 * Projection}'s three steps (ADR-0032).
 */
final class OccurrenceProjection {

    private OccurrenceProjection() {}

    /**
     * @param projected the schedule's dates for the period, in order. Empty for an {@code
     *     IRREGULAR} bill and for a {@code YEARLY} one outside its month
     * @param recorded the rows stored for that period, in any order
     * @return every occurrence the period has, by due date
     */
    static List<ProjectedOccurrence> merge(
            List<LocalDate> projected, List<BillOccurrence> recorded) {
        return Projection.merge(projected, recorded, BillOccurrence::dueDate).stream()
                .map(slot -> new ProjectedOccurrence(slot.date(), slot.recorded()))
                .toList();
    }
}
