package com.budgetowl.bank.service;

import java.util.OptionalInt;

/**
 * A provider call that failed, as a state, a status code and the class of the failure, and nothing
 * else (control C10).
 *
 * <p><b>There is no way to give this a cause or a message.</b> The exceptions underneath can quote
 * the URL, the setup token or the response body, so they stop where they are caught.
 */
public final class ProviderException extends Exception {

    private static final long serialVersionUID = 1L;

    public enum Kind {
        /** The setup token is malformed, points somewhere not allowed, or was refused. */
        SETUP_TOKEN_REJECTED,
        /** Access refused or lapsed, or the stored URL no longer passes the allowlist. */
        NEEDS_RECONNECT,
        RATE_LIMITED,
        /** Unreachable, timed out, or an unreadable answer. */
        PROVIDER_DOWN
    }

    private static final int NO_STATUS = 0;

    private final Kind kind;
    private final int status;
    private final String failure;

    private ProviderException(Kind kind, int status, String failure) {
        super(kind + " (" + failure + (status == NO_STATUS ? "" : " " + status) + ")");
        this.kind = kind;
        this.status = status;
        this.failure = failure;
    }

    static ProviderException of(Kind kind, String failure) {
        return new ProviderException(kind, NO_STATUS, failure);
    }

    static ProviderException status(Kind kind, int status) {
        return new ProviderException(kind, status, "status");
    }

    public Kind kind() {
        return kind;
    }

    public OptionalInt status() {
        return status == NO_STATUS ? OptionalInt.empty() : OptionalInt.of(status);
    }

    /** A fixed word or an exception's class name. */
    public String failure() {
        return failure;
    }
}
