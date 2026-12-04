package com.budgetowl.asset.domain;

import java.math.BigDecimal;

/** Whether an entry added to a metal holding or took from it. */
public enum MetalEntryKind {
    BOUGHT(1),
    SOLD(-1);

    private final int sign;

    MetalEntryKind(int sign) {
        this.sign = sign;
    }

    /** {@code quantity} as it moves the holding: positive for a purchase, negative for a sale. */
    public BigDecimal signed(BigDecimal quantity) {
        return sign < 0 ? quantity.negate() : quantity;
    }
}
