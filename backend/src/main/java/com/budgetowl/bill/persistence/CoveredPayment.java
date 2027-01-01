package com.budgetowl.bill.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** What a saving-up bill's fund covered of one payment, and where the payment sits (D11). */
public record CoveredPayment(UUID billId, BigDecimal covered, LocalDate date, UUID categoryId) {

    /** Ids and the date only: an amount is somebody's money. */
    @Override
    public String toString() {
        return "CoveredPayment[billId=" + billId + ", date=" + date + "]";
    }
}
