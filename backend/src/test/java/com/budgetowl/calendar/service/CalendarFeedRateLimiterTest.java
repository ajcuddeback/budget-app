package com.budgetowl.calendar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Per address only misses count; per token every fetch does; both windows roll (ADR-0075). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CalendarFeedRateLimiterTest {

    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-24T10:00:00Z"));
    private final CalendarFeedRateLimiter limiter = new CalendarFeedRateLimiter(clock);

    @Test
    void working_links_behind_one_shared_address_never_spend_its_limit() {
        // Behind the stack's nginx every calendar shares one address: hundreds of good fetches,
        // across many links, must not refuse the next one.
        for (int fetch = 0; fetch < CalendarFeedRateLimiter.PER_ADDRESS * 3; fetch++) {
            limiter.requireAllowed("10.0.0.2", "link-" + (fetch % 20));
        }

        assertThatCode(() -> limiter.requireAllowed("10.0.0.2", "link-0"))
                .doesNotThrowAnyException();
    }

    @Test
    void an_address_that_keeps_missing_is_refused_until_the_window_rolls() {
        for (int miss = 0; miss < CalendarFeedRateLimiter.PER_ADDRESS; miss++) {
            limiter.requireAllowed("192.0.2.9", "guess-" + miss);
            limiter.recordMiss("192.0.2.9");
        }

        assertThatThrownBy(() -> limiter.requireAllowed("192.0.2.9", "anything"))
                .isInstanceOf(RateLimitedException.class)
                .satisfies(
                        refused ->
                                assertThat(((RateLimitedException) refused).retryAfter())
                                        .isPositive()
                                        .isLessThanOrEqualTo(CalendarFeedRateLimiter.WINDOW));
        assertThatCode(() -> limiter.requireAllowed("192.0.2.10", "anything"))
                .as("another address is unaffected")
                .doesNotThrowAnyException();

        clock.advance(CalendarFeedRateLimiter.WINDOW.plusSeconds(1));
        assertThatCode(() -> limiter.requireAllowed("192.0.2.9", "anything"))
                .as("never a lock that does not lift")
                .doesNotThrowAnyException();
    }

    @Test
    void one_link_is_refused_past_its_limit_from_any_address() {
        for (int fetch = 0; fetch < CalendarFeedRateLimiter.PER_TOKEN; fetch++) {
            limiter.requireAllowed("198.51.100." + fetch, "leaked");
        }

        assertThatThrownBy(() -> limiter.requireAllowed("203.0.113.1", "leaked"))
                .isInstanceOf(RateLimitedException.class);
        assertThatCode(() -> limiter.requireAllowed("203.0.113.1", "another"))
                .doesNotThrowAnyException();
    }

    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
