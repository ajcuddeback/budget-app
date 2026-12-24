package com.budgetowl.asset.domain;

/** Where a vehicle's depreciation curve starts (#151). */
public enum EstimateStart {
    /** The price paid, on the day it was bought. A new car's first year is its bigger drop. */
    PURCHASE,

    /** The latest value the household typed, on its day: a typed value as the new start. */
    VALUE
}
