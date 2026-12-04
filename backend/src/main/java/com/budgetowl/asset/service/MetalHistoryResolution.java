package com.budgetowl.asset.service;

/** How densely a metal's history is sampled: what the response reports as the resolution used. */
public enum MetalHistoryResolution {
    /** Every stored reading. */
    READINGS("readings"),
    /** The last reading in each four-hour bucket. */
    FOUR_HOURLY("four-hourly"),
    /** The last reading of each day. */
    DAILY("daily"),
    /** The last reading of each week. */
    WEEKLY("weekly"),
    /** The last reading of each month. */
    MONTHLY("monthly");

    private final String text;

    MetalHistoryResolution(String text) {
        this.text = text;
    }

    /** The wire form: lower-case, hyphenated. */
    public String text() {
        return text;
    }
}
