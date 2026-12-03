package com.budgetowl.card.service;

import com.budgetowl.bill.service.BillService;
import java.util.UUID;

/**
 * A payment into a card and what it did besides (ADR-0058).
 *
 * @param debtPaymentId the payment logged on the debt linked to the card, or null
 * @param debtNotUpdated why that debt refused the payment, or null: the card payment is recorded
 *     all the same
 * @param billPaid the bill marked paid automatically, or null
 */
public record CardPaymentResult(
        CardPaymentView payment,
        UUID debtPaymentId,
        String debtNotUpdated,
        BillService.AutoPaid billPaid) {

    @Override
    public String toString() {
        return "CardPaymentResult[payment=" + payment + "]";
    }
}
