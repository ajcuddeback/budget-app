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
    private final Answer answer;

    /**
     * What came back, described without its content (rule 33a): never the body, a header's text
     * beyond a media type, or a URL. Each field is checked against a narrow shape where it is made.
     *
     * @param contentType a lower-case {@code type/subtype}, {@code none} or {@code other}
     * @param bytes the body's length, read or declared; -1 when not known
     * @param redirectHost the host a {@code 3xx} pointed at, when it names one plainly
     */
    record Answer(String contentType, long bytes, String redirectHost)
            implements java.io.Serializable {

        static final Answer UNKNOWN = new Answer("none", -1, null);
    }

    private ProviderException(Kind kind, int status, String failure, Answer answer) {
        super(kind + " (" + failure + (status == NO_STATUS ? "" : " " + status) + ")");
        this.kind = kind;
        this.status = status;
        this.failure = failure;
        this.answer = answer;
    }

    private ProviderException(Kind kind, int status, String failure) {
        this(kind, status, failure, Answer.UNKNOWN);
    }

    /** The same failure, with what came back described. */
    ProviderException describing(Answer described) {
        ProviderException copy = new ProviderException(kind, status, failure, described);
        copy.setStackTrace(getStackTrace());
        return copy;
    }

    Answer answer() {
        return answer;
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
