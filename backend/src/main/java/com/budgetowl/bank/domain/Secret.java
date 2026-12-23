package com.budgetowl.bank.domain;

import java.util.Objects;

/**
 * A value that authenticates somebody: a SimpleFIN setup token or access URL (ADR-0066).
 *
 * <p>Deliberately not a record and not a bean: {@link #toString()} shows nothing, and there is no
 * getter for a serializer or a binder to find. The value leaves only through {@link #reveal()}.
 */
public final class Secret {

    private final String value;

    private Secret(String value) {
        this.value = value;
    }

    public static Secret of(String value) {
        Objects.requireNonNull(value, "value");
        return new Secret(value);
    }

    /** The value itself. Never put it in a log, an exception, a response or a column unsealed. */
    public String reveal() {
        return value;
    }

    @Override
    public String toString() {
        return "[redacted]";
    }
}
