package com.budgetowl.investmove.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Which way money moved between an account and an investment (#161, ADR-0079). The sign of the
 * ledger row says which: money that left the account went into the investment, and money that
 * arrived came out of it. A row of zero moved nothing and is neither.
 */
public enum MoveKind {
    /** Money left an account for the investment: the ledger row is negative. */
    CONTRIBUTION,

    /** Money came out of the investment into an account: the ledger row is positive. */
    WITHDRAWAL;

    /**
     * @param signed the ledger row's amount, negative for money leaving the account
     * @throws IllegalArgumentException for zero, which moved nothing
     */
    public static MoveKind of(BigDecimal signed) {
        Objects.requireNonNull(signed, "signed");
        if (signed.signum() == 0) {
            throw new IllegalArgumentException("a row of nothing moved nothing");
        }
        return signed.signum() < 0 ? CONTRIBUTION : WITHDRAWAL;
    }

    /** Whether a row with this signed amount is a move of this kind. */
    public boolean fits(BigDecimal signed) {
        return signed != null && signed.signum() != 0 && of(signed) == this;
    }

    /**
     * What the move does to the investment: the size of the row, added for a contribution and taken
     * away for a withdrawal.
     *
     * @param signed the ledger row's amount
     */
    public static BigDecimal intoInvestment(BigDecimal signed) {
        return Objects.requireNonNull(signed, "signed").negate();
    }
}
