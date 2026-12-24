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
 * <p><b>Misses only, per address.</b> Behind a TLS proxy every client shares one address
 * (deploy/README.md), so limiting every fetch by address would let one stranger's misses stop every
 * household's calendar. A working link never misses.
 *
 * <p><b>Two maps.</b> Token windows are made only after a live hit, so a stranger cannot grow that
 * map; address windows can be made by anyone, so that map alone has a hard cap, past which a new
 * address is refused rather than stored. A full address map therefore never refuses a live link.
 */
@Component
public class CalendarFeedRateLimiter {

    public static final int PER_ADDRESS = 120;

    /** Three Apple devices refreshing every five minutes make 36 an hour. */
    public static final int PER_TOKEN = 120;

    public static final Duration WINDOW = Duration.ofHours(1);

    static final int MAXIMUM_TRACKED_ADDRESSES = 10_000;

    private final Map<String, Window> tokens = new ConcurrentHashMap<>();
    private final Map<String, Window> addresses = new ConcurrentHashMap<>();
    private final Clock clock;

    public CalendarFeedRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts a fetch of a live link. Keyed by the token's hash, never the token.
     *
     * @throws RateLimitedException past {@link #PER_TOKEN} this window
     */
    public void requireTokenAllowed(String tokenHash) {
        Instant now = clock.instant();
        if (tokens.size() >= MAXIMUM_TRACKED_ADDRESSES) {
            // Bounded by the number of links anyway; this only drops windows that have ended.
            tokens.values().removeIf(window -> !window.endsAfter(now));
        }
        count(tokens, tokenHash, PER_TOKEN, now);
    }

    /**
     * Counts a fetch that answered no link against its address.
     *
     * @throws RateLimitedException past {@link #PER_ADDRESS} this window, or for a new address
     *     while the map is full
     */
    public void recordMiss(String clientAddress) {
        Instant now = clock.instant();
        if (!addresses.containsKey(clientAddress)
                && addresses.size() >= MAXIMUM_TRACKED_ADDRESSES) {
            addresses.values().removeIf(window -> !window.endsAfter(now));
            if (addresses.size() >= MAXIMUM_TRACKED_ADDRESSES) {
                throw new RateLimitedException(WINDOW);
            }
        }
        count(addresses, clientAddress, PER_ADDRESS, now);
    }

    /** Forgets every window. No HTTP route reaches this; the test suite and a shell do. */
    public void clearAll() {
        tokens.clear();
        addresses.clear();
    }

    int trackedAddresses() {
        return addresses.size();
    }

    private static void count(Map<String, Window> windows, String key, int permitted, Instant now) {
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
