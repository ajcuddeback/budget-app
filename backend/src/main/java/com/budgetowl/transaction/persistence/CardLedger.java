package com.budgetowl.transaction.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a card's ledger says about it as a debt: the posted total, the payments into it (transfers
 * arriving), and the interest logged on it in one range of dates.
 *
 * @param total the sum of every transaction, before the opening balance; null for none
 * @param paidInRange what transfers into the card brought in the range; null for nothing
 */
public record CardLedger(
        UUID accountId,
        BigDecimal total,
        Long paymentCount,
        LocalDate lastPaymentDate,
        BigDecimal paidInRange,
        Long interestChargesInRange) {

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "CardLedger[accountId=" + accountId + "]";
    }
}
