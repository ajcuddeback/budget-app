package com.budgetowl.bank.domain;

import java.time.Instant;
import java.util.Objects;

/** The span of posted dates to ask a provider for. */
public record FetchWindow(Instant start, Instant end) {

    public FetchWindow {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("a window starts before it ends");
        }
    }
}
