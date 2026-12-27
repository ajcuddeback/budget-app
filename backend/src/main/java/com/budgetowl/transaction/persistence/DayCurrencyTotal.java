package com.budgetowl.transaction.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A sum of one day's rows in one currency: the ledger's day headers (0.9.0). */
public record DayCurrencyTotal(LocalDate date, String currency, BigDecimal total) {

    /** An amount is somebody's money and is never logged. */
    @Override
    public String toString() {
        return "DayCurrencyTotal[date=" + date + ", currency=" + currency + "]";
    }
}
