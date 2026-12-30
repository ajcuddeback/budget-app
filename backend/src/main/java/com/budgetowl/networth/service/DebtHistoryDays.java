package com.budgetowl.networth.service;

import java.time.LocalDate;

/** Day arithmetic the histories share: the sooner of two optional days. */
final class DebtHistoryDays {

    private DebtHistoryDays() {}

    /** The earlier of two days, either of which may be null; null when both are. */
    static LocalDate sooner(LocalDate one, LocalDate other) {
        if (one == null) {
            return other;
        }
        if (other == null) {
            return one;
        }
        return one.isBefore(other) ? one : other;
    }
}
