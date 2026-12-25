package com.budgetowl.notify.service;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * One "Send a test" per member per {@link #WINDOW} (rule 20, threat A12): enough to try a fix, too
 * few to spam a destination or time a network through the server. In memory and per process, as the
 * other limiters (adequate for one household on one box, ADR-0026).
 */
@Component
public class NotificationTestRateLimiter {

    public static final Duration WINDOW = Duration.ofSeconds(10);

    private static final int MAXIMUM_TRACKED = 10_000;

    private final Map<UUID, Instant> lastTest = new ConcurrentHashMap<>();
    private final Clock clock;

    public NotificationTestRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * @throws RateLimitedException within {@link #WINDOW} of the member's last test
     */
    public void requireAllowed(UUID userId) {
        Instant now = clock.instant();
        if (lastTest.size() > MAXIMUM_TRACKED) {
            lastTest.values().removeIf(at -> at.plus(WINDOW).isBefore(now));
        }
        Instant[] refusedUntil = new Instant[1];
        lastTest.compute(
                userId,
                (ignored, previous) -> {
                    if (previous != null && previous.plus(WINDOW).isAfter(now)) {
                        refusedUntil[0] = previous.plus(WINDOW);
                        return previous;
                    }
                    return now;
                });
        if (refusedUntil[0] != null) {
            throw new RateLimitedException(Duration.between(now, refusedUntil[0]));
        }
    }

    /** For the test suite, which shares one instance across tests. */
    public void clearAll() {
        lastTest.clear();
    }
}
