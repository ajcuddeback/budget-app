package com.budgetowl.notify.domain;

/** What a message is about. On the wire (a webhook's {@code event}) as its name. */
public enum NotificationEvent {
    BILL_DUE,
    DEBT_PAYMENT_DUE,
    BANK_SYNC,
    SYSTEM_HEALTH,
    /** "Send a test". Never claimed in {@code notification_deliveries}. */
    TEST
}
