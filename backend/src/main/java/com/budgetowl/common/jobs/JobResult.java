package com.budgetowl.common.jobs;

/** How a background job's run ended. On the wire as its name. */
public enum JobResult {
    /** It did what it was for, or found nothing to do. */
    SUCCEEDED,
    /** Some of its work was done and some was not; it will try the rest again. */
    PARTLY_FAILED,
    /** It did none of it, or it stopped with an error. */
    FAILED,
    /** It is switched off, so it ran and did nothing on purpose (metal prices, until turned on). */
    SKIPPED
}
