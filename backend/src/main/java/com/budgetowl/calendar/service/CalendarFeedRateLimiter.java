package com.budgetowl.calendar.service;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Bounds how often {@code GET /cal/{token}.ics} is answered, <b>per address and per token</b>
 * (ADR-0075).
 *
 * <p>Calendar apps poll: Google every several hours, Apple as often as every five minutes, so a
 * link in use is fetched at most a dozen times an hour. The limits are generous for that and a
 * ceiling for a loop. Per address bounds a stranger trying tokens (each attempt counts, known or
 * not); per token bounds a leaked link fetched from many addresses, and the cost of building a
 * calendar, which reads fourteen months of bills and income.
 *
 * <p>The same plain fixed window {@code MetaRateLimiter} uses, and for its reason: a fetch never
 * "fails" the way a password guess does, so {@code AuthRateLimiter}'s failure counting would never
 * limit anything. Same refusal ({@link RateLimitedException}, {@code 429} with {@code
 * Retry-After}), and never a lock that does not lift.
 *
 * <p><b>Keyed by the token's hash, never the token</b>: a key outlives its request.
 *
 * <p><b>Accepted risk:</b> in memory and per instance, as the other limiters document (ADR-0026).
 */
@Component
public class CalendarFeedRateLimiter {

    /** Fetches one address may make per {@link #WINDOW}, whatever tokens it presents. */
    public static final int PER_ADDRESS = 120;

    /** Fetches of one link per {@link #WINDOW}, from anywhere. */
    public static final int PER_TOKEN = 30;

    public static final Duration WINDOW = Duration.ofHours(1);

    /** Beyond this many tracked keys the expired windows are dropped rather than grown. */
    private static final int MAXIMUM_TRACKED_KEYS = 10_000;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public CalendarFeedRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Counts this fetch against both keys and refuses it if either is over its limit.
     *
     * @param clientAddress the caller's address
     * @param tokenHash the SHA-256 of what was presented, or null when it was not even token-shaped
     *     (only the address is counted then)
     * @throws RateLimitedException with the finite wait until the window rolls
     */
    public void requireAllowed(String clientAddress, String tokenHash) {
        Instant now = clock.instant();
        prune(now);
        Window address = count("ip:" + clientAddress, now);
        Duration wait = address.calls() > PER_ADDRESS ? address.until(now) : Duration.ZERO;
        if (tokenHash != null) {
            Window token = count("token:" + tokenHash, now);
            if (token.calls() > PER_TOKEN && token.until(now).compareTo(wait) > 0) {
                wait = token.until(now);
            }
        }
        if (!wait.isZero()) {
            throw new RateLimitedException(wait.isNegative() ? Duration.ofSeconds(1) : wait);
        }
    }

    /** Forgets every window. No HTTP route reaches this; the test suite and a shell do. */
    public void clearAll() {
        windows.clear();
    }

    private Window count(String key, Instant now) {
        return windows.compute(
                key,
                (ignored, current) ->
                        current == null || !current.endsAfter(now)
                                ? new Window(now.plus(WINDOW), 1)
                                : current.plusOne());
    }

    private void prune(Instant now) {
        if (windows.size() < MAXIMUM_TRACKED_KEYS) {
            return;
        }
        windows.values().removeIf(window -> !window.endsAfter(now));
    }

    private record Window(Instant endsAt, int calls) {

        boolean endsAfter(Instant now) {
            return endsAt.isAfter(now);
        }

        Duration until(Instant now) {
            return Duration.between(now, endsAt);
        }

        Window plusOne() {
            return new Window(endsAt, calls + 1);
        }
    }
}
