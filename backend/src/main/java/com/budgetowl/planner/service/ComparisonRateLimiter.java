package com.budgetowl.planner.service;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Bounds how often one person can ask for a comparison, which loads the household's whole plan and
 * computes it twice (docs/features/planner.md, Limits).
 *
 * <p>The same shape as {@code TermsSolveRateLimiter}: a fixed window, in memory, per caller. It is
 * per instance, which is accepted for one household on one box (ADR-0026). The caller key is the
 * authenticated user's id and never a header the caller controls.
 */
@Component
public class ComparisonRateLimiter {

    /** Comparisons one person may read in a window. */
    public static final int PERMITTED_PER_WINDOW = 30;

    public static final Duration WINDOW = Duration.ofMinutes(1);

    private static final int MAXIMUM_TRACKED_CALLERS = 10_000;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public ComparisonRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * @throws RateLimitedException with the time left in the window, when the caller is over
     */
    public void requireAllowed(String callerKey) {
        Instant now = clock.instant();
        prune(now);
        Window window =
                windows.compute(
                        callerKey,
                        (ignored, current) ->
                                current == null || !current.endsAfter(now)
                                        ? new Window(now.plus(WINDOW), 1)
                                        : current.plusOne());
        if (window.calls() > PERMITTED_PER_WINDOW) {
            throw new RateLimitedException(Duration.between(now, window.endsAt()));
        }
    }

    /** For tests: the limiter is in memory and one instance serves a whole shared context. */
    public void clearAll() {
        windows.clear();
    }

    private void prune(Instant now) {
        if (windows.size() < MAXIMUM_TRACKED_CALLERS) {
            return;
        }
        windows.values().removeIf(window -> !window.endsAfter(now));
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
