package com.budgetowl.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.notifications.*} (ADR-0074). Nothing here says where anything is sent: that is
 * each member's own destination, and whether anything is sent at all is the administrator's switch.
 *
 * @param schedulerEnabled the sender runs at all. Off in the test suite
 * @param checkInterval how often it looks for alerts
 * @param deadline the whole of one send, name lookup to last byte
 */
@ConfigurationProperties("budgetowl.notifications")
public record NotificationProperties(
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("15m") Duration checkInterval,
        @DefaultValue("5s") Duration deadline) {

    public NotificationProperties {
        if (checkInterval.isNegative() || checkInterval.isZero()) {
            throw new IllegalArgumentException(
                    "budgetowl.notifications.check-interval must be positive");
        }
        if (deadline.isNegative()
                || deadline.isZero()
                || deadline.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException(
                    "budgetowl.notifications.deadline must be above zero and at most 30s");
        }
    }
}
