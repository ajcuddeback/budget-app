package com.budgetowl.planlink.web;

import jakarta.validation.constraints.AssertTrue;
import java.time.LocalDate;
import java.util.UUID;

/** What the plan-link endpoints accept. */
final class PlanLinkRequests {

    private PlanLinkRequests() {}

    /**
     * Attach a transaction to what it paid: a bill occurrence ({@code billId} and {@code dueDate}),
     * or an expected paycheck ({@code incomeSourceId} and {@code payDate}). Exactly one of the two.
     *
     * <p>{@code rememberRule}, optional and false when absent, also writes the charge rule for the
     * transaction's payee and account, as the weekly check-in does. It belongs to a bill.
     *
     * <p>The household is never a field: it is the caller's own, and every id here is looked up
     * through it.
     */
    record AttachToPlanRequest(
            UUID billId,
            LocalDate dueDate,
            UUID incomeSourceId,
            LocalDate payDate,
            Boolean rememberRule,
            Boolean recordDebtPayment) {

        @AssertTrue(
                message =
                        "name either billId with dueDate, or incomeSourceId with payDate, and"
                                + " rememberRule and recordDebtPayment only with a bill")
        boolean isExactlyOneTarget() {
            boolean bill = billId != null && dueDate != null;
            boolean paycheck = incomeSourceId != null && payDate != null;
            boolean strayBill = (billId != null) != (dueDate != null);
            boolean strayPaycheck = (incomeSourceId != null) != (payDate != null);
            if (strayBill || strayPaycheck || bill == paycheck) {
                return false;
            }
            return !paycheck || (!Boolean.TRUE.equals(rememberRule) && !recordsDebtPayment());
        }

        boolean recordsDebtPayment() {
            return Boolean.TRUE.equals(recordDebtPayment);
        }

        boolean remembers() {
            return Boolean.TRUE.equals(rememberRule);
        }
    }
}
