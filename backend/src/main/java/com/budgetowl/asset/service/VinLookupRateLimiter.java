package com.budgetowl.asset.service;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Bounds how often one member can have a VIN decoded (#151, ADR-0073), so a loop cannot turn this
 * server into a scraper of a public service.
 *
 * <p>The same shape as {@code ComparisonRateLimiter}: a fixed window, in memory, per member, per
 * instance (ADR-0026). The key is the authenticated user's id, never a header the caller controls.
 */
@Component
public class VinLookupRateLimiter {

    /** Decodes a member may ask for per {@link #WINDOW}. Someone typing cannot reach it. */
    public static final int PERMITTED_PER_WINDOW = 20;

    public static final Duration WINDOW = Duration.ofHours(1);

    private static final int MAXIMUM_TRACKED = 10_000;

    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public VinLookupRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts one decode for the member.
     *
     * @throws RateLimitedException with the time left in the window, when the member is over
     */
    public void requireAllowed(UUID actorId) {
        Instant now = clock.instant();
        if (windows.size() >= MAXIMUM_TRACKED) {
            windows.values().removeIf(window -> !window.endsAt().isAfter(now));
        }
        Window window =
                windows.compute(
                        actorId,
                        (ignored, current) ->
                                current == null || !current.endsAt().isAfter(now)
                                        ? new Window(now.plus(WINDOW), 1)
                                        : new Window(current.endsAt(), current.calls() + 1));
        if (window.calls() > PERMITTED_PER_WINDOW) {
            throw new RateLimitedException(Duration.between(now, window.endsAt()));
        }
    }

    /** For tests: the limiter is in memory and one instance serves a whole shared context. */
    public void clearAll() {
        windows.clear();
    }

    private record Window(Instant endsAt, int calls) {}
}
