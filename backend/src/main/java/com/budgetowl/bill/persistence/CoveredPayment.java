package com.budgetowl.bill.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a saving-up bill's fund covered of one payment, and one of the payment's category lines
 * (D11): the covered amount comes off each line in proportion to {@code lineAmount / rowAmount}.
 */
public record CoveredPayment(
        UUID occurrenceId,
        UUID billId,
        BigDecimal covered,
        LocalDate date,
        UUID categoryId,
        BigDecimal lineAmount,
        BigDecimal rowAmount) {

    /** Ids and the date only: an amount is somebody's money. */
    @Override
    public String toString() {
        return "CoveredPayment[billId=" + billId + ", date=" + date + "]";
    }
}
