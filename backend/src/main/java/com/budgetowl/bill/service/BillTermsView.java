package com.budgetowl.bill.service;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One row of a bill's amount history.
 *
 * @param effectiveFrom the first due date these apply to; null for the first row, which has always
 *     applied
 * @param tolerance null unless the amount varies
 */
public record BillTermsView(
        UUID id,
        LocalDate effectiveFrom,
        Money expectedAmount,
        boolean amountVaries,
        BigDecimal tolerance) {

    /** Redacted: an amount is somebody's rent. */
    @Override
    public String toString() {
        return "BillTermsView[id=" + id + "]";
    }
}
