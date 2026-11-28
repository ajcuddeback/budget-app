package com.budgetowl.income.domain;

/** How a paycheck's plan figure is worked out. */
public enum PayKind {

    /** The same take-home amount every paycheck. */
    FIXED,

    /** A take-home rate per hour and a weekly hours range; the plan counts the low end. */
    HOURLY
}
