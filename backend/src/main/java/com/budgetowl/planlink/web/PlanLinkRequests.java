package com.budgetowl.planlink.web;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.planlink.service.PlanLinkTarget;
import jakarta.validation.constraints.AssertTrue;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * What the plan-link endpoints accept. Public because the transaction form's {@code planLink} field
 * (#115) takes the very same body as {@code POST /api/transactions/{id}/plan-link}.
 */
public final class PlanLinkRequests {

    private PlanLinkRequests() {}

    /**
     * Attach a transaction to what it paid: a bill occurrence ({@code billId} and {@code dueDate}),
     * or an expected paycheck ({@code incomeSourceId} and {@code payDate}). Exactly one of the two.
     *
     * <p>{@code rememberRule}, optional and false when absent, also writes the charge rule for the
     * transaction's payee and account, as the weekly check-in does. It belongs to a bill.
     *
     * <p>{@code secondDebtPayment}, optional (0.8.2), says the person ticked "Also record this
     * against" past the "already logged" note: with {@code recordDebtPayment: true} it logs a
     * second payment on the loan where one already answers this real payment. Absent, the bill is
     * linked and nothing more is logged ({@code debtPaymentSkipped: ALREADY_LOGGED}).
     *
     * <p>{@code replaceRecordedDeposit}, optional (0.10.2), belongs to a paycheck already received
     * whose receipt recorded its own deposit: that deposit is removed and this transaction becomes
     * the paycheck's, in one save ("Use this bank deposit instead"). Only on the hand attach; the
     * entry form refuses it.
     *
     * <p>The household is never a field: it is the caller's own, and every id here is looked up
     * through it.
     */
    public record AttachToPlanRequest(
            UUID billId,
            LocalDate dueDate,
            UUID incomeSourceId,
            LocalDate payDate,
            Boolean rememberRule,
            Boolean recordDebtPayment,
            Boolean secondDebtPayment,
            Boolean replaceRecordedDeposit) {

        /** The shape before {@code replaceRecordedDeposit} (0.10.2). */
        public AttachToPlanRequest(
                UUID billId,
                LocalDate dueDate,
                UUID incomeSourceId,
                LocalDate payDate,
                Boolean rememberRule,
                Boolean recordDebtPayment,
                Boolean secondDebtPayment) {
            this(
                    billId,
                    dueDate,
                    incomeSourceId,
                    payDate,
                    rememberRule,
                    recordDebtPayment,
                    secondDebtPayment,
                    null);
        }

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
            if (replacesRecordedDeposit() && !paycheck) {
                return false;
            }
            return !paycheck || (!Boolean.TRUE.equals(rememberRule) && !recordsDebtPayment());
        }

        /** "Use this bank deposit instead": the paycheck's own recorded deposit gives way. */
        public boolean replacesRecordedDeposit() {
            return Boolean.TRUE.equals(replaceRecordedDeposit);
        }

        /** The service-level target; only valid once {@link #isExactlyOneTarget} has passed. */
        public PlanLinkTarget toTarget() {
            if (replacesRecordedDeposit()) {
                // A new or edited row is not a bank deposit to put in a recorded one's place.
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "replaceRecordedDeposit is for linking a transaction already saved",
                        Map.of("field", "planLink.replaceRecordedDeposit"));
            }
            return new PlanLinkTarget(
                    billId,
                    dueDate,
                    remembers(),
                    recordDebtPayment,
                    incomeSourceId,
                    payDate,
                    Boolean.TRUE.equals(secondDebtPayment));
        }

        boolean recordsDebtPayment() {
            return Boolean.TRUE.equals(recordDebtPayment);
        }

        boolean remembers() {
            return Boolean.TRUE.equals(rememberRule);
        }
    }
}
