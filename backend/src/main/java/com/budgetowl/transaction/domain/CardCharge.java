package com.budgetowl.transaction.domain;

/**
 * What a charge logged on a card is ({@code transactions.card_charge}). The client names it in the
 * person's language; the server never writes the word into the row.
 */
public enum CardCharge {
    INTEREST,
    ANNUAL_FEE
}
