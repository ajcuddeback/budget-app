package com.budgetowl.notify.service;

import com.budgetowl.notify.domain.NotificationEvent;

/**
 * What one send says.
 *
 * @param count how many alerts it covers
 */
public record NotificationMessage(NotificationEvent event, String text, int count) {

    public static final String TITLE = "Nightjar Budget";

    @Override
    public String toString() {
        return "NotificationMessage[event=" + event + ", count=" + count + "]";
    }
}
