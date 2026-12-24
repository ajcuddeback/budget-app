package com.budgetowl.calendar.service;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Bounds {@code GET /cal/{token}.ics} (ADR-0075): fetches of one link, and misses from one address.
 *
 * <p><b>Misses only, per address.</b> Behind the stack's nginx every caller has nginx's address
 * (deploy/README.md), so a limit on every fetch per address would let one stranger's misses stop
 * every household's calendar. A working link never misses; nginx limits each real client itself.
 *
 * <p><b>Per token</b> is generous: three Apple devices refreshing every five minutes make 36 an
 * hour. Keyed by the token's hash, never the token.
 *
 * <p>A fixed window, as {@code MetaRateLimiter}'s, with a hard cap on tracked keys: past it, a new
 * key is refused rather than stored, so a flood of addresses cannot grow the map.
 */
@Component
public class CalendarFeedRateLimiter {

    public static final int PER_ADDRESS = 120;

    public static final int PER_TOKEN = 120;

    public static final Duration WINDOW = Duration.ofHours(1);

    static final int MAXIMUM_TRACKED_KEYS = 10_000;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public CalendarFeedRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts a fetch of a live link.
     *
     * @throws RateLimitedException past {@link #PER_TOKEN} this window
     */
    public void requireTokenAllowed(String tokenHash) {
        count("token:" + tokenHash, PER_TOKEN);
    }

    /**
     * Counts a fetch that answered no link against its address.
     *
     * @throws RateLimitedException past {@link #PER_ADDRESS} this window
     */
    public void recordMiss(String clientAddress) {
        count("ip:" + clientAddress, PER_ADDRESS);
    }

    /** Forgets every window. No HTTP route reaches this; the test suite and a shell do. */
    public void clearAll() {
        windows.clear();
    }

    int trackedKeys() {
        return windows.size();
    }

    private void count(String key, int permitted) {
        Instant now = clock.instant();
        if (!windows.containsKey(key) && windows.size() >= MAXIMUM_TRACKED_KEYS) {
            windows.values().removeIf(window -> !window.endsAfter(now));
            if (windows.size() >= MAXIMUM_TRACKED_KEYS) {
                throw new RateLimitedException(WINDOW);
            }
        }
        Window window =
                windows.compute(
                        key,
                        (ignored, current) ->
                                current == null || !current.endsAfter(now)
                                        ? new Window(now.plus(WINDOW), 1)
                                        : current.plusOne());
        if (window.calls() > permitted) {
            throw new RateLimitedException(Duration.between(now, window.endsAt()));
        }
    }

    private record Window(Instant endsAt, int calls) {

        boolean endsAfter(Instant now) {
            return endsAt.isAfter(now);
        }

        Window plusOne() {
            return new Window(endsAt, calls + 1);
        }
    }
}
