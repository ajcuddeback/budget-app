package com.budgetowl.card.service;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.common.Money;
import java.util.List;
import java.util.UUID;

/**
 * What paying one to five cards at once did.
 *
 * @param groupId the lump sum's group, or null for a payment of one card
 * @param total what left the account
 * @param payments one per card, in the order asked
 */
public record LumpSumView(UUID groupId, Money total, List<Paid> payments) {

    public LumpSumView {
        payments = List.copyOf(payments);
    }

    /** One card's payment: its transfer, and what else it did. */
    public record Paid(
            UUID accountId,
            UUID transferGroupId,
            Money amount,
            UUID debtPaymentId,
            String debtNotUpdated,
            BillService.AutoPaid billPaid,
            CardPaymentExtras.Counted counted) {

        @Override
        public String toString() {
            return "Paid[accountId=" + accountId + ", transferGroupId=" + transferGroupId + "]";
        }
    }

    @Override
    public String toString() {
        return "LumpSumView[groupId=" + groupId + ", payments=" + payments.size() + "]";
    }
}
