package com.budgetowl.planlink.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * What a transaction is to be attached to: one bill occurrence, or one expected paycheck. Built by
 * the web layer from a validated request; the constructor still refuses anything but exactly one,
 * so a service caller cannot build an ambiguous one.
 *
 * @param rememberRule a bill only: also write the charge rule for the payee and account
 * @param recordDebtPayment a bill only: also record a payment on the debt it pays off ({@code
 *     true}), never ({@code false}), or, when null (a client that does not say), exactly when an
 *     automatic mark would (ADR-0086: a bill marked paid pays its loan down when that is certain)
 * @param secondDebtPayment a bill only, with {@code recordDebtPayment}: the person ticked the box
 *     past "already logged", so a second payment on the loan is meant (0.8.2)
 */
public record PlanLinkTarget(
        UUID billId,
        LocalDate dueDate,
        boolean rememberRule,
        Boolean recordDebtPayment,
        UUID incomeSourceId,
        LocalDate payDate,
        boolean secondDebtPayment) {

    /** Without {@code secondDebtPayment}: the shape every caller before 0.8.2's re-review built. */
    public PlanLinkTarget(
            UUID billId,
            LocalDate dueDate,
            boolean rememberRule,
            Boolean recordDebtPayment,
            UUID incomeSourceId,
            LocalDate payDate) {
        this(billId, dueDate, rememberRule, recordDebtPayment, incomeSourceId, payDate, false);
    }

    public PlanLinkTarget {
        boolean bill = billId != null && dueDate != null;
        boolean paycheck = incomeSourceId != null && payDate != null;
        boolean stray =
                (billId != null) != (dueDate != null)
                        || (incomeSourceId != null) != (payDate != null);
        if (stray
                || bill == paycheck
                || (paycheck
                        && (rememberRule
                                || Boolean.TRUE.equals(recordDebtPayment)
                                || secondDebtPayment))) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "name either a bill with its due date, or an income source with its pay date",
                    Map.of("field", "planLink"));
        }
    }

    boolean isBill() {
        return billId != null;
    }
}
