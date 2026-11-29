package com.budgetowl.account.domain;

import java.math.BigDecimal;

/**
 * A credit card's optional terms (docs/features/money-flow.md, "Card items"). Every component may
 * be null, and {@link #NONE} has none of them.
 *
 * @param creditLimit positive, in the card's own currency
 * @param statementDay the day of the month the statement closes, 1–31
 * @param dueDay the day of the month the payment is due, 1–31
 * @param apr a percentage, at least 0 and under 1000, as the debt plan bounds it
 */
public record CardTerms(
        BigDecimal creditLimit, Integer statementDay, Integer dueDay, BigDecimal apr) {

    private static final BigDecimal APR_CEILING = new BigDecimal("1000");

    public static final CardTerms NONE = new CardTerms(null, null, null, null);

    public CardTerms {
        if (creditLimit != null && creditLimit.signum() <= 0) {
            throw new IllegalArgumentException("a credit limit is positive");
        }
        requireDay(statementDay, "statementDay");
        requireDay(dueDay, "dueDay");
        if (apr != null && (apr.signum() < 0 || apr.compareTo(APR_CEILING) >= 0)) {
            throw new IllegalArgumentException("an APR is at least 0% and under 1000%");
        }
    }

    public boolean isEmpty() {
        return creditLimit == null && statementDay == null && dueDay == null && apr == null;
    }

    private static void requireDay(Integer day, String field) {
        if (day != null && (day < 1 || day > 31)) {
            throw new IllegalArgumentException(field + " is a day of the month, 1 to 31");
        }
    }

    /** Amounts and rates are never logged. */
    @Override
    public String toString() {
        return "CardTerms[redacted]";
    }
}
