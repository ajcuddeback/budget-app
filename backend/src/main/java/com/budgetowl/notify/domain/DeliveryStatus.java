package com.budgetowl.notify.domain;

/** Where one claimed alert stands (ADR-0074 decision 6). */
public enum DeliveryStatus {
    /** Claimed and committed; the request is going out. Never retried if it stays here. */
    SENDING,
    SENT,
    /** The last attempt failed; tried again while the alert still stands. */
    FAILED,
    /** Failed too many times; never tried again. */
    GAVE_UP
}
