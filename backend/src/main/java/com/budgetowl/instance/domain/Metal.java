package com.budgetowl.instance.domain;

/**
 * The four metals a live spot price exists for (ADR-0050), each with the ISO 4217 code the price
 * providers use. The symbol is the <b>only</b> thing the server sends when it asks for a price.
 */
public enum Metal {
    GOLD("XAU"),
    SILVER("XAG"),
    PLATINUM("XPT"),
    PALLADIUM("XPD");

    private final String symbol;

    Metal(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }
}
