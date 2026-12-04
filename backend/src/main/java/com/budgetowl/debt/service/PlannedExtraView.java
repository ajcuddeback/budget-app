package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.UUID;

/**
 * One planned extra as a screen reads it (ADR-0057): the row, how much of it has been paid, what is
 * left, what the plan counts of it, and where the money goes.
 *
 * @param debtId the debt it was planned for, or null for Let the plan decide
 * @param debtName that debt's name, or null
 * @param amount in the debt's currency, or the base currency for Let the plan decide
 * @param paid the parts of the payments linked to it, in any month
 * @param remaining {@code max(0, amount − paid)}
 * @param counted what the plan counts of it: nothing for a past month, what is {@code remaining}
 *     for the current one, the whole of it for a later one, and nothing for an archived debt or
 *     where no rung can take the money
 * @param budgeted what the month's budget counts of it (ADR-0052): the whole {@code amount} for the
 *     current month or a later one, paid yet or not, because logging a payment never moves What's
 *     left; nothing for a past month, an archived debt or where no rung can take the money
 * @param target where the money goes, derived on every read and never stored
 * @param notNeeded true when the projection finds no rung that can take it, false when it spends
 *     it, and null where no projection was made for this reading
 */
public record PlannedExtraView(
        UUID id,
        UUID debtId,
        String debtName,
        YearMonth month,
        Money amount,
        String note,
        Money paid,
        Money remaining,
        Money counted,
        Money budgeted,
        Target target,
        Boolean notNeeded,
        long version) {

    /**
     * Where a planned extra's money goes now.
     *
     * @param debtId the debt, or null when none can take it
     * @param reason null when {@code debtId} takes it; otherwise {@code archived} (a debt's row for
     *     an archived debt, which is not counted), {@code paid-off} (the debt has cleared, so the
     *     row rolls on to the plan's top rung) or {@code no-rung} (no debt can take it)
     */
    public record Target(UUID debtId, String name, String reason) {

        @Override
        public String toString() {
            return "Target[debtId=" + debtId + ", reason=" + reason + "]";
        }
    }

    @Override
    public String toString() {
        return "PlannedExtraView[id=" + id + ", month=" + month + "]";
    }

    /** One page of rows. */
    public record Page(
            java.util.List<PlannedExtraView> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        public Page {
            content = java.util.List.copyOf(content);
        }
    }
}
