package com.budgetowl.logs.domain;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The id that ties together every line of one request or one job run (docs/features/logs.md rule
 * 7). Kept in MDC under {@link #MDC_KEY}; the error response's {@code correlationId} is the same.
 */
public final class CorrelationIds {

    /** The MDC key the request filter and the job recorder set, and the capture reads. */
    public static final String MDC_KEY = "correlationId";

    /** The MDC key for a household the code has resolved, where it has one. */
    public static final String HOUSEHOLD_MDC_KEY = "householdId";

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private CorrelationIds() {}

    /** A fresh id: 32 hex characters, the shape {@code ApiProblem} has always used. */
    public static String fresh() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** Only these characters reach a stored row or a filter, so an id can carry nothing else. */
    public static boolean isValid(String id) {
        return id != null && VALID.matcher(id).matches();
    }
}
