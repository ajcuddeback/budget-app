package com.budgetowl.common.schedule;

/**
 * How often something recurs.
 *
 * <p><b>A small closed set, not a recurrence rule</b> (ADR-0032). Projection has to be total and
 * cheap: for any month, a bill must be able to say which dates it falls on without consulting
 * anything. RRULE brings a parser, a timezone model and an infinite tail of cases for a product
 * whose designs show five shapes.
 */
public enum ScheduleKind {

    /** One date a month, on {@code dayOfMonth}, clamped to the month's last day. */
    MONTHLY,

    /** One date a year, in {@code month} on {@code dayOfMonth}. */
    YEARLY,

    /** Every matching weekday in the month. */
    WEEKLY,

    /** Every other matching weekday, counted from {@code anchorDate}. */
    FORTNIGHTLY,

    /**
     * Unpredictable, and projects nothing.
     *
     * <p>Not a gap: a bill somebody cannot predict is still a bill they want listed, and the
     * designs show exactly that. Recording a status against a period creates the occurrence.
     */
    IRREGULAR,

    /**
     * Exactly one date, carried in {@code anchorDate}: a bonus, a tax refund, a car registration.
     *
     * <p>Projects that one date in its own month and nothing in any other (#104). Added in 0.6.0
     * after the phone shipped, which reads an unfamiliar kind as "unknown" and carries on.
     */
    ONE_TIME,

    /**
     * Every {@code everyMonths} months (2–11), counted from {@code anchorDate}, its first due date
     * (#210): a quarterly water bill, a six-monthly insurance premium. Twelve is {@link #YEARLY}.
     *
     * <p>Each date is the anchor's day of the month in every N-th month from the anchor's, clamped
     * to the month's last day as {@link #MONTHLY} is, so a bill first due on 31 January falls on 30
     * April and then 31 July: the clamp never drifts the day. Nothing before the anchor.
     */
    EVERY_N_MONTHS
}
