package com.budgetowl.investmove.domain;

/**
 * What money moved does to an investment's value (#161, ADR-0079). Exactly one applies to each
 * investment, decided by how it is valued, so a move is never counted twice and never left out.
 *
 * <ul>
 *   <li>{@link #FROM_BANK}: a bank link values it. The bank's next figure already includes the
 *       money, so the move only files the row and changes no value.
 *   <li>{@link #VALUE_ENTRY}: it is valued by hand. The move adds a value entry, the value before
 *       it plus or minus the money, so the value moves with the money.
 *   <li>{@link #CASH_LINE}: it is valued from its holdings. The move adds to or takes from its cash
 *       line, which is how money sits in a brokerage before it buys anything.
 * </ul>
 */
public enum ValueRule {
    FROM_BANK,
    VALUE_ENTRY,
    CASH_LINE;

    /**
     * @param bankLinked whether a bank connection values the investment (rule 32a)
     * @param fromHoldings whether it is valued from its holdings ({@code HOLDINGS})
     */
    public static ValueRule of(boolean bankLinked, boolean fromHoldings) {
        if (bankLinked) {
            return FROM_BANK;
        }
        return fromHoldings ? CASH_LINE : VALUE_ENTRY;
    }

    /** Whether a move changes the investment's value at all. */
    public boolean changesValue() {
        return this != FROM_BANK;
    }
}
