package com.budgetowl.instance.service;

import java.net.http.HttpTimeoutException;
import java.util.concurrent.ExecutionException;

/**
 * The fixed word an outbound request's failure is logged and reported as, shared by the metal
 * price, house price index and VIN sources. Each sets the request's own timeout to the same
 * deadline it waits for, so the HTTP client's timeout can fire first: that is a {@code timeout},
 * not an {@code unreachable} server.
 */
final class OutboundFailure {

    private OutboundFailure() {}

    /** {@code timeout} for the client's own timeout, {@code unreachable} for anything else. */
    static String reason(ExecutionException failed) {
        return failed.getCause() instanceof HttpTimeoutException ? "timeout" : "unreachable";
    }
}
