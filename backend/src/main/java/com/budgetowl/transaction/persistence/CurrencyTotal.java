package com.budgetowl.transaction.persistence;

import java.math.BigDecimal;

/** A sum of rows in one currency. */
public record CurrencyTotal(String currency, BigDecimal total) {

    @Override
    public String toString() {
        return "CurrencyTotal[currency=" + currency + "]";
    }
}
