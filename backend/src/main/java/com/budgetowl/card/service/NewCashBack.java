package com.budgetowl.card.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * <b>Record cash back</b>, as the request said it.
 *
 * @param depositAccountId where it was paid; null (or the card itself) is a statement credit
 * @param bankMatchToken a row the bank brought in to use instead of recording one (rule 30), or
 *     null
 */
public record NewCashBack(
        String amount, LocalDate date, UUID depositAccountId, String note, String bankMatchToken) {

    @Override
    public String toString() {
        return "NewCashBack[redacted]";
    }
}
