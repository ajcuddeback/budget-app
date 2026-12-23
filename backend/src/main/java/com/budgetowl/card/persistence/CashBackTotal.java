package com.budgetowl.card.persistence;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * What one card's cash back came to this calendar year and last, from its ledger rows.
 *
 * @param thisYear positive or zero
 * @param lastYear positive or zero
 */
public record CashBackTotal(UUID cardAccountId, BigDecimal thisYear, BigDecimal lastYear) {

    @Override
    public String toString() {
        return "CashBackTotal[cardAccountId=" + cardAccountId + "]";
    }
}
