package com.budgetowl.notify.domain;

/** The rules of the delivery ledger ({@code notification_deliveries}, V79). */
public final class NotificationDeliveries {

    /** After this many failed attempts an alert is given up (rule 16). */
    public static final int MAXIMUM_ATTEMPTS = 5;

    private NotificationDeliveries() {}
}
