package com.budgetowl.notify.service;

/**
 * A partial change to a member's alert choices. A null field is left as it is.
 *
 * @param version the version the caller read
 */
public record AlertChanges(
        Boolean billsDue,
        Boolean debtPaymentsDue,
        Boolean bankSync,
        Boolean systemHealth,
        Integer leadDays,
        Boolean includeDetails,
        long version) {}
