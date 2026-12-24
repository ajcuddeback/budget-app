package com.budgetowl.bank.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One holding a brokerage account reported (#99, rule 32a; SimpleFIN Bridge's {@code holdings},
 * unverified). Already checked: a ticker that passes the position rule, shares and market value not
 * negative and read from their text.
 *
 * @param name the bank's description, cleaned and cut, or null
 */
public record ProviderHolding(
        String symbol, String name, BigDecimal shares, BigDecimal marketValue) {

    public ProviderHolding {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(shares, "shares");
        Objects.requireNonNull(marketValue, "marketValue");
    }

    @Override
    public String toString() {
        return "ProviderHolding[redacted]";
    }
}
