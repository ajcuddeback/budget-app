package com.budgetowl.asset.domain;

import java.math.BigDecimal;

/** How a metal holding's quantity is measured. Spot prices are per troy ounce. */
public enum MassUnit {
    TROY_OUNCE(BigDecimal.ONE),

    /** One troy ounce is exactly 31.1034768 grams. */
    GRAM(new BigDecimal("31.1034768"));

    private final BigDecimal perTroyOunce;

    MassUnit(BigDecimal perTroyOunce) {
        this.perTroyOunce = perTroyOunce;
    }

    /** How many of this unit make one troy ounce. */
    public BigDecimal perTroyOunce() {
        return perTroyOunce;
    }
}
