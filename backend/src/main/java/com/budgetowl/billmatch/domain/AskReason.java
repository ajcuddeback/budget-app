package com.budgetowl.billmatch.domain;

/** Why a row whose statement name matched was asked about rather than marked paid (ADR-0083). */
public enum AskReason {
    /** One bill, one unpaid date, and the amount is outside the bill's range. */
    OUT_OF_RANGE,
    /** One bill with two or more unpaid dates near the row. */
    TWO_DATES,
    /** One bill with no unpaid date near the row. */
    NO_DATE,
    /** The name matches two or more bills. */
    SEVERAL_BILLS
}
