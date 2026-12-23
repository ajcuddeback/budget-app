package com.budgetowl.bank.service;

/** A sealed credential that could not be opened. Never carries the ciphertext or a cause. */
public final class UnsealException extends Exception {

    private static final long serialVersionUID = 1L;

    public enum Reason {
        /** The server does not hold the key it was sealed with. Nothing is changed (rule 3b). */
        KEY_UNAVAILABLE,
        /** The right key, and it still does not authenticate: altered, or moved. */
        TAMPERED
    }

    private final Reason reason;

    UnsealException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
